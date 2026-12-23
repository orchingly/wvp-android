package com.ly.wvp.data.api.dto

import com.google.gson.annotations.SerializedName

/**
 * 国标通道模型。
 * 支持设备专属通道接口 (/api/device/query/devices/{deviceId}/channels)
 * 及全局通道接口 (/api/common/channel/list)。
 */
data class DeviceChannelDto(
    /** 数据库自增主键 */
    @SerializedName("id", alternate = ["gbId"]) val id: Int = 0,
    /** 通道国标编号 —— 点播接口的 channelId 参数 */
    @SerializedName("deviceId", alternate = ["gbDeviceId"]) val deviceId: String = "",
    /** 所属设备国标编号 —— 点播接口的 deviceId 参数 */
    @SerializedName("parentDeviceId", alternate = ["gbParentId"]) val parentDeviceId: String? = null,
    @SerializedName("parentName") val parentName: String? = null,
    @SerializedName("name", alternate = ["gbName"]) val name: String? = null,
    @SerializedName("manufacturer", alternate = ["gbManufacturer"]) val manufacturer: String? = null,
    @SerializedName("model", alternate = ["gbModel"]) val model: String? = null,
    /** "ON" / "OFF" / "1" / "0" */
    @SerializedName("status", alternate = ["gbStatus"]) val status: String? = null,
    /** 摄像机结构类型 */
    @SerializedName("ptzType", alternate = ["gbPtzType"]) val ptzType: Int? = null,
    @SerializedName("ptzTypeText") val ptzTypeText: String? = null,
    @SerializedName("hasAudio") val hasAudio: Boolean = false,
    /** 子设备数，> 0 表示是子目录 */
    @SerializedName("subCount") val subCount: Int = 0,
    /** 0-普通通道 1-行政区划 2-业务分组/虚拟组织 */
    @SerializedName("channelType") val channelType: Int = 0,
    @SerializedName("civilCode", alternate = ["gbCivilCode"]) val civilCode: String? = null,
    @SerializedName("address", alternate = ["gbAddress"]) val address: String? = null,
    @SerializedName("longitude", alternate = ["gbLongitude"]) val longitude: Double? = null,
    @SerializedName("latitude", alternate = ["gbLatitude"]) val latitude: Double? = null,
    @SerializedName("ipAddress", alternate = ["gbIpAddress"]) val ipAddress: String? = null,
    @SerializedName("port", alternate = ["gbPort"]) val port: Int = 0,
    /**
     * 全局通道接口 (/api/common/channel/list) 返回的流 ID，
     * 固定格式 `<设备国标号>_<通道国标号>`，例如
     * "34020000001320000004_34020000001320000001"。
     */
    @SerializedName("streamId") val streamId: String? = null
) {
    val isOnline: Boolean
        get() = status.equals("ON", ignoreCase = true) ||
                status == "1" ||
                status.equals("true", ignoreCase = true)

    val supportsPtz: Boolean get() = true

    val isSubDirectory: Boolean get() = subCount > 0

    val displayName: String get() = name?.takeIf { it.isNotBlank() } ?: deviceId

    /**
     * 解析父设备（所属 GB28181 设备）的国标编号 —— 点播 / 快照接口的第 1 个参数。
     *
     * 优先级：
     *  1. [parentDeviceId]（设备通道接口返回）
     *  2. 从 [streamId] 解析，格式 `<parentDeviceId>_<channelDeviceId>`
     *     （全局通道接口只有 streamId，parentDeviceId/gbParentId 为 null）
     *  3. 兜底使用 [deviceId]
     */
    fun resolveParentDeviceId(): String {
        parentDeviceId?.takeIf { it.isNotBlank() }?.let { return it }
        resolveParentFromStreamId()?.let { return it }
        return deviceId
    }

    private fun resolveParentFromStreamId(): String? {
        val sid = streamId?.takeIf { it.isNotBlank() } ?: return null
        // 格式固定为 "<parent>_<channel>"，从末尾切分避免设备号内部出现下划线
        val idx = sid.lastIndexOf('_')
        if (idx <= 0 || idx >= sid.length - 1) return null
        return sid.substring(0, idx).takeIf { it.isNotBlank() }
    }
}
