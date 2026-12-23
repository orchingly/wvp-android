package com.ly.wvp.device.channel

import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import androidx.core.os.bundleOf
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
import com.ly.wvp.MainActivity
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
 * 所有通道列表页（一级入口，全量监控通道）。
 *
 * 对应侧滑抽屉中的“通道列表”，无需从设备列表二次跳转即可直接点播。
 */
class AllChannelListFragment : Fragment() {

    private var _binding: FragmentChannelListBinding? = null
    private val binding get() = _binding!!

    private val viewModel: ChannelListViewModel by viewModels()
    private lateinit var adapter: ChannelAdapter
    private lateinit var refreshIndicator: RefreshIndicatorController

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

        viewModel.start("")
    }

    private fun setupToolbar() {
        binding.toolbar.title = getString(R.string.channel_title)
        binding.toolbar.setNavigationIcon(R.drawable.ic_menu)
        binding.toolbar.setNavigationOnClickListener {
            (requireActivity() as? MainActivity)?.openDrawer()
        }
    }

    private fun setupList() {
        adapter = ChannelAdapter(
            onClick = { channel -> openPlayer(channel) },
            onThumbnailNeeded = { channel, callback -> loadThumbnail(channel, callback) }
        )
        binding.recyclerChannels.layoutManager = LinearLayoutManager(requireContext())
        binding.recyclerChannels.adapter = adapter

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

    private fun loadThumbnail(channel: DeviceChannelDto, callback: (ByteArray?) -> Unit) {
        val parentDevice = channel.resolveParentDeviceId()
        val channelDeviceId = channel.deviceId
        viewLifecycleOwner.lifecycleScope.launch {
            val bytes = withContext(Dispatchers.IO) {
                runCatching { ApiProvider.api().channelSnap(parentDevice, channelDeviceId) }.getOrNull()
            }
            if (_binding == null) return@launch
            callback(bytes)
        }
    }

    private fun openPlayer(channel: DeviceChannelDto) {
        if (channel.isSubDirectory) {
            Snackbar.make(binding.root, "子目录暂未支持", Snackbar.LENGTH_SHORT).show()
            return
        }
        if (!channel.isOnline) {
            Snackbar.make(binding.root, "通道离线，无法预览", Snackbar.LENGTH_SHORT).show()
            return
        }

        val parentDevice = channel.resolveParentDeviceId().takeIf { it.isNotBlank() } ?: channel.deviceId
        findNavController().navigate(
            R.id.action_all_channels_to_player,
            bundleOf(
                ChannelListFragment.ARG_PLAY_DEVICE_ID to parentDevice,
                ChannelListFragment.ARG_PLAY_CHANNEL_ID to channel.deviceId,
                ChannelListFragment.ARG_PLAY_CHANNEL_NAME to channel.displayName,
                ChannelListFragment.ARG_PLAY_CHANNEL_KEY to channel.id
            )
        )
    }

    override fun onDestroyView() {
        binding.recyclerChannels.adapter = null
        super.onDestroyView()
        _binding = null
    }
}
