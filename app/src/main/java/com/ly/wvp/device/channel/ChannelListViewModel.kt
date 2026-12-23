package com.ly.wvp.device.channel

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.ly.wvp.data.api.ApiProvider
import com.ly.wvp.data.api.WvpException
import com.ly.wvp.data.api.dto.DeviceChannelDto
import com.ly.wvp.device.list.OnlineFilter
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

data class ChannelListUiState(
    val channels: List<DeviceChannelDto> = emptyList(),
    val loading: Boolean = false,
    val refreshing: Boolean = false,
    val loadingMore: Boolean = false,
    val hasMore: Boolean = false,
    val loadedOnce: Boolean = false,
    val error: String? = null,
    val query: String = "",
    val filter: OnlineFilter = OnlineFilter.ALL
)

/**
 * 通道列表 ViewModel。
 *
 * @param deviceId 所属设备的国标编号（即设备列表中的 deviceId）
 */
class ChannelListViewModel : ViewModel() {

    private val _uiState = MutableStateFlow(ChannelListUiState())
    val uiState: StateFlow<ChannelListUiState> = _uiState.asStateFlow()

    private var deviceId: String = ""
    private var page = 1
    private var searchJob: Job? = null

    /** 由 Fragment 在首次创建时调用 */
    fun start(deviceId: String) {
        if (this.deviceId == deviceId && _uiState.value.loadedOnce) return
        this.deviceId = deviceId
        page = 1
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

        if (initial) _uiState.update { it.copy(loading = true) }

        viewModelScope.launch {
            val result = withContext(Dispatchers.IO) {
                runCatching {
                    if (deviceId.isNotBlank()) {
                        ApiProvider.api().queryChannels(
                            deviceId = deviceId,
                            page = page,
                            count = PAGE_SIZE,
                            query = state.query.takeIf { it.isNotBlank() },
                            onlineOnly = onlineOnly
                        )
                    } else {
                        ApiProvider.api().queryAllChannels(
                            page = page,
                            count = PAGE_SIZE,
                            query = state.query.takeIf { it.isNotBlank() },
                            onlineOnly = onlineOnly
                        )
                    }
                }
            }

            result.onSuccess { pageInfo ->
                _uiState.update { current ->
                    val merged = if (page == 1) {
                        pageInfo.list
                    } else {
                        val existing = current.channels.map { it.deviceId }.toSet()
                        current.channels + pageInfo.list.filterNot { it.deviceId in existing }
                    }
                    current.copy(
                        channels = merged,
                        loading = false,
                        refreshing = false,
                        loadingMore = false,
                        hasMore = pageInfo.hasNextPage,
                        loadedOnce = true,
                        error = null
                    )
                }
            }.onFailure { throwable ->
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

    private fun resolveError(throwable: Throwable): String =
        WvpException.userMessage(throwable, timeoutMsg = "连接超时，请稍后重试")

    companion object {
        private const val PAGE_SIZE = 20
        private const val SEARCH_DEBOUNCE_MS = 300L
    }
}
