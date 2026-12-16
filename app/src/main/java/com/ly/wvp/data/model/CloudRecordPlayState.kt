package com.ly.wvp.data.model

import com.ly.wvp.data.api.dto.AlarmDto
import com.ly.wvp.data.api.dto.CloudRecordDto

/**
 * 云端录像播放页的完整 UI 状态。
 *
 * 时间轴以「当天 0 点起的秒数」为坐标，方便与 SubsectionSeekBar 的 progress 直接对应。
 */
data class CloudRecordPlayState(
    /** 当前通道名称，用于标题 */
    val channelName: String = "",

    /** 当前选中的日期（当天 0 点的毫秒时间戳） */
    val selectedDayStart: Long = 0L,

    /** 当月存在录像的日期（"yyyy-MM-dd"），用于日历打点 */
    val recordDates: Set<String> = emptySet(),

    /** 当天的录像片段（全量），按 startTime 升序 */
    val records: List<CloudRecordDto> = emptyList(),

    /** 当天的报警（已按当前通道过滤），单点时间戳 */
    val alarms: List<AlarmDto> = emptyList(),

    /** 正在播放的片段下标（相对 [visibleRecords]），-1 表示未播放 */
    val playingIndex: Int = -1,

    /** 当前播放位置（当天 0 点起的秒数），用于时间轴游标 */
    val playheadSec: Int = 0,

    /** 正在加载某一段的播放地址 */
    val loadingRecord: Boolean = false,

    /** 正在加载整天的数据（日历 / 列表 / 报警） */
    val loading: Boolean = false,

    /** 是否只显示收藏的录像 */
    val onlyCollected: Boolean = false,

    /** 是否处于批量选中模式 */
    val selectionMode: Boolean = false,

    /** 批量模式下选中的录像 ID 集合 */
    val selectedIds: Set<Int> = emptySet(),

    /** 正在执行批量删除 */
    val deleting: Boolean = false,

    /** 错误提示，展示后置空 */
    val error: String? = null,

    /** 一次性提示文案（如删除成功），展示后置空 */
    val message: String? = null,

    /** 当日录像总数与总大小，用于日历折叠行的概要 */
    val totalCount: Int = 0,
    val totalSize: Long = 0L
) {
    companion object {
        const val SECONDS_PER_DAY = 24 * 3600
    }

    /** 时间轴最大值固定为一天的秒数 */
    val seekBarMax: Int get() = SECONDS_PER_DAY

    /** 应用「只看收藏」筛选后的列表，UI 与播放下标都基于它 */
    val visibleRecords: List<CloudRecordDto>
        get() = if (onlyCollected) records.filter { it.collect } else records

    val currentRecord: CloudRecordDto?
        get() = visibleRecords.getOrNull(playingIndex)

    val hasRecords: Boolean get() = visibleRecords.isNotEmpty()

    /** 全部可见项是否都已选中 */
    val allSelected: Boolean
        get() = visibleRecords.isNotEmpty() && visibleRecords.all { it.id in selectedIds }

    /** 批量删除按钮是否可用 */
    val canDeleteSelected: Boolean
        get() = !deleting && selectedIds.isNotEmpty()
}
