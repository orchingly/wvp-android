package com.ly.wvp.data.api.dto

import com.google.gson.annotations.SerializedName

/**
 * 流媒体节点（/api/server/media_server/online/list）。
 */
data class MediaServerDto(
    @SerializedName("id") val id: String = "",
    @SerializedName("ip") val ip: String? = null,
    @SerializedName("streamIp") val streamIp: String? = null,
    @SerializedName("hookIp") val hookIp: String? = null,
    @SerializedName("httpPort") val httpPort: Int = 0,
    @SerializedName("httpSSlPort") val httpSslPort: Int = 0,
    @SerializedName("rtmpPort") val rtmpPort: Int = 0,
    @SerializedName("flvPort") val flvPort: Int = 0,
    @SerializedName("wsFlvPort") val wsFlvPort: Int = 0,
    @SerializedName("recordAssistPort") val recordAssistPort: Int = 0,
    @SerializedName("status") val status: Boolean = false,
    @SerializedName("rtpEnable") val rtpEnable: Boolean = false,
    @SerializedName("createTime") val createTime: String? = null,
    @SerializedName("updateTime") val updateTime: String? = null
)

/**
 * 通道同步状态（/api/device/query/sync_status）。
 */
data class SyncStatusDto(
    @SerializedName("total") val total: Int = 0,
    @SerializedName("current") val current: Int = 0,
    @SerializedName("errorMsg") val errorMsg: String? = null
) {
    val isFinished: Boolean get() = total > 0 && current >= total
}
