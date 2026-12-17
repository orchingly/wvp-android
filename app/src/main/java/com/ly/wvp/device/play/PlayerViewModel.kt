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
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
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

    /** 通道主键（CommonGBChannel.id），云台控制接口需要它而非国标号 */
    private var channelKey: Int = 0

    /** 是否请求过流，用于判断 stop 是否必要 */
    private val started = AtomicBoolean(false)

    /** stop 是否已执行，保证幂等 */
    private val stopped = AtomicBoolean(false)

    /** 云台指令串行化锁，保证 start 一定先于 stop 到达服务端 */
    private val ptzMutex = Mutex()

    /** 本次云台移动开始的时间戳，用于保证最短持续时长 */
    private var ptzMoveStartAt: Long = 0L

    fun bind(deviceId: String, channelId: String, channelKey: Int = 0) {
        this.deviceId = deviceId
        this.channelId = channelId
        this.channelKey = channelKey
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

    /**
     * 云台指令。
     *
     * 两个关键约束：
     *  1. **串行**：用 [ptzMutex] 保证指令按调用顺序发送，「按下」一定先于「抬手 stop」
     *     到达服务端；否则快速点击时两个并发请求可能乱序，stop 先到就把移动取消了。
     *  2. **最短持续时长**：轻点一下若 start/stop 间隔太短，摄像头来不及动，
     *     视觉上就是「没反应」。因此 start 后至少保持 [PTZ_MIN_MOVE_MS] 再发 stop。
     */
    fun ptz(command: String, speed: Int) {
        if (channelKey <= 0) return
        viewModelScope.launch(Dispatchers.IO) {
            ptzMutex.withLock {
                if (command == "stop") {
                    // 抬手：保证从本次移动开始至少经过 PTZ_MIN_MOVE_MS 再停止
                    val elapsed = System.currentTimeMillis() - ptzMoveStartAt
                    if (elapsed in 0 until PTZ_MIN_MOVE_MS) {
                        delay(PTZ_MIN_MOVE_MS - elapsed)
                    }
                    runCatching { ApiProvider.api().ptz(channelKey, "stop", speed) }
                } else {
                    ptzMoveStartAt = System.currentTimeMillis()
                    runCatching { ApiProvider.api().ptz(channelKey, command, speed) }
                }
            }
        }
    }

    fun consumeError() {
        _uiState.update { it.copy(error = null) }
    }

    private fun resolveError(throwable: Throwable?): String =
        WvpException.userMessage(throwable, timeoutMsg = "点播超时，设备可能未响应")

    override fun onCleared() {
        // 兜底：即使页面未显式调用 stop，ViewModel 销毁时也释放服务端资源
        stop()
        super.onCleared()
    }

    companion object {
        private const val MAX_RETRY = 2

        /**
         * 云台单次移动的最短持续时长（毫秒）。
         *
         * 轻点方向键时 DOWN→UP 间隔可能只有十几毫秒，摄像头来不及动作，
         * 看起来就像「点了没反应」。强制保持这段时间再发 stop，
         * 让每次点击都能产生可见的位移。
         */
        private const val PTZ_MIN_MOVE_MS = 400L
    }
}
