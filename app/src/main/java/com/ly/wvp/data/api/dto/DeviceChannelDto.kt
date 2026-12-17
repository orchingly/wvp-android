package com.ly.wvp.data.api.dto

import com.google.gson.annotations.SerializedName

/**
 * 国标通道（/api/device/query/devices/{deviceId}/channels）。
 *
 * 字段语义极易混淆，务必按下列注释使用。
 *
 * 服务端 SQL（DeviceChannelProvider.getBaseSelectSql）：
 *   coalesce(dc.gb_device_id, dc.device_id) as device_id        -> JSON "deviceId"
 *   d.device_id                            as parent_device_id -> JSON "parentDeviceId"
 *
 * 即：
 *  - [deviceId]       = 通道国标编号（点播/云台接口的第 2 个参数）
 *  - [parentDeviceId] = 所属设备的国标编号（点播/云台接口的第 1 个参数）
 *  - [id]             = 数据库自增主键（仅 /api/common/channel 系列接口使用）
 *
 * 传反 deviceId / parentDeviceId 会导致点播 500。
 */
data class DeviceChannelDto(
    /** 数据库自增主键 */
    @SerializedName("id") val id: Int = 0,
    /** 通道国标编号 —— 点播接口的 channelId 参数 */
    @SerializedName("deviceId") val deviceId: String = "",
    /** 所属设备国标编号 —— 点播接口的 deviceId 参数 */
    @SerializedName("parentDeviceId") val parentDeviceId: String? = null,
    @SerializedName("parentName") val parentName: String? = null,
    @SerializedName("name") val name: String? = null,
    @SerializedName("manufacturer") val manufacturer: String? = null,
    @SerializedName("model") val model: String? = null,
    /** "ON" / "OFF"，注意不是布尔值 */
    @SerializedName("status") val status: String? = null,
    /** 摄像机结构类型：1-球机 2-半球 3-固定枪机 4-遥控枪机 5-遥控半球 6/7-多目 98-会议 99-移动设备 */
    @SerializedName("ptzType") val ptzType: Int? = null,
    @SerializedName("ptzTypeText") val ptzTypeText: String? = null,
    @SerializedName("hasAudio") val hasAudio: Boolean = false,
    /** 子设备数，> 0 表示是子目录 */
    @SerializedName("subCount") val subCount: Int = 0,
    /** 0-普通通道 1-行政区划 2-业务分组/虚拟组织 */
    @SerializedName("channelType") val channelType: Int = 0,
    @SerializedName("civilCode") val civilCode: String? = null,
    @SerializedName("address") val address: String? = null,
    @SerializedName("longitude") val longitude: Double? = null,
    @SerializedName("latitude") val latitude: Double? = null,
    @SerializedName("ipAddress") val ipAddress: String? = null,
    @SerializedName("port") val port: Int = 0
) {
    val isOnline: Boolean get() = status.equals("ON", ignoreCase = true)

    /**
     * 是否支持云台控制。
     *
     * 页面侧不再做客户端能力拦截：GB28181 设备的 ptzType（目录上报的结构类型）
     * 常常缺失或不准确，拦截反而会误伤可用通道；是否响应云台由设备与服务端决定。
     * 因此这里恒为 true。
     */
    val supportsPtz: Boolean get() = true

    val isSubDirectory: Boolean get() = subCount > 0

    val displayName: String get() = name?.takeIf { it.isNotBlank() } ?: deviceId
}
