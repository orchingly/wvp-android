package com.ly.wvp.data.api

import com.ly.wvp.auth.TokenSession
import okhttp3.Interceptor
import okhttp3.Response
import okhttp3.HttpUrl

/**
 * 在请求上注入 access-token。
 *
 * WVP 支持两种传递方式：
 *  - 请求头 access-token（推荐）
 *  - URL 参数 access-token
 *
 * 这里统一使用请求头，避免 token 出现在 URL 中被日志记录。
 * 图片接口（/snap）为白名单免鉴权，注入也无害。
 */
class TokenInterceptor : Interceptor {

    override fun intercept(chain: Interceptor.Chain): Response {
        val origin = chain.request()
        val token = TokenSession.getToken()

        val request = if (token.isBlank()) {
            origin
        } else {
            origin.newBuilder()
                .header(HEADER, token)
                .build()
        }
        return chain.proceed(request)
    }

    companion object {
        const val HEADER = TokenSession.TOKEN_HEADER
    }
}

/**
 * 构建带 token 的 HttpUrl.Builder 备用入口。
 *
 * 保留给无法使用拦截器的场景（例如直接交给第三方播放器的 URL 签名）。
 */
fun HttpUrl.Builder.withToken(): HttpUrl.Builder {
    val token = TokenSession.getToken()
    if (token.isNotBlank()) {
        addQueryParameter(TokenInterceptor.HEADER, token)
    }
    return this
}
