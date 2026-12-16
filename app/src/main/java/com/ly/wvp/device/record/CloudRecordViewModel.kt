package com.ly.wvp.device.record

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.ly.wvp.data.api.ApiProvider
import com.ly.wvp.data.api.WvpException
import com.ly.wvp.data.api.dto.CloudRecordDto
import com.ly.wvp.data.api.dto.StreamContentDto
import com.ly.wvp.data.model.CloudRecordPlayState
import com.ly.wvp.util.FormatUtil
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.Calendar

/**
 * 云端录像播放 ViewModel。
 *
 * 职责：
 *  - 按天加载录像片段与报警
 *  - 提供播放地址（含跨片段自动连播）
 *  - 定位播放进度（seek）
 *  - 收藏 / 取消收藏
 *
 * 时间坐标约定：所有与时间轴相关的量都是「当天 0 点起的秒数」。
 *
 * ## seek 设计（与 Web 端保持一致）
 *
 * ZLM 把 mp4 文件当作实时流推送（loadRecord → loadMP4File），客户端播放器
 * 的本地 seek 对它无效。正确做法是让 ZLM 在【同一个转码任务】内跳转：
 *
 *  1. 调 /api/cloud/record/seek（底层 seekRecordStamp）让当前转码任务跳到新位置
 *  2. 播放器【不重连】，由 ZLM 继续在同一路 FLV/FMP4 连接上推送跳转后的帧
 *
 * 绝对不能调用 loadRecord 重连：loadMP4File 的建流 stream 带随机后缀
 * （见 ZLMMediaNodeServerService#loadMP4File），重连会产生全新的转码任务，
 * 从第 0 帧开始，表现就是「拖完进度条又从头播放」。
 */
class CloudRecordViewModel : ViewModel() {

    private val _state = MutableStateFlow(CloudRecordPlayState())
    val state: StateFlow<CloudRecordPlayState> = _state.asStateFlow()

    /** 需要播放器加载新地址时发射（仅在切换片段 / 重开页面时使用） */
    private val _playCommand = MutableSharedFlow<PlayCommand>(extraBufferCapacity = 1)
    val playCommand: SharedFlow<PlayCommand> = _playCommand.asSharedFlow()

    /** 需要在【不重连】的前提下把播放位置跳过去时发射 */
    private val _seekCommand = MutableSharedFlow<SeekCommand>(extraBufferCapacity = 1)
    val seekCommand: SharedFlow<SeekCommand> = _seekCommand.asSharedFlow()

    /** 云录像的 app 名，服务端默认使用 rtp */
    private var app = "rtp"

    /** 流 ID：{设备国标号}_{通道国标号} */
    private var stream = ""

    /** 当前通道的国标编号，用于过滤报警 */
    private var channelDeviceId = ""

    /** 当前正在播放的流信息，供 seek 使用 */
    private var currentStream: StreamContentDto? = null

    /** 当前流的协议，决定 seek 时的 schema 参数 */
    private var currentSchema: String = "fmp4"

    /** 当前正在播放的流地址，seek 后重连同一路流时复用 */
    private var currentPlayUrl: String? = null

    /**
     * 本段当前播放位置（毫秒），用于判断本段是否被播放器提前播完。
     *
     * seek 之后播放器的本地 position 会长时间停留在 0（ZLM 跳转的帧时间戳
     * 由播放器内核内部处理，不反映到 GSY 的 currentPosition 上），
     * 因此「本段结束」不能再靠 position 判断，必须用服务端 seek 位置 + 墙钟累计。
     */
    private var seekAnchorMs: Long = 0L

    /** seekAnchorMs 对应的墙钟时间 */
    private var seekAnchorAt: Long = 0L

    fun bind(channelName: String, streamId: String, channelId: String) {
        if (this.stream == streamId && _state.value.records.isNotEmpty()) return
        this.stream = streamId
        this.channelDeviceId = channelId
        _state.update { it.copy(channelName = channelName) }

        // 默认进入最近有录像的日期；先按月加载打点，再定位到具体某天
        loadMonth(todayStart())
    }

    // ---------------------------------------------------------------------
    // 日期
    // ---------------------------------------------------------------------

    /** 切换日期 */
    fun selectDay(dayStart: Long) {
        if (dayStart == _state.value.selectedDayStart) return
        loadDay(dayStart)
    }

    /** 切到前一天 / 后一天，仅在有录像的日期之间跳转 */
    fun stepDay(forward: Boolean) {
        val dates = _state.value.recordDates.toSortedSet()
        if (dates.isEmpty()) return

        val current = FormatUtil.formatDate(
            yearOf(_state.value.selectedDayStart),
            monthOf(_state.value.selectedDayStart),
            dayOf(_state.value.selectedDayStart)
        )
        val candidates = if (forward) {
            dates.filter { it > current }
        } else {
            dates.filter { it < current }
        }
        val target = if (forward) candidates.firstOrNull() else candidates.lastOrNull()
        target?.let { parseDateToDayStart(it)?.let(::loadDay) }
    }

    /**
     * 加载指定月份的有录像日期，并选中该月内最近一天。
     */
    private fun loadMonth(dayStart: Long) {
        viewModelScope.launch {
            _state.update { it.copy(loading = true, error = null) }

            val result = withContext(Dispatchers.IO) {
                runCatching {
                    ApiProvider.api().recordDates(
                        app = app,
                        stream = stream,
                        year = yearOf(dayStart),
                        month = monthOf(dayStart)
                    )
                }
            }

            result.onSuccess { dates ->
                _state.update { it.copy(recordDates = dates.toSet()) }
                // 优先今天，其次该月最近一天
                val todayKey = FormatUtil.formatDate(
                    yearOf(dayStart), monthOf(dayStart), dayOf(dayStart)
                )
                val targetKey = when {
                    dates.contains(todayKey) -> todayKey
                    dates.isNotEmpty() -> dates.maxOrNull()
                    else -> null
                }
                val targetDay = targetKey?.let { parseDateToDayStart(it) }
                if (targetDay != null) {
                    loadDay(targetDay)
                } else {
                    _state.update {
                        it.copy(
                            loading = false,
                            selectedDayStart = dayStart,
                            records = emptyList(),
                            alarms = emptyList(),
                            playingIndex = -1,
                            totalCount = 0,
                            totalSize = 0
                        )
                    }
                }
            }.onFailure { e ->
                _state.update { it.copy(loading = false, error = resolveError(e)) }
            }
        }
    }

    /**
     * 加载某一天的录像片段与报警。
     */
    private fun loadDay(dayStart: Long) {
        viewModelScope.launch {
            _state.update {
                it.copy(
                    loading = true,
                    error = null,
                    selectedDayStart = dayStart,
                    playingIndex = -1,
                    playheadSec = 0,
                    // 切天时退出批量选中态，避免选中项跨天残留
                    selectionMode = false,
                    selectedIds = emptySet()
                )
            }

            val begin = FormatUtil.formatServerTime(dayStart)
            val end = FormatUtil.formatServerTime(dayStart + 24 * 3600 * 1000L - 1000L)

            val result = withContext(Dispatchers.IO) {
                runCatching {
                    val records = ApiProvider.api().queryRecords(
                        app = app,
                        stream = stream,
                        startTime = begin,
                        endTime = end,
                        page = 1,
                        count = 500
                    ).list.sortedBy { it.startTime }

                    // 报警接口不支持按通道过滤，拉当天后本地筛选
                    val alarms = runCatching {
                        ApiProvider.api().queryAlarms(
                            page = 1,
                            count = 2000,
                            beginTime = begin,
                            endTime = end
                        ).list.filter { it.channelDeviceId == channelDeviceId }
                    }.getOrDefault(emptyList())

                    records to alarms
                }
            }

            result.onSuccess { (records, alarms) ->
                _state.update {
                    it.copy(
                        loading = false,
                        records = records,
                        alarms = alarms,
                        totalCount = records.size,
                        totalSize = records.sumOf { r -> r.fileSize }
                    )
                }

            }.onFailure { e ->
                _state.update { it.copy(loading = false, error = resolveError(e)) }
            }
        }
    }

    // ---------------------------------------------------------------------
    // 播放
    // ---------------------------------------------------------------------

    /**
     * 播放指定片段（会重新 loadRecord 建流）。
     *
     * @param startOffsetSec 从该段的第几秒开始播，0 表示从头。
     *                       非 0 时会在建流成功后立即调用一次服务端 seek 定位，
     *                       因为 loadMP4File 建流总是从第 0 帧开始推。
     */
    fun playIndex(index: Int, startOffsetSec: Int = 0) {
        val records = _state.value.visibleRecords
        val record = records.getOrNull(index) ?: return
        val offsetSec = startOffsetSec.coerceIn(0, (record.durationMillis / 1000).toInt())
        viewModelScope.launch {
            _state.update {
                it.copy(
                    loadingRecord = true,
                    playingIndex = index,
                    playheadSec = startSecOf(record) + offsetSec
                )
            }

            // 用 loadRecord（与 Web 端一致），返回标准流地址；
            // 不用 play/path，那是 ZLM downloadFile 直链，需 secret 且仅用于下载。
            val result = withContext(Dispatchers.IO) {
                runCatching {
                    ApiProvider.api().loadRecord(app = app, stream = stream, cloudRecordId = record.id)
                }
            }

            result.onSuccess { content ->
                val useHttps = com.ly.wvp.data.storage.DataStorage.requireConfig().enableTls
                val picked = content?.pickPlayUrl(useHttps)
                android.util.Log.d(
                    "CloudRecordVM",
                    "recordId=${record.id} protocol=${picked?.protocol} offset=$offsetSec url=${picked?.url}"
                )
                val url = picked?.url
                if (url.isNullOrBlank()) {
                    _state.update { it.copy(loadingRecord = false, error = "未获取到播放地址") }
                    return@onSuccess
                }
                // 记住当前流信息，供后续 seek 使用
                currentStream = content
                currentPlayUrl = url
                // schema 必须与实际播放协议一致，否则 ZLM 的 seekRecordStamp 找不到转码任务
                currentSchema = schemaOf(picked.protocol)
                seekAnchorMs = offsetSec * 1000L
                seekAnchorAt = System.currentTimeMillis()
                _state.update { it.copy(loadingRecord = false) }
                _playCommand.tryEmit(PlayCommand(url, index, record.durationMillis, offsetSec))

                // loadMP4File 建流总是从第 0 帧开始推，
                // 若要从段内某个位置起播，必须建流成功后再让 ZLM 流内跳转一次。
                if (offsetSec > 0) {
                    // 等建流完成、播放器开始拉流后再 seek，否则转码任务尚未就绪
                    delay(PLAYER_READY_DELAY_MS)
                    seekCurrentRecord(offsetSec)
                }
            }.onFailure { e ->
                android.util.Log.e("CloudRecordVM", "loadRecord failed recordId=${record.id}", e)
                _state.update { it.copy(loadingRecord = false, error = resolveError(e)) }
            }
        }
    }

    /**
     * 定位播放进度。
     *
     * 只让 ZLM 在同一路流内跳转，**不重连播放器**（见类注释）。
     *
     * @param offsetSec 相对于本段录像开始的秒数
     */
    fun seekCurrentRecord(offsetSec: Int) {
        val stream = currentStream
        if (stream == null) {
            android.util.Log.w("CloudRecordVM", "seek ignored: currentStream is null")
            return
        }
        val serverId = stream.mediaServerId
        val appName = stream.app
        val streamId = stream.stream
        if (serverId.isNullOrBlank() || appName.isNullOrBlank() || streamId.isNullOrBlank()) {
            android.util.Log.w(
                "CloudRecordVM",
                "seek ignored: mediaServerId=$serverId app=$appName stream=$streamId"
            )
            return
        }

        val record = _state.value.currentRecord ?: return
        val maxSec = (record.durationMillis / 1000).toInt()
        val capped = offsetSec.coerceIn(0, maxSec)
        // 服务端 seek 的 seek 参数是毫秒（与 Web 端一致），不是秒
        val seekMs = capped * 1000.0

        // 记录 seek 锚点：播放器 position 不会跟着跳，后续靠锚点 + 墙钟推算
        seekAnchorMs = capped * 1000L
        seekAnchorAt = System.currentTimeMillis()

        // 游标立即跟随
        _state.update { it.copy(playheadSec = startSecOf(record) + capped) }
        // 通知 UI 把播放器进度条指针移到目标位置（不重连）
        _seekCommand.tryEmit(
            SeekCommand(positionMs = capped * 1000L, durationMs = record.durationMillis)
        )

        viewModelScope.launch {
            val result = withContext(Dispatchers.IO) {
                runCatching {
                    ApiProvider.api().seekRecord(
                        mediaServerId = serverId,
                        app = appName,
                        stream = streamId,
                        seek = seekMs,
                        schema = currentSchema
                    )
                }
            }
            result.onFailure {
                android.util.Log.e(
                    "CloudRecordVM",
                    "seek failed offsetMs=$seekMs schema=$currentSchema",
                    it
                )
                _state.update { st -> st.copy(error = "定位失败，请重试") }
            }
            if (result.isSuccess) {
                android.util.Log.d("CloudRecordVM", "seek ok at $capped sec ($seekMs ms)")
            }
        }
    }

    /**
     * 用户正在时间墙上拖动选择位置。
     *
     * 该标记为 true 期间，[onPlaybackProgress] 不得用旧播放位置覆盖游标，
     * 否则用户拖到哪里都会被播放进度“拉回去”。
     * 松手后会持续一段时间，等待服务端 seek 真正生效。
     */
    private var userSeeking = false

    /**
     * 忽略播放回调的截止时间。
     *
     * 松手后播放器需要时间让 seek 生效，期间它上报的仍是旧位置；
     * 在这段时间内持续忽略，避免游标被拉回去。
     */
    private var userSeekUntil = 0L

    /** 拖动时间轴：只更新游标，不触发播放 */
    fun onSeekBarChanged(sec: Int) {
        userSeeking = true
        _state.update { it.copy(playheadSec = sec) }
    }

    /**
     * 松手：定位到最接近该时刻的片段。
     *
     * 若目标时刻仍落在当前正在播放的片段内，则只做流内 seek（不重连、不重新建流）；
     * 否则才切换到对应片段重新播放。
     */
    fun onSeekBarReleased(sec: Int) {
        // 松手：停止“拖动中”状态，但继续忽略播放回调一段时间，
        // 等服务端 seek 生效、播放器上报新位置后再交回控制权。
        userSeeking = false
        userSeekUntil = System.currentTimeMillis() + SEEK_SETTLE_MS

        val records = _state.value.visibleRecords
        if (records.isEmpty()) {
            userSeekUntil = 0L
            return
        }

        val playing = _state.value.playingIndex
        // 已经在播的片段，且目标时刻落在其区间内 → 流内 seek
        if (playing in records.indices) {
            val current = records[playing]
            if (sec in startSecOf(current)..endSecOf(current)) {
                seekCurrentRecord(sec - startSecOf(current))
                return
            }
        }

        // 优先选择包含该时刻的片段，否则选时间上最近的
        val containing = records.indexOfFirst { sec in startSecOf(it)..endSecOf(it) }
        val index = if (containing >= 0) {
            containing
        } else {
            records.indices.minByOrNull { kotlin.math.abs(startSecOf(records[it]) - sec) } ?: 0
        }
        if (index == playing) {
            // 落在当前片段的间隙（如两段之间），仍按流内 seek 处理并夹紧到段尾
            val current = records[index]
            val offset = (sec - startSecOf(current))
                .coerceIn(0, (current.durationMillis / 1000).toInt())
            seekCurrentRecord(offset)
            return
        }

        // 切片段：新片段需要重新建流，并从该时刻对应的偏移起播
        val target = records[index]
        val offset = (sec - startSecOf(target)).coerceIn(0, (target.durationMillis / 1000).toInt())
        playIndex(index, startOffsetSec = offset)
    }

    /**
     * 当前片段播放结束：自动播下一段。
     */
    fun onRecordCompleted() {
        val next = _state.value.playingIndex + 1
        if (next < _state.value.visibleRecords.size) {
            playIndex(next)
        }
    }

    /**
     * 播放进度回调，用于同步时间轴游标。
     *
     * seek 后播放器的实测 position 会滞后一段时间（仍报旧值或 0），
     * 若直接用它覆盖游标，就会表现为「拖完进度条后回弹」。
     * 因此在 seek 后的一小段时间内忽略实测值，改用 seek 锚点推算。
     */
    fun onPlaybackProgress(positionMs: Long, durationMs: Long) {
        val record = _state.value.currentRecord ?: return
        // 优先用服务端记录的真实时长，避免直播流对 duration 的误报
        val effectiveDuration = if (record.durationMillis > 0) record.durationMillis else durationMs
        if (effectiveDuration <= 0) return

        // 以播放器实测值为准。播放器内部已扣除暂停时长（见 SampleCoverVideo），
        // 因此暂停时 positionMs 会停住，游标也随之停住。
        val baseSec = startSecOf(record)
        val offsetSec = (positionMs / 1000).toInt()
        val cappedOffset = offsetSec.coerceIn(0, (effectiveDuration / 1000).toInt())
        val newSec = baseSec + cappedOffset

        // 注意：不得覆盖用户正在选择的位置。
        //
        // 用户在时间墙上拖动时会在 _userSeeking 标记内，此时 onPlaybackProgress
        // 拿到的仍是旧播放位置（seek 尚未生效），若直接写回 playheadSec，
        // 游标会被拉回旧位置，表现为「拖动后跳回好几秒甚至几分钟」。
        if (userSeeking || System.currentTimeMillis() < userSeekUntil) return

        _state.update { it.copy(playheadSec = newSec) }
    }

    // ---------------------------------------------------------------------
    // 收藏 / 筛选 / 批量删除
    // ---------------------------------------------------------------------

    /** 切换「只看收藏」筛选 */
    fun toggleOnlyCollected() {
        _state.update { current ->
            val next = !current.onlyCollected
            // 筛选切换后可见列表变化，正在播放的下标需要按新列表重新对齐
            val playingId = current.currentRecord?.id
            val visible = if (next) current.records.filter { it.collect } else current.records
            current.copy(
                onlyCollected = next,
                playingIndex = playingId?.let { id ->
                    visible.indexOfFirst { it.id == id }.coerceAtLeast(-1)
                } ?: -1
            )
        }
    }

    /** 进入批量选中模式，并选中长按的那一项 */
    fun enterSelectionMode(record: CloudRecordDto) {
        _state.update {
            it.copy(selectionMode = true, selectedIds = setOf(record.id))
        }
    }

    /** 退出批量选中模式，清空选中项 */
    fun exitSelectionMode() {
        _state.update { it.copy(selectionMode = false, selectedIds = emptySet()) }
    }

    /** 切换单项选中状态 */
    fun toggleSelected(record: CloudRecordDto) {
        _state.update { current ->
            val next = if (record.id in current.selectedIds) {
                current.selectedIds - record.id
            } else {
                current.selectedIds + record.id
            }
            // 全部取消选中时仍停留在选中模式，由用户手动退出
            current.copy(selectedIds = next)
        }
    }

    /** 全选 / 取消全选当前可见项 */
    fun toggleSelectAll() {
        _state.update { current ->
            val visibleIds = current.visibleRecords.map { it.id }.toSet()
            val next = if (visibleIds.isNotEmpty() && visibleIds.all { it in current.selectedIds }) {
                current.selectedIds - visibleIds
            } else {
                current.selectedIds + visibleIds
            }
            current.copy(selectedIds = next)
        }
    }

    fun toggleCollect(record: CloudRecordDto) {
        viewModelScope.launch {
            val target = !record.collect
            val result = withContext(Dispatchers.IO) {
                runCatching { ApiProvider.api().setRecordCollect(record.id, target) }
            }
            result.onSuccess {
                _state.update { current ->
                    val updated = current.records.map {
                        if (it.id == record.id) it.copy(collect = target) else it
                    }
                    val playingId = current.currentRecord?.id
                    val visible = if (current.onlyCollected) updated.filter { it.collect } else updated
                    current.copy(
                        records = updated,
                        // 在「只看收藏」下取消收藏后该项会从列表消失，播放下标需重新对齐
                        playingIndex = playingId?.let { id ->
                            visible.indexOfFirst { it.id == id }.coerceAtLeast(-1)
                        } ?: -1
                    )
                }
            }.onFailure { e ->
                _state.update { it.copy(error = resolveError(e)) }
            }
        }
    }

    /**
     * 批量删除选中的录像文件。
     *
     * 删除成功后重新拉取当天数据，保证日历打点、时间轴与列表一致。
     */
    fun deleteSelectedRecords() {
        val ids = _state.value.selectedIds.toList()
        if (ids.isEmpty() || _state.value.deleting) return

        viewModelScope.launch {
            val playingId = _state.value.currentRecord?.id
            _state.update { it.copy(deleting = true, error = null) }

            val result = withContext(Dispatchers.IO) {
                runCatching { ApiProvider.api().deleteRecords(ids) }
            }

            result.onSuccess {
                val playingDeleted = playingId != null && playingId in ids

                _state.update { current ->
                    val updatedRecords = current.records.filter { it.id !in ids.toSet() }
                    val visible = if (current.onlyCollected) {
                        updatedRecords.filter { it.collect }
                    } else {
                        updatedRecords
                    }
                    val newPlayingIndex = when {
                        playingDeleted -> -1
                        playingId == null -> -1
                        else -> visible.indexOfFirst { it.id == playingId }.coerceAtLeast(-1)
                    }
                    val dates = if (updatedRecords.isEmpty() && current.selectedDayStart > 0) {
                        val currentDayKey = FormatUtil.formatDate(
                            yearOf(current.selectedDayStart),
                            monthOf(current.selectedDayStart),
                            dayOf(current.selectedDayStart)
                        )
                        current.recordDates - currentDayKey
                    } else {
                        current.recordDates
                    }
                    current.copy(
                        records = updatedRecords,
                        playingIndex = newPlayingIndex,
                        recordDates = dates,
                        totalCount = updatedRecords.size,
                        totalSize = updatedRecords.sumOf { it.fileSize },
                        deleting = false,
                        selectionMode = false,
                        selectedIds = emptySet(),
                        message = "已删除 ${ids.size} 个录像文件"
                    )
                }

                // 正在播放的录像被删除，立即停止并释放播放器
                if (playingDeleted) {
                    currentStream = null
                    currentPlayUrl = null
                    _playCommand.tryEmit(
                        PlayCommand(url = "", index = -1, durationMs = 0L, startOffsetSec = 0)
                    )
                }
            }.onFailure { e ->
                _state.update { it.copy(deleting = false, error = resolveError(e)) }
            }
        }
    }

    fun consumeError() {
        _state.update { it.copy(error = null) }
    }

    fun consumeMessage() {
        _state.update { it.copy(message = null) }
    }

    // ---------------------------------------------------------------------
    // 工具
    // ---------------------------------------------------------------------

    /** 由播放协议名映射 ZLM 的 schema 参数 */
    private fun schemaOf(protocol: String): String = when {
        protocol.contains("FMP4", ignoreCase = true) -> "fmp4"
        protocol.contains("HLS", ignoreCase = true) -> "hls"
        else -> "ts"
    }

    private fun startSecOf(record: CloudRecordDto): Int {
        val dayStart = _state.value.selectedDayStart
        return ((record.startTime - dayStart) / 1000).toInt().coerceIn(0, CloudRecordPlayState.SECONDS_PER_DAY)
    }

    private fun endSecOf(record: CloudRecordDto): Int {
        val dayStart = _state.value.selectedDayStart
        return ((record.endTime - dayStart) / 1000).toInt().coerceIn(0, CloudRecordPlayState.SECONDS_PER_DAY)
    }

    private fun todayStart(): Long {
        val cal = Calendar.getInstance().apply {
            set(Calendar.HOUR_OF_DAY, 0)
            set(Calendar.MINUTE, 0)
            set(Calendar.SECOND, 0)
            set(Calendar.MILLISECOND, 0)
        }
        return cal.timeInMillis
    }

    private fun yearOf(ms: Long): Int = Calendar.getInstance().apply { timeInMillis = ms }.get(Calendar.YEAR)
    private fun monthOf(ms: Long): Int =
        Calendar.getInstance().apply { timeInMillis = ms }.get(Calendar.MONTH) + 1
    private fun dayOf(ms: Long): Int =
        Calendar.getInstance().apply { timeInMillis = ms }.get(Calendar.DAY_OF_MONTH)

    /** "yyyy-MM-dd" -> 当天 0 点毫秒 */
    private fun parseDateToDayStart(date: String): Long? = runCatching {
        val fmt = java.text.SimpleDateFormat("yyyy-MM-dd", java.util.Locale.getDefault())
        fmt.parse(date)?.time
    }.getOrNull()

    private fun resolveError(throwable: Throwable): String = when (throwable) {
        is WvpException -> when (throwable.kind) {
            WvpException.KIND_NO_NETWORK -> "无法连接服务器，请检查网络"
            WvpException.KIND_TIMEOUT -> "请求超时，请稍后重试"
            WvpException.KIND_UNAUTHORIZED -> "登录已失效，请重新登录"
            else -> throwable.message
        }
        else -> throwable.message ?: "加载失败"
    }

    /** 播放器指令：加载新地址（仅切换片段时使用） */
    data class PlayCommand(
        val url: String,
        val index: Int,
        /** 该段录像的真实时长（毫秒），来自服务端记录的 timeLen */
        val durationMs: Long,
        /** 从该段录像的第几秒开始播（切片段后定位时使用，0 表示从头） */
        val startOffsetSec: Int = 0
    )

    /** 播放器指令：在不重连的前提下把进度指针跳到指定位置 */
    data class SeekCommand(
        /** 目标位置（毫秒，相对本段开始） */
        val positionMs: Long,
        /** 本段真实时长（毫秒） */
        val durationMs: Long
    )

    companion object {
        /**
         * 建流后等播放器开始拉流的延迟（毫秒）。
         *
         * 太短会在 ZLM 转码任务就绪前就发 seek，导致跳转失效；
         * 太长则用户能明显看到从头播了一小段。
         */
        private const val PLAYER_READY_DELAY_MS = 800L

        /**
         * 松手后继续忽略播放回调的时长（毫秒）。
         *
         * ZLM 的 seekRecordStamp 生效 + 播放器上报新位置需要一点时间，
         * 这段窗口内旧位置会被丢弃，避免游标被拉回。
         */
        private const val SEEK_SETTLE_MS = 1500L


    }
}
