package com.ly.wvp.data.api

import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.asSharedFlow

/**
 * 全局会话事件总线。
 *
 * 用于把「token 失效」这类跨模块事件从网络层投递到 UI 层。
 * 网络层不持有任何 Activity/Fragment 引用，避免内存泄漏。
 *
 * 用法：
 * ```
 * // 网络层发出
 * SessionEvents.notifyExpired()
 *
 * // 页面订阅
 * SessionEvents.expired.collect { navigateToLogin() }
 * ```
 */
object SessionEvents {

    private val _expired = MutableSharedFlow<Unit>(
        // replay = 1：若事件在订阅者就绪前发出（例如启动时校验请求返回 401），
        // 订阅者连上后仍能收到，避免停留在已失效的页面。
        replay = 1,
        extraBufferCapacity = 1
    )

    /** token 失效事件流 */
    val expired: SharedFlow<Unit> = _expired.asSharedFlow()

    /**
     * 由网络层在检测到鉴权失败时调用。
     *
     * 重复触发是安全的：订阅方需做「已在登录页则不跳转」的防重判断。
     */
    fun notifyExpired() {
        _expired.tryEmit(Unit)
    }

    /** 登录成功后清除失效标记，避免下次进入时被历史事件误触发 */
    @OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)
    fun reset() {
        _expired.resetReplayCache()
    }
}
