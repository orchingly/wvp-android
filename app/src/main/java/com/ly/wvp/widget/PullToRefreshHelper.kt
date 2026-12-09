package com.ly.wvp.widget

import android.view.MotionEvent
import android.view.ViewConfiguration
import androidx.recyclerview.widget.RecyclerView
import kotlin.math.abs

/**
 * 轻量下拉刷新手势检测。
 *
 * 替代 SwipeRefreshLayout：后者即便把指示器颜色设为透明，
 * 自带的圆形指示器 View 仍会渲染并占用下拉间隙，无法彻底去掉。
 *
 * 本检测器不添加任何视觉元素，仅在「列表位于顶部 + 下拉超过阈值」时回调，
 * 视觉反馈由页面自己决定（本项目中是 Toolbar 中央的 [DotsLoadingView]）。
 *
 * 用法：
 * ```
 * PullToRefreshHelper.attach(recyclerView) { onRefresh() }
 * ```
 */
class PullToRefreshHelper private constructor(
    private val onRefresh: () -> Unit
) : RecyclerView.OnItemTouchListener {

    private var touchSlop = 0f
    private var triggerDistance = 0f
    private var downY = 0f
    private var downX = 0f
    private var triggered = false

    override fun onInterceptTouchEvent(rv: RecyclerView, e: MotionEvent): Boolean {
        if (touchSlop == 0f) {
            touchSlop = ViewConfiguration.get(rv.context).scaledTouchSlop.toFloat()
            triggerDistance = touchSlop * 3f
        }
        when (e.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                downY = e.y
                downX = e.x
                triggered = false
            }

            MotionEvent.ACTION_MOVE -> {
                if (triggered) return false
                val dy = e.y - downY
                val dx = e.x - downX
                // 竖直下拉、横向位移不大、且列表已在顶部时才触发
                if (dy > triggerDistance && abs(dy) > abs(dx) && !rv.canScrollVertically(-1)) {
                    triggered = true
                    onRefresh()
                }
            }

            MotionEvent.ACTION_UP,
            MotionEvent.ACTION_CANCEL -> triggered = false
        }
        // 始终不拦截，交给 RecyclerView 正常滚动
        return false
    }

    override fun onTouchEvent(rv: RecyclerView, e: MotionEvent) = Unit

    override fun onRequestDisallowInterceptTouchEvent(disallowIntercept: Boolean) = Unit

    companion object {
        /** 为 RecyclerView 挂载下拉刷新检测 */
        fun attach(recyclerView: RecyclerView, onRefresh: () -> Unit): PullToRefreshHelper {
            val helper = PullToRefreshHelper(onRefresh)
            recyclerView.addOnItemTouchListener(helper)
            return helper
        }
    }
}
