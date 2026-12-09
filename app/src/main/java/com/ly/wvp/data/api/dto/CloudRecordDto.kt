package com.ly.wvp.data.api.dto

import com.google.gson.annotations.SerializedName

/**
 * 云端录像条目（/api/cloud/record/list 的 data.list 元素）。
 *
 * 注意 timeLen 服务端为 double（值形如 300000.0），
 * 必须用 Double 接收，否则 Gson 反序列化到 Long 会失败。
 */
data class CloudRecordDto(
    @SerializedName("id") val id: Int = 0,
    @SerializedName("app") val app: String? = null,
    @SerializedName("stream") val stream: String? = null,
    @SerializedName("callId") val callId: String? = null,
    /** 毫秒时间戳 */
    @SerializedName("startTime") val startTime: Long = 0L,
    /** 毫秒时间戳 */
    @SerializedName("endTime") val endTime: Long = 0L,
    @SerializedName("mediaServerId") val mediaServerId: String? = null,
    @SerializedName("fileName") val fileName: String? = null,
    @SerializedName("filePath") val filePath: String? = null,
    @SerializedName("folder") val folder: String? = null,
    @SerializedName("collect") val collect: Boolean = false,
    @SerializedName("reserve") val reserve: Boolean = false,
    @SerializedName("fileSize") val fileSize: Long = 0L,
    /** 时长（毫秒），服务端为 double */
    @SerializedName("timeLen") val timeLen: Double = 0.0,
    @SerializedName("serverId") val serverId: String? = null
) {
    /** 时长的毫秒整数形式 */
    val durationMillis: Long get() = timeLen.toLong()

    /** 由 stream 解析出设备国标号（stream 格式：deviceId_channelId） */
    val streamDeviceId: String? get() = stream?.substringBefore('_')

    /** 由 stream 解析出通道国标号 */
    val streamChannelId: String? get() = stream?.substringAfter('_', "")
}

/**
 * 录像播放地址（/api/cloud/record/play/path）。
 */
data class DownloadFileDto(
    @SerializedName("httpPath") val httpPath: String? = null,
    @SerializedName("httpsPath") val httpsPath: String? = null,
    @SerializedName("httpDomainPath") val httpDomainPath: String? = null,
    @SerializedName("httpsDomainPath") val httpsDomainPath: String? = null
) {
    fun pick(useHttps: Boolean): String? =
        if (useHttps) httpsPath ?: httpsDomainPath ?: httpPath ?: httpDomainPath
        else httpPath ?: httpDomainPath ?: httpsPath ?: httpsDomainPath
}
