package com.ly.wvp.device.record

import android.content.pm.ActivityInfo
import android.os.Bundle
import android.util.DisplayMetrics
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.LinearLayout
import androidx.core.view.isVisible
import androidx.core.view.updateLayoutParams
import androidx.fragment.app.Fragment
import androidx.fragment.app.viewModels
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import androidx.navigation.fragment.findNavController
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import com.google.android.material.snackbar.Snackbar
import com.ly.wvp.R
import com.ly.wvp.calendar.Calendar
import com.ly.wvp.calendar.CalendarView
import com.ly.wvp.data.api.dto.AlarmDto
import com.ly.wvp.data.api.dto.CloudRecordDto
import com.ly.wvp.data.model.CloudRecordPlayState
import com.ly.wvp.databinding.FragmentCloudRecordBinding
import com.ly.wvp.util.FormatUtil
import com.ly.wvp.util.applyNavigationBarPadding
import com.ly.wvp.util.applyStatusBarPadding
import com.ly.wvp.widget.RecordTimeWallView
import com.ly.wvp.widget.RecordTimelineView
import com.shuyu.gsyvideoplayer.GSYVideoManager
import com.shuyu.gsyvideoplayer.builder.GSYVideoOptionBuilder
import com.shuyu.gsyvideoplayer.listener.GSYSampleCallBack
import kotlinx.coroutines.launch
import java.util.Calendar as JCalendar

/**
 * 云端录像播放页。
 *
 * 结构：播放器（16:9）+ 时间轴 + 日期栏（可展开日历）+ 片段列表。
 *
 * 交互约定：
 *  - 拖动时间轴只移动游标，松手才跳转播放（省流量）
 *  - 一段播完自动播下一段
 *  - 收藏按单个文件粒度操作
 */
class CloudRecordFragment : Fragment() {

    private var _binding: FragmentCloudRecordBinding? = null
    private val binding get() = _binding!!

    private val viewModel: CloudRecordViewModel by viewModels()

    private lateinit var adapter: RecordSegmentAdapter

    private var deviceId = ""
    private var channelId = ""
    private var channelName = ""

    /** 日历是否展开 */
    private var calendarExpanded = false

    /** 播放进度同步任务 */
    private var progressSyncJob: kotlinx.coroutines.Job? = null

    /** 是否已经开始过播放（用于避免未播放时调 resume/pause） */
    private var hasStartedPlayback = false

    /** 当前片段的真实时长（毫秒），来自服务端 timeLen */
    private var currentDurationMs = 0L

    /** 本段开始播放的墙钟时间，播放器未就绪时作为进度兜底 */
    private var playbackStartAt = 0L

    override fun onCreateView(
        inflater: LayoutInflater,
        container: ViewGroup?,
        savedInstanceState: Bundle?
    ): View {
        _binding = FragmentCloudRecordBinding.inflate(inflater, container, false)
        return binding.root
    }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)

        val args = requireArguments()
        deviceId = args.getString(ARG_DEVICE_ID).orEmpty()
        channelId = args.getString(ARG_CHANNEL_ID).orEmpty()
        channelName = args.getString(ARG_CHANNEL_NAME).orEmpty()

        binding.toolbar.applyStatusBarPadding()
        binding.root.applyNavigationBarPadding()

        setupToolbar()
        setupPlayer()
        setupTimeline()
        setupDateBar()
        setupCalendar()
        setupList()
        setupBackHandler()
        observeState()
        observePlayCommand()
        observeSeekCommand()

        viewModel.bind(
            channelName = channelName,
            streamId = "${deviceId}_${channelId}",
            channelId = channelId
        )
    }

    private fun setupToolbar() {
        binding.toolbar.title = channelName.ifBlank { getString(R.string.record_title) }
        binding.toolbar.setNavigationOnClickListener { findNavController().navigateUp() }
    }

    private fun setupPlayer() {
        // 关键：GSY 的播放器由全局单例管理，从直播页跳转过来时
        // 会残留上一路直播流的数据源，导致页面一创建就自动播放直播流。
        // 这里先彻底释放一次，保证本页从干净状态开始。
        GSYVideoManager.releaseAllVideos()

        val player = binding.player
        player.setIsTouchWiget(true)
        player.setShowFullAnimation(false)
        // 不参与状态保存，避免重建时自动恢复上一路的播放
        player.isSaveEnabled = false

        // 录制流不支持本地 seek，拖动进度条时改由服务端通知 ZLM 在流内跳转。
        // 注意：这里【不重连播放器】，ZLM 会在同一路连接上推送跳转后的帧。
        player.setSeekHandler { positionMs, _ ->
            android.util.Log.d(
                "CloudRecord",
                "seekHandler positionMs=$positionMs playingIndex=${viewModel.state.value.playingIndex}"
            )
            viewModel.seekCurrentRecord((positionMs / 1000).toInt())
            true
        }
    }

    // ---------------------------------------------------------------------
    // 时间轴
    // ---------------------------------------------------------------------

    private fun setupTimeline() {
        // 竖向时间墙：滑动时实时更新选中时刻（中轴线上的时间显示）。
        // 注意：不在这里提示「无录像」——滑动过程中会频繁经过段间隙，
        // 提示会刷屏；只在吸附结束时（onSeek）判断一次。
        binding.timeWall.onSelectionChanged = { sec, _ ->
            if (sec >= 0) viewModel.onSeekBarChanged(sec)
        }
        // 吸附完成后触发播放跳转
        binding.timeWall.onSeek = { sec ->
            viewModel.onSeekBarReleased(sec)
        }
    }


    /**
     * 把录像片段与报警点渲染到时间轴。
     *
     * 坐标单位：当天 0 点起的秒数。
     */
    private var lastWallAlarms: List<RecordTimeWallView.TimeWallAlarm>? = null

    private fun renderTimeline(state: CloudRecordPlayState) {
        val dayStart = state.selectedDayStart

        // 时间轴展示全天的录像分布，「只看收藏」筛选只作用于下方列表
        val segments = state.records.mapNotNull { record ->
            val start = ((record.startTime - dayStart) / 1000).toInt()
                .coerceIn(0, CloudRecordPlayState.SECONDS_PER_DAY)
            val end = ((record.endTime - dayStart) / 1000).toInt()
                .coerceIn(0, CloudRecordPlayState.SECONDS_PER_DAY)
            if (end > start) start to end else null
        }

        val alarms = state.alarms.mapNotNull { alarm ->
            val sec = ((alarm.alarmTime - dayStart) / 1000).toInt()
            if (sec in 0..CloudRecordPlayState.SECONDS_PER_DAY) {
                RecordTimeWallView.TimeWallAlarm(
                    sec = sec,
                    type = alarm.alarmType,
                    description = com.ly.wvp.data.api.dto.AlarmType.descriptionOf(alarm.alarmType)
                )
            } else null
        }

        if (segments != lastWallSegments || alarms != lastWallAlarms) {
            lastWallSegments = segments
            lastWallAlarms = alarms
            binding.timeWall.setSegmentsAndAlarms(segments, alarms)
        }
    }

    /** 上次交给时间墙的录像段，用于避免重复重建 */
    private var lastWallSegments: List<Pair<Int, Int>>? = null

    /** 上次提交给列表的数据，用于避免每 200ms 无意义地重跑 DiffUtil */
    private var lastListItems: List<RecordSegmentAdapter.SegmentItem>? = null

    // ---------------------------------------------------------------------
    // 日期栏与日历
    // ---------------------------------------------------------------------

    /** 批量选中模式下按返回键先退出选中模式，而不是直接离开页面 */
    private fun setupBackHandler() {
        requireActivity().onBackPressedDispatcher.addCallback(
            viewLifecycleOwner,
            object : androidx.activity.OnBackPressedCallback(true) {
                override fun handleOnBackPressed() {
                    if (viewModel.state.value.selectionMode) {
                        viewModel.exitSelectionMode()
                    } else {
                        isEnabled = false
                        requireActivity().onBackPressedDispatcher.onBackPressed()
                    }
                }
            }
        )
    }

    private fun setupDateBar() {
        binding.barDate.setOnClickListener { toggleCalendar() }
        // 复选框处手动消费点击，避免冒泡到日期栏触发日历展开
        binding.cbOnlyCollected.setOnCheckedChangeListener { _, isChecked ->
            if (isChecked != viewModel.state.value.onlyCollected) {
                viewModel.toggleOnlyCollected()
            }
        }
    }

    private fun setupCalendar() {
        binding.calendar.apply {
            setOnCalendarSelectListener(object : CalendarView.OnCalendarSelectListener {
                override fun onCalendarOutOfRange(calendar: Calendar?) = Unit

                override fun onCalendarSelect(calendar: Calendar?, isClick: Boolean) {
                    calendar ?: return
                    if (!isClick) return
                    val dayStart = dayStartOf(calendar.year, calendar.month, calendar.day)
                    viewModel.selectDay(dayStart)
                    collapseCalendar()
                }
            })
        }
        // 主题色跟随应用
        binding.calendar.setThemeColor(
            requireContext().getColor(R.color.colorPrimary),
            requireContext().getColor(R.color.colorOnline)
        )
        // 显式指定有标记日期的数字文字颜色为深色（colorOnSurface），避免默认白色导致日期数字不可见
        binding.calendar.setSchemeColor(
            requireContext().getColor(R.color.colorOnline),
            requireContext().getColor(R.color.colorOnSurface),
            requireContext().getColor(R.color.colorOnSurfaceVariant)
        )

        // 预热（Warm-up）：在页面初始化后利用空闲帧提前对 CalendarView 进行一次测量与布局构建，
        // 避免用户第一次点击展开时发生冷启动 Measure/Layout 导致卡顿。
        binding.calendar.post {
            _binding?.let { b ->
                b.calendar.visibility = View.INVISIBLE
                b.calendar.post {
                    b.calendar.visibility = View.GONE
                }
            }
        }
    }

    private fun toggleCalendar() {
        if (calendarExpanded) collapseCalendar() else expandCalendar()
    }

    private fun expandCalendar() {
        calendarExpanded = true
        binding.ivArrow.animate().rotation(90f).setDuration(200).start()

        val calendarView = binding.calendar
        calendarView.visibility = View.VISIBLE
        
        // 动态测量高度以便做从上往下的滑入展开动画
        if (calendarView.height == 0) {
            calendarView.measure(
                View.MeasureSpec.makeMeasureSpec(binding.root.width, View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED)
            )
        }
        val targetHeight = if (calendarView.measuredHeight > 0) calendarView.measuredHeight else dpToPx(CALENDAR_FALLBACK_HEIGHT_DP).toInt()
        calendarView.translationY = -targetHeight.toFloat()
        calendarView.animate()
            .translationY(0f)
            .setDuration(250)
            .setInterpolator(android.view.animation.DecelerateInterpolator())
            .start()

        val state = viewModel.state.value
        if (state.selectedDayStart > 0) {
            val cal = JCalendar.getInstance().apply { timeInMillis = state.selectedDayStart }
            calendarView.post {
                calendarView.scrollToCalendar(
                    cal.get(JCalendar.YEAR),
                    cal.get(JCalendar.MONTH) + 1,
                    cal.get(JCalendar.DAY_OF_MONTH)
                )
            }
        }
    }

    private fun collapseCalendar() {
        calendarExpanded = false
        binding.ivArrow.animate().rotation(0f).setDuration(200).start()

        val calendarView = binding.calendar
        val heightToHide = if (calendarView.height > 0) calendarView.height.toFloat() else dpToPx(CALENDAR_FALLBACK_HEIGHT_DP)
        calendarView.animate()
            .translationY(-heightToHide)
            .setDuration(200)
            .setInterpolator(android.view.animation.AccelerateInterpolator())
            .withEndAction {
                calendarView.visibility = View.GONE
                calendarView.translationY = 0f
            }
            .start()
    }

    private fun dpToPx(dp: Float): Float = dp * resources.displayMetrics.density

    // ---------------------------------------------------------------------
    // 列表
    // ---------------------------------------------------------------------

    private fun setupList() {
        adapter = RecordSegmentAdapter(
            onPlay = { index, _ -> viewModel.playIndex(index) },
            onToggleCollect = { record -> viewModel.toggleCollect(record) },
            onLongPress = { record -> viewModel.enterSelectionMode(record) },
            onToggleSelect = { record -> viewModel.toggleSelected(record) }
        )
        binding.recyclerSegments.layoutManager = LinearLayoutManager(requireContext())
        binding.recyclerSegments.adapter = adapter

        // 批量选中操作栏
        binding.btnSelectAll.setOnClickListener { viewModel.toggleSelectAll() }
        binding.btnDeleteSelected.setOnClickListener { showBatchDeleteConfirmDialog() }
        binding.btnCancelSelection.setOnClickListener { viewModel.exitSelectionMode() }
    }

    /** 批量删除前二次确认 */
    private fun showBatchDeleteConfirmDialog() {
        val count = viewModel.state.value.selectedIds.size
        if (count <= 0) return
        com.google.android.material.dialog.MaterialAlertDialogBuilder(requireContext())
            .setTitle(R.string.record_delete_confirm_title)
            .setMessage(getString(R.string.record_delete_confirm_msg, count))
            .setPositiveButton(R.string.record_delete) { dialog, _ ->
                viewModel.deleteSelectedRecords()
                dialog.dismiss()
            }
            .setNegativeButton(android.R.string.cancel, null)
            .show()
    }

    // ---------------------------------------------------------------------
    // 状态
    // ---------------------------------------------------------------------

    private fun observeState() {
        viewLifecycleOwner.lifecycleScope.launch {
            viewLifecycleOwner.repeatOnLifecycle(Lifecycle.State.STARTED) {
                viewModel.state.collect { state ->
                    renderDateBar(state)
                    renderTimeline(state)
                    renderList(state)
                    renderSelectionBar(state)
                    renderPlayerOverlay(state)
                    renderCalendarSchemes(state.recordDates)

                    if (binding.cbOnlyCollected.isChecked != state.onlyCollected) {
                        binding.cbOnlyCollected.isChecked = state.onlyCollected
                    }

                    state.error?.let {
                        Snackbar.make(binding.root, it, Snackbar.LENGTH_LONG).show()
                        viewModel.consumeError()
                    }
                    state.message?.let {
                        Snackbar.make(binding.root, it, Snackbar.LENGTH_SHORT).show()
                        viewModel.consumeMessage()
                    }
                }
            }
        }
    }

    private var lastRecordDates: Set<String>? = null

    private fun renderCalendarSchemes(recordDates: Set<String>) {
        if (recordDates == lastRecordDates) return
        lastRecordDates = recordDates

        val map = HashMap<String, Calendar>()
        val schemeColor = requireContext().getColor(R.color.colorOnline)
        for (dateStr in recordDates) {
            val parts = dateStr.split("-")
            if (parts.size == 3) {
                val year = parts[0].toIntOrNull() ?: continue
                val month = parts[1].toIntOrNull() ?: continue
                val day = parts[2].toIntOrNull() ?: continue

                val calendar = Calendar()
                calendar.year = year
                calendar.month = month
                calendar.day = day
                calendar.scheme = "云"
                calendar.schemeColor = schemeColor
                map[calendar.toString()] = calendar
            }
        }
        binding.calendar.setSchemeDate(map)
    }

    private fun renderDateBar(state: CloudRecordPlayState) {
        if (state.selectedDayStart > 0) {
            val cal = JCalendar.getInstance().apply { timeInMillis = state.selectedDayStart }
            binding.tvDate.text = getString(
                R.string.record_date_format,
                cal.get(JCalendar.YEAR),
                cal.get(JCalendar.MONTH) + 1,
                cal.get(JCalendar.DAY_OF_MONTH)
            )
        }
        binding.tvSummary.text = getString(
            R.string.record_summary,
            state.totalCount,
            FormatUtil.formatFileSize(state.totalSize)
        )
    }

    private fun renderList(state: CloudRecordPlayState) {
        val visible = state.visibleRecords
        when {
            state.loading -> binding.stateLayout.showLoading()
            visible.isEmpty() -> binding.stateLayout.showEmpty(
                getString(
                    if (state.onlyCollected) R.string.record_empty_collected
                    else R.string.record_empty_day
                )
            )
            else -> binding.stateLayout.showContent()
        }

        // 仅在列表内容真正变化时才 submitList。
        //
        // state 每 200ms 因播放进度而更新一次，若每次都无条件 submitList，
        // DiffUtil 会反复跑全量比对，造成掉帧与布局重算。
        val items = visible.mapIndexed { index, record ->
            RecordSegmentAdapter.SegmentItem(
                record = record,
                playing = index == state.playingIndex,
                selectionMode = state.selectionMode,
                selected = record.id in state.selectedIds
            )
        }
        if (items != lastListItems) {
            lastListItems = items
            adapter.submitList(items)
        }
    }

    /** 批量选中操作栏的显隐与文案 */
    private fun renderSelectionBar(state: CloudRecordPlayState) {
        val show = state.selectionMode && state.visibleRecords.isNotEmpty()
        binding.barSelection.isVisible = show
        binding.dividerSelection.isVisible = show
        if (!show) return

        binding.tvSelectedCount.text = getString(R.string.record_selected_count, state.selectedIds.size)
        binding.btnSelectAll.text = getString(
            if (state.allSelected) R.string.record_cancel_selection else R.string.record_select_all
        )
        binding.btnDeleteSelected.isEnabled = state.canDeleteSelected
    }

    private fun renderPlayerOverlay(state: CloudRecordPlayState) {
        binding.overlayLoading.isVisible = state.loadingRecord
        binding.tvPlayerEmpty.isVisible =
            !state.loading && !state.loadingRecord && state.visibleRecords.isEmpty()
    }

    // ---------------------------------------------------------------------
    // 播放
    // ---------------------------------------------------------------------

    private fun observePlayCommand() {
        viewLifecycleOwner.lifecycleScope.launch {
            viewLifecycleOwner.repeatOnLifecycle(Lifecycle.State.STARTED) {
                viewModel.playCommand.collect { command ->
                    startPlayback(command.url, command.durationMs, command.startOffsetSec)
                }
            }
        }
    }

    /**
     * 接收「流内跳转」指令。
     *
     * 与 [observePlayCommand] 的区别：这里只把播放器的进度基准位点移到目标位置，
     * 播放器实例与网络连接保持不变，由 ZLM 在同一路流里推送跳转后的帧。
     */
    private fun observeSeekCommand() {
        viewLifecycleOwner.lifecycleScope.launch {
            viewLifecycleOwner.repeatOnLifecycle(Lifecycle.State.STARTED) {
                viewModel.seekCommand.collect { command ->
                    android.util.Log.d(
                        "CloudRecord",
                        "applySeek position=${command.positionMs} duration=${command.durationMs}"
                    )
                    if (!hasStartedPlayback) return@collect
                    currentDurationMs = command.durationMs
                    // 把进度基准移到目标位置，播放器自身的 position 会一直停在 0，
                    // 由 SampleCoverVideo 用「基准 + 墙钟」推算真实进度。
                    binding.player.applyVirtualPosition(command.positionMs)
                }
            }
        }
    }

    private fun startPlayback(url: String, durationMs: Long, startOffsetSec: Int = 0) {
        if (url.isBlank()) {
            releasePlayer()
            return
        }
        android.util.Log.d(
            "CloudRecord",
            "startPlayback url=$url duration=$durationMs startOffset=$startOffsetSec"
        )
        val player = binding.player
        hasStartedPlayback = true
        currentDurationMs = durationMs
        playbackStartAt = System.currentTimeMillis()
        // 告诉播放器本段的真实时长（服务端 timeLen），
        // 否则实时 mp4 流会被当成直播，总时长只有缓冲区那一小段。
        player.setOverrideDuration(durationMs)
        // 从指定偏移起播（切片段后定位）：新建流总是从第 0 帧开始推，
        // 这里先把进度基准放到目标位置，建流成功后 VM 还会再发一次服务端 seek。
        if (startOffsetSec > 0) {
            player.applyVirtualPosition(startOffsetSec * 1000L)
        } else {
            player.clearVirtualPosition()
        }
        // 先释放上一路（可能是直播页遗留的会话或上一段录像），
        // 否则 GSY 全局单例会沿用旧数据源，出现播错流、IOError 等问题。
        runCatching { GSYVideoManager.releaseAllVideos() }

        GSYVideoOptionBuilder()
            .setUrl(url)
            .setCacheWithPlay(false)
            .setIsTouchWiget(true)
            .setRotateWithSystem(false)
            .setVideoTitle(channelName)
            .setVideoAllCallBack(object : GSYSampleCallBack() {
                override fun onPlayError(url: String?, vararg objects: Any?) {
                    super.onPlayError(url, *objects)
                    android.util.Log.e("CloudRecord", "onPlayError url=$url args=${objects.joinToString()}")
                    if (_binding == null) return
                    Snackbar.make(binding.root, R.string.play_failed, Snackbar.LENGTH_SHORT).show()
                }
            })
            .build(player)
        player.startPlayLogic()
        startProgressSync()
    }

    /**
     * 定期同步播放进度。
     *
     * 时长与进度基准都已交给播放器（overrideDuration / applyVirtualPosition），
     * 播放器的 currentPositionWhenPlaying 已经是可用的真实进度，
     * 这里只负责同步时间轴游标与判断本段是否播完。
     */
    private fun startProgressSync() {
        progressSyncJob?.cancel()
        progressSyncJob = viewLifecycleOwner.lifecycleScope.launch {
            while (true) {
                // 200ms 一次：时间尺每秒仅移动 0.13dp，需要高频刷新才能看到连续滑动
                kotlinx.coroutines.delay(200)
                val b = _binding ?: break
                if (!hasStartedPlayback) continue
                // 展开日历时暂停进度同步定时器，彻底释放主线程资源，保证日历操作零卡顿
                if (calendarExpanded) continue

                val position = b.player.currentPositionWhenPlaying

                viewModel.onPlaybackProgress(position, currentDurationMs)

                // 到达本段末端，主动切下一段
                if (currentDurationMs > 0 && position >= currentDurationMs - 300) {
                    android.util.Log.d("CloudRecord", "segment finished, play next")
                    hasStartedPlayback = false
                    viewModel.onRecordCompleted()
                    break
                }
            }
        }
    }

    // ---------------------------------------------------------------------
    // 生命周期
    // ---------------------------------------------------------------------

    override fun onResume() {
        super.onResume()
        // 仅当已开始播放时才 resme，避免页面刚创建时误启动
        if (hasStartedPlayback) binding.player.onVideoResume()
    }

    override fun onPause() {
        super.onPause()
        if (hasStartedPlayback) binding.player.onVideoPause()
    }

    /**
     * 页面不可见时立即停掉播放器。
     *
     * 云端录像通过 loadRecord 让 ZLM 把 mp4 当作实时流推送，
     * 若不及时释放，返回上一页后该流仍在拉取，占用带宽与 ZLM 资源，
     * 导致紧接着的直播点播排队甚至失败。
     */
    override fun onStop() {
        super.onStop()
        progressSyncJob?.cancel()
        releasePlayer()
    }

    override fun onDestroyView() {
        progressSyncJob?.cancel()
        releasePlayer()
        requireActivity().requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED
        super.onDestroyView()
        _binding = null
    }

    /** 释放播放器资源（幂等） */
    private fun releasePlayer() {
        if (!hasStartedPlayback) return
        hasStartedPlayback = false
        runCatching {
            _binding?.player?.let {
                it.onVideoPause()
                it.release()
            }
        }
        runCatching { GSYVideoManager.releaseAllVideos() }
    }

    // ---------------------------------------------------------------------
    // 工具
    // ---------------------------------------------------------------------

    private fun dayStartOf(year: Int, month: Int, day: Int): Long {
        return JCalendar.getInstance().apply {
            set(JCalendar.YEAR, year)
            set(JCalendar.MONTH, month - 1)
            set(JCalendar.DAY_OF_MONTH, day)
            set(JCalendar.HOUR_OF_DAY, 0)
            set(JCalendar.MINUTE, 0)
            set(JCalendar.SECOND, 0)
            set(JCalendar.MILLISECOND, 0)
        }.timeInMillis
    }

    companion object {
        const val ARG_DEVICE_ID = "record_device_id"
        const val ARG_CHANNEL_ID = "record_channel_id"
        const val ARG_CHANNEL_NAME = "record_channel_name"

        /** 日历未完成测量时的回退高度（dp），用于展开/收起动画的位移量 */
        private const val CALENDAR_FALLBACK_HEIGHT_DP = 300f

    }
}
