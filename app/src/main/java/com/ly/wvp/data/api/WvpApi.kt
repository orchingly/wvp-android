package com.ly.wvp.data.api

import com.google.gson.reflect.TypeToken
import com.ly.wvp.data.api.dto.AlarmDto
import com.ly.wvp.data.api.dto.CloudRecordDto
import com.ly.wvp.data.api.dto.DeviceChannelDto
import com.ly.wvp.data.api.dto.DeviceDto
import com.ly.wvp.data.api.dto.DownloadFileDto
import com.ly.wvp.data.api.dto.LoginDto
import com.ly.wvp.data.api.dto.MediaServerDto
import com.ly.wvp.data.api.dto.PageInfoDto
import com.ly.wvp.data.api.dto.StreamContentDto
import com.ly.wvp.data.api.dto.SyncStatusDto
import com.ly.wvp.data.api.dto.UserInfoDto
import com.ly.wvp.data.storage.SettingsConfig

/**
 * WVP-Pro 3.0 接口集合（P0 范围）。
 *
 * 全部方法为同步阻塞调用，调用方需在 IO 线程执行。
 * 失败统一抛 [WvpException]。
 */
class WvpApi(private val configProvider: () -> SettingsConfig) {

    private val config: SettingsConfig get() = configProvider()

    // ---------------------------------------------------------------------
    // 登录 / 会话
    // ---------------------------------------------------------------------

    /**
     * 登录。
     *
     * @param passwordMd5 32 位小写 md5 密码
     * @return 登录信息；accessToken 优先取自响应头，回退取响应体
     */
    fun login(username: String, passwordMd5: String): LoginDto {
        val response = WvpClient.get(
            config, "/api/user/login",
            mapOf("username" to username, "password" to passwordMd5)
        )
        val body = response.unwrap(LoginDto::class.java) ?: LoginDto()
        val token = response.accessTokenHeader?.takeIf { it.isNotBlank() } ?: body.accessToken
        return body.copy(accessToken = token)
    }

    /** 校验 token 是否仍然有效 */
    fun currentUser(): UserInfoDto? =
        WvpClient.postJson(config, "/api/user/userInfo").unwrap(UserInfoDto::class.java)

    // ---------------------------------------------------------------------
    // 设备
    // ---------------------------------------------------------------------

    fun queryDevices(page: Int, count: Int, query: String? = null, onlineOnly: Boolean? = null): PageInfoDto<DeviceDto> {
        val params = mutableMapOf<String, String?>(
            "page" to page.toString(),
            "count" to count.toString()
        )
        if (!query.isNullOrBlank()) params["query"] = query
        if (onlineOnly != null) params["status"] = onlineOnly.toString()

        return WvpClient.get(config, "/api/device/query/devices", params)
            .unwrapType(object : TypeToken<PageInfoDto<DeviceDto>>() {}.type) ?: PageInfoDto.empty()
    }

    fun deviceDetail(deviceId: String): DeviceDto? =
        WvpClient.get(config, "/api/device/query/devices/$deviceId").unwrap(DeviceDto::class.java)

    /** 触发通道目录同步 */
    fun syncChannels(deviceId: String): SyncStatusDto? =
        WvpClient.get(config, "/api/device/query/devices/$deviceId/sync").unwrap(SyncStatusDto::class.java)

    /** 查询通道同步进度 */
    fun syncStatus(deviceId: String): SyncStatusDto? =
        WvpClient.get(config, "/api/device/query/sync_status", mapOf("deviceId" to deviceId))
            .unwrap(SyncStatusDto::class.java)

    /** 查询设备在线状态 */
    fun deviceStatus(deviceId: String): String? =
        WvpClient.get(config, "/api/device/query/devices/$deviceId/status").unwrap(String::class.java)

    // ---------------------------------------------------------------------
    // 通道
    // ---------------------------------------------------------------------

    /**
     * 分页查询设备通道。
     *
     * 返回的 [DeviceChannelDto.deviceId] 是通道国标号，
     * [DeviceChannelDto.parentDeviceId] 是设备国标号。
     */
    fun queryChannels(
        deviceId: String,
        page: Int,
        count: Int,
        query: String? = null,
        onlineOnly: Boolean? = null,
        subDirectoryOnly: Boolean? = null
    ): PageInfoDto<DeviceChannelDto> {
        val params = mutableMapOf<String, String?>(
            "page" to page.toString(),
            "count" to count.toString()
        )
        if (!query.isNullOrBlank()) params["query"] = query
        if (onlineOnly != null) params["online"] = onlineOnly.toString()
        if (subDirectoryOnly != null) params["channelType"] = subDirectoryOnly.toString()

        return WvpClient.get(config, "/api/device/query/devices/$deviceId/channels", params)
            .unwrapType(object : TypeToken<PageInfoDto<DeviceChannelDto>>() {}.type) ?: PageInfoDto.empty()
    }

    /**
     * 分页查询所有通道（对应 Web 端全局通道列表 /api/common/channel/list）。
     */
    fun queryAllChannels(
        page: Int,
        count: Int,
        query: String? = null,
        onlineOnly: Boolean? = null
    ): PageInfoDto<DeviceChannelDto> {
        val params = mutableMapOf<String, String?>(
            "page" to page.toString(),
            "count" to count.toString()
        )
        if (!query.isNullOrBlank()) params["query"] = query
        if (onlineOnly != null) params["online"] = onlineOnly.toString()

        return WvpClient.get(config, "/api/common/channel/list", params)
            .unwrapType(object : TypeToken<PageInfoDto<DeviceChannelDto>>() {}.type) ?: PageInfoDto.empty()
    }

    // ---------------------------------------------------------------------
    // 播放
    // ---------------------------------------------------------------------

    /**
     * 开始点播。
     *
     * @param deviceId 设备国标编号（通常取通道的 parentDeviceId）
     * @param channelId 通道国标编号（通常取通道的 deviceId）
     */
    fun startPlay(deviceId: String, channelId: String): StreamContentDto? =
        WvpClient.get(config, "/api/play/start/$deviceId/$channelId").unwrap(StreamContentDto::class.java)

    /** 停止点播。必须与 startPlay 成对调用，否则服务端 SIP 会话与 RTP 端口不会释放。 */
    fun stopPlay(deviceId: String, channelId: String) {
        WvpClient.get(config, "/api/play/stop/$deviceId/$channelId")
    }

    // ---------------------------------------------------------------------
    // 云台
    // ---------------------------------------------------------------------

    /**
     * 云台控制（与网页端一致）。
     *
     * 走通用通道前端控制接口 GET /api/common/channel/front-end/ptz，
     * 与网页端 channelPtzPanel.vue 用的是同一条链路；
     * 旧接口 /api/front-end/ptz/{deviceId}/{channelId} 在新版服务端已不可用。
     *
     * @param channelKey 通道主键（CommonGBChannel.id，即 DeviceChannelDto.id），
     *                   **不是** 通道国标号
     * @param command left/right/up/down/upleft/upright/downleft/downright/zoomin/zoomout/stop
     * @param speed 速度 0-100（网页端默认 50），水平/垂直/变倍共用
     */
    fun ptz(channelKey: Int, command: String, speed: Int = PTZ_DEFAULT_SPEED) {
        WvpClient.get(
            config, "/api/common/channel/front-end/ptz",
            mapOf(
                "channelId" to channelKey.toString(),
                "command" to command,
                "panSpeed" to speed.toString(),
                "tiltSpeed" to speed.toString(),
                "zoomSpeed" to speed.toString()
            )
        )
    }

    companion object {
        /** 云台控制默认速度，与网页端保持一致 */
        const val PTZ_DEFAULT_SPEED = 50
    }

    // ---------------------------------------------------------------------
    // 云端录像
    // ---------------------------------------------------------------------

    /**
     * 查询某月存在云端录像的日期。
     *
     * @return 形如 ["2024-05-13", "2024-05-12"]
     */
    fun recordDates(app: String, stream: String, year: Int, month: Int): List<String> {
        return WvpClient.get(
            config, "/api/cloud/record/date/list",
            mapOf(
                "app" to app,
                "stream" to stream,
                "year" to year.toString(),
                "month" to month.toString()
            )
        ).unwrapType(object : TypeToken<List<String>>() {}.type) ?: emptyList()
    }

    /**
     * 分页查询云端录像。
     *
     * @param startTime 格式 yyyy-MM-dd HH:mm:ss
     * @param endTime   格式 yyyy-MM-dd HH:mm:ss
     */
    fun queryRecords(
        app: String,
        stream: String,
        startTime: String,
        endTime: String,
        page: Int = 1,
        count: Int = 200,
        mediaServerId: String? = null
    ): PageInfoDto<CloudRecordDto> {
        val params = mutableMapOf<String, String?>(
            "page" to page.toString(),
            "count" to count.toString(),
            "app" to app,
            "stream" to stream,
            "startTime" to startTime,
            "endTime" to endTime
        )
        if (!mediaServerId.isNullOrBlank()) params["mediaServerId"] = mediaServerId

        return WvpClient.get(config, "/api/cloud/record/list", params)
            .unwrapType(object : TypeToken<PageInfoDto<CloudRecordDto>>() {}.type) ?: PageInfoDto.empty()
    }

    /**
     * 获取录像播放地址。
     *
     * 服务端返回 httpPath/httpsPath 直链（ZLM downloadFile），
     * 本环境 ZLM 未开启 general.secret，可直接播放。
     */
    /**
     * 加载录像文件形成播放地址。
     *
     * 这是云端录像【播放】的正确接口，返回与直播相同的 [StreamContentDto]，
     * 含 ws_flv / fmp4 / hls 等标准流地址。
     *
     * 注意：不要用 [recordPlayPath]，那个是 ZLM 的 downloadFile 直链，
     * 仅适用于浏览器下载，且在新版 ZLM 下需要 secret 鉴权（会 401）。
     *
     * @param app 应用名，通常为 "rtp"
     * @param stream 流 ID，格式 {设备国标号}_{通道国标号}
     * @param cloudRecordId 录像记录 ID
     */
    fun loadRecord(app: String, stream: String, cloudRecordId: Int): StreamContentDto? =
        WvpClient.get(
            config, "/api/cloud/record/loadRecord",
            mapOf(
                "app" to app,
                "stream" to stream,
                "cloudRecordId" to cloudRecordId.toString()
            )
        ).unwrap(StreamContentDto::class.java)

    /**
     * 定位录像播放进度。
     *
     * 云端录像通过 loadRecord 得到的是 mp4 实时转码流，
     * 客户端播放器内的 seek 对它无效（会一直转圈），
     * 必须由服务端让 ZLM 转码时跳到指定位置。
     *
     * @param mediaServerId 流所属节点 ID，取自 [StreamContentDto.mediaServerId]
     * @param app 应用名，取自 [StreamContentDto.app]
     * @param stream 流 ID，取自 [StreamContentDto.stream]（注意是 loadRecord 生成的临时流）
     * @param seek 定位位置，**单位毫秒**（与 Web 端一致，从录像开始算起）
     * @param schema 与当前播放协议一致，fmp4 流传 "fmp4"，否则 "ts"
     */
    fun seekRecord(
        mediaServerId: String,
        app: String,
        stream: String,
        seek: Double,
        schema: String = "fmp4"
    ) {
        WvpClient.get(
            config, "/api/cloud/record/seek",
            mapOf(
                "mediaServerId" to mediaServerId,
                "app" to app,
                "stream" to stream,
                "seek" to seek.toString(),
                "schema" to schema
            )
        )
    }

    /**
     * 获取录像【下载】地址。
     *
     * 返回 ZLM 的 downloadFile 直链，仅供下载文件使用；
     * 新版 ZLM 开启 API 鉴权时会返回 401，因此不能用于播放。
     */
    fun recordPlayPath(recordId: Int): DownloadFileDto? =
        WvpClient.get(config, "/api/cloud/record/play/path", mapOf("recordId" to recordId.toString()))
            .unwrap(DownloadFileDto::class.java)

    /**
     * 收藏 / 取消收藏单个录像文件。
     *
     * @param collect true 收藏；false 取消收藏
     * @return 受影响的行数（1 表示成功，0 表示未找到记录）
     */
    fun setRecordCollect(recordId: Int, collect: Boolean): Int {
        val path = if (collect) "/api/cloud/record/collect/add"
        else "/api/cloud/record/collect/delete"
        return WvpClient.get(config, path, mapOf("recordId" to recordId.toString()))
            .unwrap(Int::class.javaObjectType) ?: 0
    }

    /**
     * 删除云端录像文件。
     *
     * @param ids 录像 ID 列表
     */
    fun deleteRecords(ids: List<Int>) {
        val response = WvpClient.deleteJson(
            config, "/api/cloud/record/delete",
            mapOf("ids" to ids)
        )
        response.unwrap(Any::class.java)
    }

    // ---------------------------------------------------------------------
    // 报警
    // ---------------------------------------------------------------------

    /**
     * 分页查询报警。
     *
     * 服务端不支持按设备/通道过滤，调用方需用
     * [AlarmDto.channelDeviceId] 本地筛选。
     *
     * @param beginTime 格式 yyyy-MM-dd HH:mm:ss
     * @param endTime   格式 yyyy-MM-dd HH:mm:ss
     */
    fun queryAlarms(
        page: Int,
        count: Int,
        beginTime: String? = null,
        endTime: String? = null,
        alarmTypes: List<String>? = null
    ): PageInfoDto<AlarmDto> {
        val params = mutableMapOf<String, String?>(
            "page" to page.toString(),
            "count" to count.toString()
        )
        if (!beginTime.isNullOrBlank()) params["beginTime"] = beginTime
        if (!endTime.isNullOrBlank()) params["endTime"] = endTime
        if (!alarmTypes.isNullOrEmpty()) params["alarmType"] = alarmTypes.joinToString(",")

        return WvpClient.get(config, "/api/alarm/list", params)
            .unwrapType(object : TypeToken<PageInfoDto<AlarmDto>>() {}.type) ?: PageInfoDto.empty()
    }

    /** 报警快照（JPEG 字节流；无快照时返回 null） */
    fun alarmSnap(id: Long): ByteArray? =
        WvpClient.getBytes(config, "/api/alarm/snap/$id")

    // ---------------------------------------------------------------------
    // 流媒体节点
    // ---------------------------------------------------------------------

    fun onlineMediaServers(): List<MediaServerDto> {
        return WvpClient.get(config, "/api/server/media_server/online/list")
            .unwrapType(object : TypeToken<List<MediaServerDto>>() {}.type) ?: emptyList()
    }

    // ---------------------------------------------------------------------
    // 图片
    // ---------------------------------------------------------------------

    /**
     * 通道缩略图。
     *
     * 该接口只读取服务端 snap 目录中已存在的截图文件，
     * 设备未开启定时抓图时会返回 204（此处返回 null）。
     */
    fun channelSnap(deviceId: String, channelId: String): ByteArray? =
        WvpClient.getBytes(config, "/api/device/query/snap/$deviceId/$channelId")
}
