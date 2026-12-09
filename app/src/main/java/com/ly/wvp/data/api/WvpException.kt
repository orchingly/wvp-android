package com.ly.wvp.data.api

/**
 * 统一的 WVP 接口异常。
 *
 * 区分四类：
 *  - [KIND_NO_NETWORK]     无网络 / DNS 失败 / 连接被拒
 *  - [KIND_TIMEOUT]        连接或读取超时
 *  - [KIND_UNAUTHORIZED]   鉴权失败（HTTP 401/403 或服务端鉴权错误码）
 *  - [KIND_BUSINESS]       服务端返回 code != 0 的业务错误
 *  - [KIND_PARSE]          响应体解析失败
 */
class WvpException(
    val kind: Int,
    val code: Int = -1,
    override val message: String,
    override val cause: Throwable? = null
) : Exception(message, cause) {

    val isAuthError: Boolean get() = kind == KIND_UNAUTHORIZED

    companion object {
        const val KIND_NO_NETWORK = 1
        const val KIND_TIMEOUT = 2
        const val KIND_UNAUTHORIZED = 3
        const val KIND_BUSINESS = 4
        const val KIND_PARSE = 5

        /**
         * 服务端鉴权相关错误码。
         *
         * 401/403 来自 WVP 的 AnonymousAuthenticationEntryPoint
         * （token 缺失/过期时返回 HTTP 401 + body.code = 401）；
         * -999/-998 为旧版本遗留码，一并兼容。
         */
        private val AUTH_CODES = setOf(401, 403, -999, -998)

        fun noNetwork(cause: Throwable? = null) = WvpException(
            KIND_NO_NETWORK, -1, "网络不可用", cause
        )

        fun timeout(cause: Throwable? = null) = WvpException(
            KIND_TIMEOUT, -1, "连接超时", cause
        )

        fun unauthorized(msg: String = "登录已失效") = WvpException(
            KIND_UNAUTHORIZED, 401, msg
        )

        fun business(code: Int, msg: String?): WvpException {
            val isAuth = code in AUTH_CODES
            if (isAuth) {
                // 统一在异常构造处通知全局，避免调用方遗漏
                SessionEvents.notifyExpired()
            }
            return WvpException(
                if (isAuth) KIND_UNAUTHORIZED else KIND_BUSINESS,
                code,
                msg?.takeIf { it.isNotBlank() } ?: "请求失败（$code）"
            )
        }

        fun parse(cause: Throwable? = null) = WvpException(
            KIND_PARSE, -1, "数据解析失败", cause
        )
    }
}
