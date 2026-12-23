package com.ly.wvp.device.channel

import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import androidx.core.widget.doAfterTextChanged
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
import com.ly.wvp.data.api.ApiProvider
import com.ly.wvp.data.api.dto.DeviceChannelDto
import com.ly.wvp.databinding.FragmentChannelListBinding
import com.ly.wvp.device.list.OnlineFilter
import com.ly.wvp.util.applyNavigationBarPadding
import com.ly.wvp.util.applyStatusBarPadding
import com.ly.wvp.util.hideKeyboard
import com.ly.wvp.widget.PullToRefreshHelper
import com.ly.wvp.widget.RefreshIndicatorController
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * 通道列表页。
 *
 * 参数：deviceId（设备国标编号）、deviceName（用于标题展示）
 */
class ChannelListFragment : Fragment() {

    private var _binding: FragmentChannelListBinding? = null
    private val binding get() = _binding!!

    private val viewModel: ChannelListViewModel by viewModels()
    private lateinit var adapter: ChannelAdapter
    private lateinit var refreshIndicator: RefreshIndicatorController

    private var deviceId: String = ""
    private var deviceName: String = ""

    override fun onCreateView(
        inflater: LayoutInflater,
        container: ViewGroup?,
        savedInstanceState: Bundle?
    ): View {
        _binding = FragmentChannelListBinding.inflate(inflater, container, false)
        return binding.root
    }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)

        deviceId = requireArguments().getString(ARG_DEVICE_ID).orEmpty()
        deviceName = requireArguments().getString(ARG_DEVICE_NAME).orEmpty()

        binding.appBar.applyStatusBarPadding()
        binding.stateLayout.applyNavigationBarPadding()

        setupToolbar()
        setupList()
        setupSearch()
        setupFilters()

        refreshIndicator = RefreshIndicatorController(
            viewLifecycleOwner, binding.loadingIndicator
        )

        observeState()

        viewModel.start(deviceId)
    }

    private fun setupToolbar() {
        binding.toolbar.title = deviceName.ifBlank { getString(R.string.channel_title) }
        binding.toolbar.setNavigationOnClickListener { findNavController().navigateUp() }
    }

    private fun setupList() {
        adapter = ChannelAdapter(
            onClick = { channel -> openPlayer(channel) },
            onThumbnailNeeded = { channel, callback -> loadThumbnail(channel, callback) }
        )
        binding.recyclerChannels.layoutManager = LinearLayoutManager(requireContext())
        binding.recyclerChannels.adapter = adapter

        // 下拉刷新：使用轻量手势检测，不引入 SwipeRefreshLayout 的指示器；
        // 视觉反馈统一由 Toolbar 的 DotsLoadingView 承担。
        PullToRefreshHelper.attach(binding.recyclerChannels) {
            viewModel.refresh()
        }

        binding.recyclerChannels.addOnScrollListener(object : RecyclerView.OnScrollListener() {
            override fun onScrolled(rv: RecyclerView, dx: Int, dy: Int) {
                if (dy <= 0) return
                val lm = rv.layoutManager as? LinearLayoutManager ?: return
                val lastVisible = lm.findLastVisibleItemPosition()
                val total = lm.itemCount
                if (total > 0 && lastVisible >= total - 3) viewModel.loadMore()
            }
        })
    }

    private fun setupSearch() {
        binding.etSearch.doAfterTextChanged { text ->
            viewModel.onSearchChanged(text?.toString().orEmpty())
        }
        binding.etSearch.setOnEditorActionListener { _, _, _ ->
            binding.root.hideKeyboard()
            true
        }
    }

    private fun setupFilters() {
        binding.chipGroupFilter.setOnCheckedStateChangeListener { _, checkedIds ->
            val filter = when (checkedIds.firstOrNull()) {
                R.id.chip_online -> OnlineFilter.ONLINE
                R.id.chip_offline -> OnlineFilter.OFFLINE
                else -> OnlineFilter.ALL
            }
            viewModel.onFilterChanged(filter)
        }
    }

    private fun observeState() {
        viewLifecycleOwner.lifecycleScope.launch {
            viewLifecycleOwner.repeatOnLifecycle(Lifecycle.State.STARTED) {
                viewModel.uiState.collect { state ->
                    // 视觉反馈统一由 Toolbar 的 DotsLoadingView 承担
                    refreshIndicator.update(state.refreshing || state.loading)

                    if (!state.refreshing) {
                        when {
                            state.loading && !state.loadedOnce ->
                                binding.stateLayout.showLoading()

                            state.error != null && state.channels.isEmpty() ->
                                binding.stateLayout.showError(state.error) { viewModel.refresh() }

                            state.loadedOnce && state.channels.isEmpty() ->
                                binding.stateLayout.showEmpty(
                                    when (state.filter) {
                                        OnlineFilter.ONLINE -> "暂无在线通道"
                                        OnlineFilter.OFFLINE -> "暂无离线通道"
                                        else -> getString(R.string.channel_empty)
                                    }
                                )

                            else -> binding.stateLayout.showContent()
                        }
                    } else {
                        binding.stateLayout.showContent()
                    }

                    adapter.submitList(state.channels)

                    if (state.error != null && state.channels.isNotEmpty()) {
                        Snackbar.make(binding.root, state.error, Snackbar.LENGTH_LONG).show()
                        viewModel.consumeError()
                    }
                }
            }
        }
    }

    /**
     * 缩略图加载。
     *
     * 服务端该接口只返回 snap 目录中已存在的文件，无文件时 204（返回 null），
     * 此时保持占位图。
     */
    private fun loadThumbnail(channel: DeviceChannelDto, callback: (ByteArray?) -> Unit) {
        val channelDeviceId = channel.deviceId
        viewLifecycleOwner.lifecycleScope.launch {
            val bytes = withContext(Dispatchers.IO) {
                runCatching { ApiProvider.api().channelSnap(deviceId, channelDeviceId) }.getOrNull()
            }
            if (_binding == null) return@launch
            callback(bytes)
        }
    }

    /**
     * 进入播放页。
     *
     * 关键：通道列表里 parentDeviceId 才是设备号，deviceId 是通道号，
     * 二者传给点播接口的顺序不可颠倒。
     */
    private fun openPlayer(channel: DeviceChannelDto) {
        if (channel.isSubDirectory) {
            Snackbar.make(binding.root, "子目录暂未支持", Snackbar.LENGTH_SHORT).show()
            return
        }
        if (!channel.isOnline) {
            Snackbar.make(binding.root, "通道离线，无法预览", Snackbar.LENGTH_SHORT).show()
            return
        }

        // 优先 parentDeviceId；若缺失则从 streamId 解析，避免点播串号
        val parentDevice = channel.resolveParentDeviceId()
        findNavController().navigate(
            R.id.action_channels_to_player,
            bundleOf(
                ARG_PLAY_DEVICE_ID to parentDevice,
                ARG_PLAY_CHANNEL_ID to channel.deviceId,
                ARG_PLAY_CHANNEL_NAME to channel.displayName,
                ARG_PLAY_CHANNEL_KEY to channel.id
            )
        )
    }

    override fun onDestroyView() {
        binding.recyclerChannels.adapter = null
        super.onDestroyView()
        _binding = null
    }

    private fun bundleOf(vararg pairs: Pair<String, Any?>): Bundle =
        Bundle().apply {
            pairs.forEach { (key, value) ->
                when (value) {
                    null -> putString(key, null)
                    is String -> putString(key, value)
                    is Boolean -> putBoolean(key, value)
                    is Int -> putInt(key, value)
                }
            }
        }

    companion object {
        const val ARG_DEVICE_ID = "device_id"
        const val ARG_DEVICE_NAME = "device_name"

        const val ARG_PLAY_DEVICE_ID = "play_device_id"
        const val ARG_PLAY_CHANNEL_ID = "play_channel_id"
        const val ARG_PLAY_CHANNEL_NAME = "play_channel_name"

        /** 通道主键（CommonGBChannel.id），云台控制接口需要 */
        const val ARG_PLAY_CHANNEL_KEY = "play_channel_key"
    }
}
