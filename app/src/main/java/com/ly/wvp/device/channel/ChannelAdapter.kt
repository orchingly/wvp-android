package com.ly.wvp.device.channel

import android.view.LayoutInflater
import android.view.ViewGroup
import androidx.core.view.isVisible
import androidx.recyclerview.widget.DiffUtil
import androidx.recyclerview.widget.ListAdapter
import androidx.recyclerview.widget.RecyclerView
import com.ly.wvp.R
import com.ly.wvp.data.api.dto.DeviceChannelDto
import com.ly.wvp.databinding.ItemChannelBinding

/**
 * 通道列表适配器。
 *
 * 缩略图通过 [onThumbnailNeeded] 回调按需请求，避免在滑动时发起请求。
 */
class ChannelAdapter(
    private val onClick: (DeviceChannelDto) -> Unit,
    private val onThumbnailNeeded: (DeviceChannelDto, (ByteArray?) -> Unit) -> Unit
) : ListAdapter<DeviceChannelDto, ChannelAdapter.ChannelHolder>(DIFF) {

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): ChannelHolder {
        val binding = ItemChannelBinding.inflate(
            LayoutInflater.from(parent.context), parent, false
        )
        return ChannelHolder(binding)
    }

    override fun onBindViewHolder(holder: ChannelHolder, position: Int) {
        holder.bind(getItem(position))
    }

    inner class ChannelHolder(
        private val binding: ItemChannelBinding
    ) : RecyclerView.ViewHolder(binding.root) {

        /** 当前已绑定的通道国标号，用于丢弃过期的缩略图回调 */
        private var currentChannelId: String = ""

        fun bind(item: DeviceChannelDto) {
            val context = binding.root.context
            currentChannelId = item.deviceId

            binding.tvChannelName.text = item.displayName
            binding.tvChannelId.text = item.deviceId

            // 在线状态点
            val dotColor = context.getColor(
                if (item.isOnline) R.color.colorOnline else R.color.colorOffline
            )
            binding.dotOnline.background.mutate().setTint(dotColor)

            // 云台类型徽标：仅作信息展示，不限制云台功能（所有通道均可尝试云台控制）
            val ptzLabelRes = when (item.ptzType) {
                1, 2, 5 -> R.string.channel_ptz_ball
                3 -> R.string.channel_ptz_fixed
                else -> 0
            }
            binding.tvBadgePtz.isVisible = ptzLabelRes != 0
            if (ptzLabelRes != 0) binding.tvBadgePtz.setText(ptzLabelRes)

            binding.tvBadgeAudio.isVisible = item.hasAudio
            binding.tvBadgeSub.isVisible = item.isSubDirectory

            // 缩略图：先显示占位，成功后再切换
            binding.ivThumbnail.isVisible = false
            binding.ivThumbnailPlaceholder.isVisible = true
            val boundChannelId = item.deviceId
            onThumbnailNeeded(item) { bytes ->
                // 防止 ViewHolder 复用时把图片错配给其他通道：
                // 回调回来时重新绑定可能已换成别的通道，以当前绑定的通道号为准
                if (currentChannelId != boundChannelId) return@onThumbnailNeeded
                if (bytes == null || bytes.isEmpty()) return@onThumbnailNeeded
                val bitmap = android.graphics.BitmapFactory.decodeByteArray(bytes, 0, bytes.size)
                if (bitmap != null) {
                    binding.ivThumbnail.setImageBitmap(bitmap)
                    binding.ivThumbnail.isVisible = true
                    binding.ivThumbnailPlaceholder.isVisible = false
                }
            }

            binding.root.setOnClickListener { onClick(item) }
        }
    }

    companion object {
        private val DIFF = object : DiffUtil.ItemCallback<DeviceChannelDto>() {
            override fun areItemsTheSame(oldItem: DeviceChannelDto, newItem: DeviceChannelDto): Boolean =
                oldItem.deviceId == newItem.deviceId

            override fun areContentsTheSame(oldItem: DeviceChannelDto, newItem: DeviceChannelDto): Boolean =
                oldItem == newItem
        }
    }
}
