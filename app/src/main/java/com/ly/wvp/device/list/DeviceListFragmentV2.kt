package com.ly.wvp.device.list

import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import androidx.core.view.isVisible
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
import com.ly.wvp.data.api.dto.DeviceDto
import com.ly.wvp.databinding.FragmentDeviceListV2Binding
import com.ly.wvp.device.channel.ChannelListFragment
import com.ly.wvp.util.applyNavigationBarPadding
import com.ly.wvp.util.applyStatusBarPadding
import com.ly.wvp.util.fadeTo
import com.ly.wvp.util.hideKeyboard
import com.ly.wvp.widget.PullToRefreshHelper
import com.ly.wvp.widget.RefreshIndicatorController
import kotlinx.coroutines.launch

/**
 * 设备列表页（Material3，扁平结构）。
 *
 * 交互：
 *  - 顶部搜索 + 在线筛选
 *  - 下拉刷新 / 上拉加载更多
 *  - 点击设备进入通道列表
 */
class DeviceListFragmentV2 : Fragment() {

    private var _binding: FragmentDeviceListV2Binding? = null
    private val binding get() = _binding!!

    private val viewModel: DeviceListViewModelV2 by viewModels()

    private lateinit var adapter: DeviceAdapterV2

    /** 下拉刷新与按钮刷新是否由按钮发起（现已统一由指示器展示，保留供后续区分） */
    private var refreshingByButton = false

    private lateinit var refreshIndicator: RefreshIndicatorController

    override fun onCreateView(
        inflater: LayoutInflater,
        container: ViewGroup?,
        savedInstanceState: Bundle?
    ): View {
        _binding = FragmentDeviceListV2Binding.inflate(inflater, container, false)
        return binding.root
    }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)
        // Edge-to-Edge：AppBar 避让状态栏，列表避让导航栏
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
    }

    private fun setupToolbar() {
        binding.toolbar.setNavigationIcon(R.drawable.ic_menu)
        binding.toolbar.setNavigationOnClickListener {
            (requireActivity() as? MainActivity)?.openDrawer()
        }
        binding.toolbar.inflateMenu(R.menu.menu_device_list)
        binding.toolbar.setOnMenuItemClickListener { item ->
            when (item.itemId) {
                R.id.action_refresh -> {
                    refreshingByButton = true
                    viewModel.refresh()
                    true
                }
                else -> false
            }
        }
    }

    private fun setupList() {
        adapter = DeviceAdapterV2 { device -> openChannels(device) }

        binding.recyclerDevices.layoutManager = LinearLayoutManager(requireContext())
        binding.recyclerDevices.adapter = adapter

        // 下拉刷新：使用轻量手势检测，不引入 SwipeRefreshLayout 的指示器；
        // 视觉反馈统一由 Toolbar 的 DotsLoadingView 承担。
        PullToRefreshHelper.attach(binding.recyclerDevices) {
            refreshingByButton = false
            viewModel.refresh()
        }

        // 上拉加载更多：距底部 3 项时触发
        binding.recyclerDevices.addOnScrollListener(object : RecyclerView.OnScrollListener() {
            override fun onScrolled(rv: RecyclerView, dx: Int, dy: Int) {
                if (dy <= 0) return
                val lm = rv.layoutManager as? LinearLayoutManager ?: return
                val lastVisible = lm.findLastVisibleItemPosition()
                val total = lm.itemCount
                if (total > 0 && lastVisible >= total - 3) {
                    viewModel.loadMore()
                }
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
                    // 视觉反馈统一使用 Toolbar 中央的 8 点指示器
                    refreshIndicator.update(state.refreshing || state.loading)

                    if (!state.refreshing) {
                        refreshingByButton = false
                    }

                    // 三态切换：仅在非刷新态下控制，避免下拉刷新时列表消失
                    if (!state.refreshing) {
                        when {
                            state.loading && !state.loadedOnce ->
                                binding.stateLayout.showLoading()

                            state.error != null && state.devices.isEmpty() ->
                                binding.stateLayout.showError(state.error) { viewModel.refresh() }

                            state.loadedOnce && state.devices.isEmpty() ->
                                binding.stateLayout.showEmpty(
                                    when (state.filter) {
                                        OnlineFilter.ONLINE -> "暂无在线设备"
                                        OnlineFilter.OFFLINE -> "暂无离线设备"
                                        else -> getString(R.string.device_empty)
                                    }
                                )

                            else -> binding.stateLayout.showContent()
                        }
                    } else {
                        binding.stateLayout.showContent()
                    }

                    adapter.submitList(state.devices)

                    // 分页错误用 Snackbar 提示，不清空已有数据
                    if (state.error != null && state.devices.isNotEmpty()) {
                        Snackbar.make(binding.root, state.error, Snackbar.LENGTH_LONG).show()
                        viewModel.consumeError()
                    }
                }
            }
        }
    }

    private fun openChannels(device: DeviceDto) {
        val args = Bundle().apply {
            putString(ChannelListFragment.ARG_DEVICE_ID, device.deviceId)
            putString(ChannelListFragment.ARG_DEVICE_NAME, device.displayName)
        }
        findNavController().navigate(R.id.action_devices_to_channels, args)
    }

    override fun onDestroyView() {
        binding.recyclerDevices.adapter = null
        super.onDestroyView()
        _binding = null
    }
}
