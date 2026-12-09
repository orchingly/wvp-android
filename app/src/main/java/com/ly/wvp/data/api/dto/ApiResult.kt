package com.ly.wvp.data.api.dto

import com.google.gson.annotations.SerializedName

/**
 * WVP 服务端统一响应包装（由 GlobalResponseAdvice 自动包装）。
 *
 * 结构为 code / msg / data 三段式，code == 0 表示成功。
 */
data class ApiResult<T>(
    @SerializedName("code") val code: Int = -1,
    @SerializedName("msg") val msg: String? = null,
    @SerializedName("data") val data: T? = null
) {
    val isSuccess: Boolean get() = code == SUCCESS

    companion object {
        const val SUCCESS = 0
        /** 服务端通用业务错误码（对应 ErrorCode.ERROR100） */
        const val ERROR_BUSINESS = -1
        /** 客户端自定义的解析失败码 */
        const val ERROR_PARSE = -2
    }
}
