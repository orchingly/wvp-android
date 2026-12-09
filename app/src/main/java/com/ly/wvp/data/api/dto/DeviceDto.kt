package com.ly.wvp.data.api.dto

import com.google.gson.annotations.SerializedName

/**
 * 国标设备（/api/device/query/devices）。
 *
 * 全字段映射，UI 只使用其中一部分。
 */
data class DeviceDto(
    @SerializedName("deviceId") val deviceId: String = "",
    @SerializedName("name") val name: String? = null,
    @SerializedName("onLine") val onLine: Boolean = false,
    @SerializedName("channelCount") val channelCount: Int = 0,
    @SerializedName("manufacturer") val manufacturer: String? = null,
    @SerializedName("model") val model: String? = null,
    @SerializedName("firmware") val firmware: String? = null,
    @SerializedName("transport") val transport: String? = null,
    @SerializedName("streamMode") val streamMode: String? = null,
    @SerializedName("ip") val ip: String? = null,
    @SerializedName("port") val port: Int = 0,
    @SerializedName("hostAddress") val hostAddress: String? = null,
    @SerializedName("serverId") val serverId: String? = null,
    @SerializedName("mediaServerId") val mediaServerId: String? = null,
    @SerializedName("geoCoordSys") val geoCoordSys: String? = null,
    @SerializedName("createTime") val createTime: String? = null,
    @SerializedName("updateTime") val updateTime: String? = null
) {
    /** 展示名：优先 name，回退 deviceId */
    val displayName: String get() = name?.takeIf { it.isNotBlank() } ?: deviceId
}
