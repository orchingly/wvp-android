package com.ly.wvp.widget

import android.view.View
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.lifecycleScope
import com.ly.wvp.util.fadeTo
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/**
 * 列表页刷新指示器的统一控制器。
 *
 * 负责把「是否正在刷新」映射为 Toolbar 中央 [DotsLoadingView] 的显隐，
 * 并保证：
 *  - 显示时立即出现，隐藏时渐隐（视觉更柔和）
 *  - 最短可见 [MIN_VISIBLE_MS]，避免刷新过快时“闪一下”
 *
 * 使用方只需在状态变化时调用 [update]。
 *
 * 注意：[DotsLoadingView] 自身在可见/不可见时启停动画，
 * 这里只控制显隐，无需干预动画生命周期。
 */
class RefreshIndicatorController(
    private val lifecycleOwner: LifecycleOwner,
    private val indicator: DotsLoadingView,
    private val minVisibleMs: Long = DEFAULT_MIN_VISIBLE_MS
) {

    private var visibleAt = 0L
    private var hideJob: Job? = null

    fun update(loading: Boolean) {
        if (loading) {
            visibleAt = System.currentTimeMillis()
            hideJob?.cancel()
            indicator.animate().cancel()
            indicator.alpha = 1f
            indicator.visibility = View.VISIBLE
            return
        }

        if (indicator.visibility != View.VISIBLE) return

        val elapsed = System.currentTimeMillis() - visibleAt
        val remain = minVisibleMs - elapsed
        hideJob?.cancel()
        if (remain <= 0) {
            indicator.fadeTo(false)
        } else {
            hideJob = lifecycleOwner.lifecycleScope.launch {
                delay(remain)
                indicator.fadeTo(false)
            }
        }
    }

    companion object {
        /** 默认最短可见时长：约为 8 点动画的半个循环，足够看清 */
        const val DEFAULT_MIN_VISIBLE_MS = 500L
    }
}
