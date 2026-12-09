package com.ly.wvp.device.play

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.ly.wvp.data.api.ApiProvider
import com.ly.wvp.data.api.WvpException
import com.ly.wvp.data.storage.DataStorage
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.concurrent.atomic.AtomicBoolean

/**
 * 播放页状态。
 */
data class PlayerUiState(
    val loading: Boolean = false,
    val playUrl: String? = null,
    /** 实际选中的协议（HTTP-FLV 等），用于日志定位 */
    val protocol: String? = null,
    val error: String? = null
)

/**
 * 实时播放 ViewModel。
 *
 * 核心职责：
 *  1. 拉流并做多协议回退
 *  2. 保证 /api/play/stop 只调用一次（避免服务端 SIP 会话与 RTP 端口泄漏）
 */
class PlayerViewModel : ViewModel() {

    private val _uiState = MutableStateFlow(PlayerUiState())
    val uiState: StateFlow<PlayerUiState> = _uiState.asStateFlow()

    private var deviceId: String = ""
    private var channelId: String = ""

    /** 是否请求过流，用于判断 stop 是否必要 */
    private val started = AtomicBoolean(false)

    /** stop 是否已执行，保证幂等 */
    private val stopped = AtomicBoolean(false)

    fun bind(deviceId: String, channelId: String) {
        this.deviceId = deviceId
        this.channelId = channelId
    }

    /**
     * 拉流。失败会自动重试。
     */
    fun start() {
        if (deviceId.isBlank() || channelId.isBlank()) {
            _uiState.update { it.copy(error = "参数错误：缺少设备或通道编号", loading = false) }
            return
        }
        if (_uiState.value.loading) return

        _uiState.update { it.copy(loading = true, error = null) }
        started.set(true)
        stopped.set(false)

        viewModelScope.launch {
            var attempt = 0
            while (attempt <= MAX_RETRY) {
                val result = withContext(Dispatchers.IO) {
                    runCatching { ApiProvider.api().startPlay(deviceId, channelId) }
                }

                val failure = result.exceptionOrNull()
                if (failure == null) {
                    val content = result.getOrNull()
                    val useHttps = DataStorage.requireConfig().enableTls
                    val picked = content?.pickPlayUrl(useHttps)
                    if (picked == null) {
                        _uiState.update {
                            it.copy(loading = false, error = "未获取到可用播放地址")
                        }
                        return@launch
                    }
                    _uiState.update {
                        it.copy(
                            loading = false,
                            error = null,
                            playUrl = picked.url,
                            protocol = picked.protocol
                        )
                    }
                    return@launch
                }

                attempt++
                if (attempt > MAX_RETRY) {
                    _uiState.update {
                        it.copy(loading = false, error = resolveError(failure))
                    }
                    return@launch
                }
                delay(if (attempt == 1) 2000L else 5000L)
            }
        }
    }

    /**
     * 停止播放（幂等）。
     *
     * 必须在离开播放页时调用，否则服务端 SIP 会话与 RTP 端口不会释放。
     */
    fun stop() {
        if (!started.get()) return
        if (!stopped.compareAndSet(false, true)) return

        val d = deviceId
        val c = channelId
        if (d.isBlank() || c.isBlank()) return

        viewModelScope.launch(Dispatchers.IO) {
            runCatching { ApiProvider.api().stopPlay(d, c) }
        }
    }

    /** 截图：取快照接口的图片字节 */
    fun snapshot(onResult: (ByteArray?) -> Unit) {
        if (deviceId.isBlank() || channelId.isBlank()) {
            onResult(null)
            return
        }
        viewModelScope.launch {
            val bytes = withContext(Dispatchers.IO) {
                runCatching { ApiProvider.api().channelSnap(deviceId, channelId) }.getOrNull()
            }
            onResult(bytes?.takeIf { it.isNotEmpty() })
        }
    }

    /** 云台指令 */
    fun ptz(command: String, speed: Int) {
        if (deviceId.isBlank() || channelId.isBlank()) return
        viewModelScope.launch(Dispatchers.IO) {
            runCatching {
                ApiProvider.api().ptz(
                    deviceId = deviceId,
                    channelId = channelId,
                    command = command,
                    horizonSpeed = speed,
                    verticalSpeed = speed,
                    zoomSpeed = speed
                )
            }
        }
    }

    fun consumeError() {
        _uiState.update { it.copy(error = null) }
    }

    private fun resolveError(throwable: Throwable?): String = when (throwable) {
        is WvpException -> when (throwable.kind) {
            WvpException.KIND_NO_NETWORK -> "无法连接服务器，请检查网络"
            WvpException.KIND_TIMEOUT -> "点播超时，设备可能未响应"
            WvpException.KIND_UNAUTHORIZED -> "登录已失效，请重新登录"
            else -> throwable.message
        }
        else -> throwable?.message ?: "播放失败"
    }

    override fun onCleared() {
        // 兜底：即使页面未显式调用 stop，ViewModel 销毁时也释放服务端资源
        stop()
        super.onCleared()
    }

    companion object {
        private const val MAX_RETRY = 2
    }
}
