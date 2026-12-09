package com.ly.wvp.data.api.dto

import com.google.gson.annotations.SerializedName

/**
 * 报警条目（/api/alarm/list 的 data.list 元素）。
 *
 * 服务端由 GB28181 AlarmNotify 异步落库，只有单个时间点 alarmTime，
 * 没有结束时间 —— 时间轴上只能画单点标记。
 *
 * 服务端 /api/alarm/list 不支持按设备/通道过滤，
 * 客户端需用 [channelDeviceId] 本地筛选。
 */
data class AlarmDto(
    @SerializedName("id") val id: Long = 0L,
    /** 通道数据库主键 */
    @SerializedName("channelId") val channelId: Int = 0,
    /** 通道国标编号 —— 用它做本地过滤 */
    @SerializedName("channelDeviceId") val channelDeviceId: String? = null,
    @SerializedName("channelName") val channelName: String? = null,
    @SerializedName("description") val description: String? = null,
    @SerializedName("snapPath") val snapPath: String? = null,
    @SerializedName("recordPath") val recordPath: String? = null,
    @SerializedName("longitude") val longitude: Double? = null,
    @SerializedName("latitude") val latitude: Double? = null,
    /** 报警类型，取值见 [AlarmType] */
    @SerializedName("alarmType") val alarmType: String? = null,
    /** 报警时间，毫秒时间戳 */
    @SerializedName("alarmTime") val alarmTime: Long = 0L
)

/**
 * GB28181 报警类型枚举（服务端 AlarmType，共 29 项）。
 */
enum class AlarmType(val description: String) {
    VideoLoss("视频丢失报警"),
    DeviceTamper("设备防拆报警"),
    StorageFull("存储设备磁盘满报警"),
    DeviceHighTemperature("设备高温报警"),
    DeviceLowTemperature("设备低温报警"),
    ManualVideo("人工视频报警"),
    MotionDetection("运动目标检测报警"),
    LeftObjectDetection("遗留物检测报警"),
    ObjectRemovalDetection("物体移除检测报警"),
    TripwireDetection("绊线检测报警"),
    IntrusionDetection("入侵检测报警"),
    MobileDetection("移动侦测报警"),
    VideoOcclusion("视频遮挡报警"),
    ReverseDetection("逆行检测报警"),
    LoiteringDetection("徘徊检测报警"),
    FlowStatistics("流量统计报警"),
    DensityDetection("密度检测报警"),
    VideoAbnormal("视频异常检测报警"),
    RapidMovement("快速移动报警"),
    StorageFault("存储设备磁盘故障报警"),
    StorageFanFault("存储设备风扇故障报警"),
    SoundAbnormal("声音异常报警"),
    SignalAbnormal("信号量异常报警"),
    IllegalAccess("非法访问报警"),
    Defocus("虚焦报警"),
    SceneChange("场景变更报警"),
    CrowdGathering("人员聚集报警"),
    ParkingDetection("停车侦测报警"),
    Other("其他报警");

    companion object {
        fun parse(raw: String?): AlarmType? =
            values().firstOrNull { it.name.equals(raw, ignoreCase = true) }

        fun descriptionOf(raw: String?): String =
            parse(raw)?.description ?: (raw ?: "未知报警")
    }
}
