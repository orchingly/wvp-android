package com.ly.wvp.device.record

import android.view.LayoutInflater
import android.view.ViewGroup
import androidx.core.content.ContextCompat
import androidx.core.view.isVisible
import androidx.recyclerview.widget.DiffUtil
import androidx.recyclerview.widget.ListAdapter
import androidx.recyclerview.widget.RecyclerView
import com.ly.wvp.R
import com.ly.wvp.data.api.dto.CloudRecordDto
import com.ly.wvp.databinding.ItemRecordSegmentBinding
import com.ly.wvp.util.FormatUtil

/**
 * 云端录像片段列表。
 *
 * 展示时间段、时长、文件大小，并支持收藏切换。
 * 正在播放的片段卡片描边高亮（activated）。
 *
 * 交互：
 *  - 普通模式：点击播放、点收藏星标切换收藏
 *  - 长按任意一项进入批量选中模式，此时显示复选框，点击整项切换选中状态
 */
class RecordSegmentAdapter(
    private val onPlay: (index: Int, record: CloudRecordDto) -> Unit,
    private val onToggleCollect: (record: CloudRecordDto) -> Unit,
    private val onLongPress: (record: CloudRecordDto) -> Unit,
    private val onToggleSelect: (record: CloudRecordDto) -> Unit
) : ListAdapter<RecordSegmentAdapter.SegmentItem, RecordSegmentAdapter.Holder>(DIFF) {

    /**
     * 列表项：片段 + 是否正在播放 + 是否处于批量选中态。
     *
     * [selected] 只在 [selectionMode] 为 true 时有意义。
     */
    data class SegmentItem(
        val record: CloudRecordDto,
        val playing: Boolean,
        val selectionMode: Boolean = false,
        val selected: Boolean = false
    )

    init {
        // 用稳定的 id 让 RecyclerView 能正确复用 ViewHolder：
        // 否则 DiffUtil 一旦判定“不同项”就重建 view，造成滚动中可见的闪烁。
        setHasStableIds(true)
    }

    override fun getItemId(position: Int): Long {
        val record = getItem(position).record
        // 兜底：id 为 0 时退化为位置，避免所有项都是同一个稳定 id
        return if (record.id != 0) record.id.toLong() else RecyclerView.NO_ID
    }

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): Holder {
        val binding = ItemRecordSegmentBinding.inflate(
            LayoutInflater.from(parent.context), parent, false
        )
        return Holder(binding)
    }

    override fun onBindViewHolder(holder: Holder, position: Int) {
        holder.bind(getItem(position), position)
    }

    inner class Holder(
        private val binding: ItemRecordSegmentBinding
    ) : RecyclerView.ViewHolder(binding.root) {

        fun bind(item: SegmentItem, position: Int) {
            val record = item.record
            val ctx = binding.root.context

            binding.tvTimeRange.text = ctx.getString(
                R.string.record_time_range,
                FormatUtil.millisToTime(record.startTime),
                FormatUtil.millisToTime(record.endTime)
            )

            binding.tvMeta.text = ctx.getString(
                R.string.record_meta,
                FormatUtil.formatDuration(record.durationMillis),
                FormatUtil.formatFileSize(record.fileSize)
            )

            // 批量选中态：显示复选框，隐藏收藏星标（避免误触），整项点击用于切换选中
            binding.cbSelect.isVisible = item.selectionMode
            binding.cbSelect.isChecked = item.selected
            binding.btnCollect.isVisible = !item.selectionMode

            // 卡片高亮：批量选中态只以 checked 为准；非选中模式时用 activated 标识正在播放
            binding.cardRoot.isChecked = item.selectionMode && item.selected
            binding.cardRoot.isActivated = item.playing && !item.selectionMode

            binding.btnCollect.setImageResource(
                if (record.collect) R.drawable.ic_star_filled else R.drawable.ic_star_outline
            )
            binding.btnCollect.imageTintList = ContextCompat.getColorStateList(
                ctx, if (record.collect) R.color.colorPrimary else R.color.colorOnSurfaceVariant
            )
            binding.btnCollect.contentDescription = ctx.getString(
                if (record.collect) R.string.record_uncollect else R.string.record_collect
            )

            binding.root.setOnClickListener {
                if (item.selectionMode) onToggleSelect(record) else onPlay(position, record)
            }
            binding.root.setOnLongClickListener {
                if (!item.selectionMode) onLongPress(record)
                true
            }
            binding.btnCollect.setOnClickListener { onToggleCollect(record) }
        }
    }

    companion object {
        private val DIFF = object : DiffUtil.ItemCallback<SegmentItem>() {
            override fun areItemsTheSame(oldItem: SegmentItem, newItem: SegmentItem): Boolean =
                oldItem.record.id == newItem.record.id

            override fun areContentsTheSame(oldItem: SegmentItem, newItem: SegmentItem): Boolean =
                oldItem == newItem
        }
    }
}
