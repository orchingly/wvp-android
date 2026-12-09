package com.ly.wvp.device.list

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.ly.wvp.data.api.ApiProvider
import com.ly.wvp.data.api.WvpException
import com.ly.wvp.data.api.dto.DeviceDto
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * 在线筛选条件。
 */
enum class OnlineFilter { ALL, ONLINE, OFFLINE }

data class DeviceListUiState(
    val devices: List<DeviceDto> = emptyList(),
    val loading: Boolean = false,
    val refreshing: Boolean = false,
    val loadingMore: Boolean = false,
    val hasMore: Boolean = false,
    /** 首次加载完成前为 false，用于决定显示三态中的哪一个 */
    val loadedOnce: Boolean = false,
    val error: String? = null,
    val query: String = "",
    val filter: OnlineFilter = OnlineFilter.ALL
)

/**
 * 设备列表 ViewModel。
 *
 * 设计要点：
 *  - 不再在加载设备后并发拉取所有通道（消除 N+1 请求）
 *  - 搜索防抖 300ms
 *  - 分页按 hasNextPage 判断是否还有更多
 */
class DeviceListViewModelV2 : ViewModel() {

    private val _uiState = MutableStateFlow(DeviceListUiState())
    val uiState: StateFlow<DeviceListUiState> = _uiState.asStateFlow()

    private var page = 1
    private var searchJob: Job? = null

    init {
        load(initial = true)
    }

    fun refresh() {
        _uiState.update { it.copy(refreshing = true, error = null) }
        page = 1
        load(initial = false)
    }

    fun loadMore() {
        val state = _uiState.value
        if (state.loadingMore || !state.hasMore || state.loading) return
        _uiState.update { it.copy(loadingMore = true) }
        page += 1
        load(initial = false)
    }

    fun onSearchChanged(text: String) {
        _uiState.update { it.copy(query = text) }
        searchJob?.cancel()
        searchJob = viewModelScope.launch {
            delay(SEARCH_DEBOUNCE_MS)
            page = 1
            load(initial = true)
        }
    }

    fun onFilterChanged(filter: OnlineFilter) {
        if (_uiState.value.filter == filter) return
        _uiState.update { it.copy(filter = filter) }
        page = 1
        load(initial = true)
    }

    fun consumeError() {
        _uiState.update { it.copy(error = null) }
    }

    private fun load(initial: Boolean) {
        val state = _uiState.value
        val onlineOnly = when (state.filter) {
            OnlineFilter.ALL -> null
            OnlineFilter.ONLINE -> true
            OnlineFilter.OFFLINE -> false
        }

        if (initial) {
            _uiState.update { it.copy(loading = true) }
        }

        viewModelScope.launch {
            val result = withContext(Dispatchers.IO) {
                runCatching {
                    ApiProvider.api().queryDevices(
                        page = page,
                        count = PAGE_SIZE,
                        query = state.query.takeIf { it.isNotBlank() },
                        onlineOnly = onlineOnly
                    )
                }
            }

            result.onSuccess { pageInfo ->
                _uiState.update { current ->
                    val merged = if (page == 1) {
                        pageInfo.list
                    } else {
                        // 去重，防止分页期间数据变动导致重复项
                        val existing = current.devices.map { it.deviceId }.toSet()
                        current.devices + pageInfo.list.filterNot { it.deviceId in existing }
                    }
                    current.copy(
                        devices = merged,
                        loading = false,
                        refreshing = false,
                        loadingMore = false,
                        hasMore = pageInfo.hasNextPage,
                        loadedOnce = true,
                        error = null
                    )
                }
            }.onFailure { throwable ->
                // 分页失败时回退页码，避免跳过一页
                if (page > 1) page -= 1
                _uiState.update {
                    it.copy(
                        loading = false,
                        refreshing = false,
                        loadingMore = false,
                        loadedOnce = true,
                        error = resolveError(throwable)
                    )
                }
            }
        }
    }

    private fun resolveError(throwable: Throwable): String = when (throwable) {
        is WvpException -> when (throwable.kind) {
            WvpException.KIND_NO_NETWORK -> "无法连接服务器，请检查网络与服务器地址"
            WvpException.KIND_TIMEOUT -> "连接超时，请稍后重试"
            WvpException.KIND_UNAUTHORIZED -> "登录已失效，请重新登录"
            else -> throwable.message
        }
        else -> throwable.message ?: "加载失败"
    }

    companion object {
        private const val PAGE_SIZE = 20
        private const val SEARCH_DEBOUNCE_MS = 300L
    }
}
