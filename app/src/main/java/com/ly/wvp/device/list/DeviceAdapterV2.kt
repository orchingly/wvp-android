package com.ly.wvp.device.list

import android.view.LayoutInflater
import android.view.ViewGroup
import androidx.recyclerview.widget.DiffUtil
import androidx.recyclerview.widget.ListAdapter
import androidx.recyclerview.widget.RecyclerView
import com.ly.wvp.R
import com.ly.wvp.data.api.dto.DeviceDto
import com.ly.wvp.databinding.ItemDeviceV2Binding

/**
 * 设备列表适配器。
 */
class DeviceAdapterV2(
    private val onClick: (DeviceDto) -> Unit
) : ListAdapter<DeviceDto, DeviceAdapterV2.DeviceHolder>(DIFF) {

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): DeviceHolder {
        val binding = ItemDeviceV2Binding.inflate(
            LayoutInflater.from(parent.context), parent, false
        )
        return DeviceHolder(binding)
    }

    override fun onBindViewHolder(holder: DeviceHolder, position: Int) {
        holder.bind(getItem(position))
    }

    inner class DeviceHolder(
        private val binding: ItemDeviceV2Binding
    ) : RecyclerView.ViewHolder(binding.root) {

        fun bind(item: DeviceDto) {
            val context = binding.root.context

            binding.tvDeviceName.text = item.displayName
            binding.tvDeviceId.text = item.deviceId
            binding.tvChannelCount.text =
                context.getString(R.string.device_channel_count, item.channelCount)

            binding.tvDeviceMeta.text = buildList {
                item.manufacturer?.takeIf { it.isNotBlank() }?.let { add(it) }
                item.model?.takeIf { it.isNotBlank() }?.let { add(it) }
                item.streamMode?.takeIf { it.isNotBlank() }?.let { add(it) }
            }.joinToString(" · ").ifBlank { "—" }

            // 在线状态：圆点颜色 + 无障碍描述
            val onlineColor = context.getColor(
                if (item.onLine) R.color.colorOnline else R.color.colorOffline
            )
            binding.dotOnline.background.mutate().setTint(onlineColor)
            binding.dotOnline.contentDescription = context.getString(
                if (item.onLine) R.string.device_status_online else R.string.device_status_offline
            )

            binding.root.setOnClickListener { onClick(item) }
        }
    }

    companion object {
        private val DIFF = object : DiffUtil.ItemCallback<DeviceDto>() {
            override fun areItemsTheSame(oldItem: DeviceDto, newItem: DeviceDto): Boolean =
                oldItem.deviceId == newItem.deviceId

            override fun areContentsTheSame(oldItem: DeviceDto, newItem: DeviceDto): Boolean =
                oldItem == newItem
        }
    }
}
