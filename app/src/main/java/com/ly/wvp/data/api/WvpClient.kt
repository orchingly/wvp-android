package com.ly.wvp.data.api

import com.google.gson.Gson
import com.google.gson.JsonSyntaxException
import com.ly.wvp.data.api.dto.ApiResult
import com.ly.wvp.data.storage.SettingsConfig
import okhttp3.ConnectionSpec
import okhttp3.HttpUrl
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.TlsVersion
import java.io.IOException
import java.net.ConnectException
import java.net.SocketTimeoutException
import java.net.UnknownHostException
import java.security.cert.X509Certificate
import java.util.concurrent.TimeUnit
import javax.net.ssl.SSLContext
import javax.net.ssl.X509TrustManager

/**
 * WVP 接口访问客户端。
 *
 * 职责：
 *  - 统一持有 OkHttpClient（连接池复用）
 *  - 统一解包 code/msg/data 三段式响应
 *  - 统一把网络异常翻译为 [WvpException]
 *
 * 所有请求均在调用方线程同步执行，调用方应放在 IO 线程。
 */
object WvpClient {

    private val gson = Gson()

    private val jsonMediaType = "application/json; charset=utf-8".toMediaType()

    /**
     * 连接超时 10s；读超时 30s。
     *
     * 读超时必须明显大于服务端 DeferredResult 超时（点播约 15s），
     * 否则客户端会先断开，而服务端仍在等待 SIP 应答，导致流泄漏。
     */
    private val client: OkHttpClient by lazy {
        OkHttpClient.Builder()
            .connectTimeout(10, TimeUnit.SECONDS)
            .readTimeout(30, TimeUnit.SECONDS)
            .writeTimeout(30, TimeUnit.SECONDS)
            .addInterceptor(TokenInterceptor())
            .build()
    }

    /**
     * 忽略自签名证书的客户端，仅在开启 HTTPS 且服务端使用自签名证书时使用。
     *
     * 注意：这会禁用证书校验，属于折中方案。生产环境应使用受信任证书。
     */
    private val insecureClient: OkHttpClient by lazy {
        val trustAll = object : X509TrustManager {
            override fun checkClientTrusted(chain: Array<out X509Certificate>?, authType: String?) = Unit
            override fun checkServerTrusted(chain: Array<out X509Certificate>?, authType: String?) = Unit
            override fun getAcceptedIssuers(): Array<X509Certificate> = emptyArray()
        }
        val sslContext = SSLContext.getInstance("TLS").apply {
            init(null, arrayOf(trustAll), java.security.SecureRandom())
        }
        OkHttpClient.Builder()
            .connectTimeout(10, TimeUnit.SECONDS)
            .readTimeout(30, TimeUnit.SECONDS)
            .writeTimeout(30, TimeUnit.SECONDS)
            .sslSocketFactory(sslContext.socketFactory, trustAll)
            .hostnameVerifier { _, _ -> true }
            .connectionSpecs(
                listOf(
                    ConnectionSpec.Builder(ConnectionSpec.MODERN_TLS)
                        .tlsVersions(TlsVersion.TLS_1_2, TlsVersion.TLS_1_3)
                        .build(),
                    ConnectionSpec.CLEARTEXT
                )
            )
            .addInterceptor(TokenInterceptor())
            .build()
    }

    fun httpClient(useHttps: Boolean): OkHttpClient =
        if (useHttps) insecureClient else client

    /**
     * 构建基础 URL。
     */
    fun baseUrl(config: SettingsConfig): HttpUrl.Builder {
        val scheme = if (config.enableTls) "https" else "http"
        val host = config.ip.trim().ifBlank { "127.0.0.1" }
        val port = if (config.port > 0) config.port else 18080
        return HttpUrl.Builder().scheme(scheme).host(host).port(port)
    }

    // ---------------------------------------------------------------------
    // 请求执行
    // ---------------------------------------------------------------------

    fun get(config: SettingsConfig, path: String, query: Map<String, String?> = emptyMap()): WvpResponse {
        val urlBuilder = baseUrl(config)
        path.trim('/').split('/').forEach { if (it.isNotEmpty()) urlBuilder.addPathSegment(it) }
        query.forEach { (k, v) -> if (v != null) urlBuilder.addQueryParameter(k, v) }

        val request = Request.Builder().url(urlBuilder.build()).get().build()
        return execute(config, request)
    }

    fun postJson(config: SettingsConfig, path: String, body: Any? = null): WvpResponse {
        val urlBuilder = baseUrl(config)
        path.trim('/').split('/').forEach { if (it.isNotEmpty()) urlBuilder.addPathSegment(it) }

        val json = if (body == null) "{}" else gson.toJson(body)
        val request = Request.Builder()
            .url(urlBuilder.build())
            .post(json.toRequestBody(jsonMediaType))
            .build()
        return execute(config, request)
    }

    fun deleteJson(config: SettingsConfig, path: String, body: Any? = null): WvpResponse {
        val urlBuilder = baseUrl(config)
        path.trim('/').split('/').forEach { if (it.isNotEmpty()) urlBuilder.addPathSegment(it) }

        val json = if (body == null) "{}" else gson.toJson(body)
        val request = Request.Builder()
            .url(urlBuilder.build())
            .delete(json.toRequestBody(jsonMediaType))
            .build()
        return execute(config, request)
    }

    fun postForm(config: SettingsConfig, path: String, form: Map<String, String?> = emptyMap()): WvpResponse {
        val urlBuilder = baseUrl(config)
        path.trim('/').split('/').forEach { if (it.isNotEmpty()) urlBuilder.addPathSegment(it) }
        form.forEach { (k, v) -> if (v != null) urlBuilder.addQueryParameter(k, v) }

        val request = Request.Builder()
            .url(urlBuilder.build())
            .post("".toRequestBody(jsonMediaType))
            .build()
        return execute(config, request)
    }

    /**
     * 下载二进制内容（截图、报警快照等）。
     */
    fun getBytes(config: SettingsConfig, path: String, query: Map<String, String?> = emptyMap()): ByteArray? {
        val urlBuilder = baseUrl(config)
        path.trim('/').split('/').forEach { if (it.isNotEmpty()) urlBuilder.addPathSegment(it) }
        query.forEach { (k, v) -> if (v != null) urlBuilder.addQueryParameter(k, v) }

        val request = Request.Builder().url(urlBuilder.build()).get().build()
        return try {
            httpClient(config.enableTls).newCall(request).execute().use { response ->
                if (!response.isSuccessful) return null
                response.body?.bytes()
            }
        } catch (e: Exception) {
            null
        }
    }

    private fun execute(config: SettingsConfig, request: Request): WvpResponse {
        try {
            httpClient(config.enableTls).newCall(request).execute().use { response ->
                val rawBody = response.body?.string()
                val accessTokenHeader = response.header(TokenInterceptor.HEADER)

                if (response.code == 401 || response.code == 403) {
                    // 通知 UI 层会话已失效，由 UI 统一跳转登录页
                    SessionEvents.notifyExpired()
                    throw WvpException.unauthorized()
                }
                if (rawBody.isNullOrBlank()) {
                    throw WvpException.parse(IllegalStateException("empty body"))
                }
                return WvpResponse(rawBody, accessTokenHeader, response.code)
            }
        } catch (e: WvpException) {
            throw e
        } catch (e: UnknownHostException) {
            throw WvpException.noNetwork(e)
        } catch (e: ConnectException) {
            throw WvpException.noNetwork(e)
        } catch (e: SocketTimeoutException) {
            throw WvpException.timeout(e)
        } catch (e: IOException) {
            throw WvpException.noNetwork(e)
        }
    }

    /**
     * 原始响应，支持按类型反序列化。
     */
    class WvpResponse(
        val rawBody: String,
        /** 登录接口会在响应头回写 access-token */
        val accessTokenHeader: String?,
        val httpCode: Int
    ) {
        /**
         * 解析为三段式结果并校验 code。
         *
         * @throws WvpException code != 0 时抛出业务异常
         */
        fun <T> unwrap(clazz: Class<T>): T? {
            val result = tryParse(clazz) ?: throw WvpException.parse()
            if (!result.isSuccess) {
                throw WvpException.business(result.code, result.msg)
            }
            return result.data
        }

        fun <T> tryParse(clazz: Class<T>): ApiResult<T>? = try {
            gson.fromJson(rawBody, com.google.gson.reflect.TypeToken.getParameterized(ApiResult::class.java, clazz).type)
        } catch (e: JsonSyntaxException) {
            null
        }

        /**
         * 用于返回值为纯数组或字符串、但仍被包装成 data 的场景。
         */
        fun <T> unwrapType(type: java.lang.reflect.Type): T? {
            val result: ApiResult<T>? = try {
                gson.fromJson(rawBody, com.google.gson.reflect.TypeToken.getParameterized(ApiResult::class.java, type).type)
            } catch (e: JsonSyntaxException) {
                throw WvpException.parse(e)
            }
            if (result == null) throw WvpException.parse()
            if (!result.isSuccess) throw WvpException.business(result.code, result.msg)
            return result.data
        }

        /**
         * 未包装的原始 JSON（用于个别不经过 GlobalResponseAdvice 的接口）。
         */
        fun <T> raw(clazz: Class<T>): T? = try {
            gson.fromJson(rawBody, clazz)
        } catch (e: JsonSyntaxException) {
            throw WvpException.parse(e)
        }
    }
}
