package com.ly.wvp.widget

import android.animation.ValueAnimator
import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.util.AttributeSet
import android.view.View
import android.view.animation.LinearInterpolator
import androidx.core.content.ContextCompat
import com.ly.wvp.R

/**
 * 8 点环形加载指示器。
 *
 * 视觉：8 个等距圆点围成一圈，从最上方开始依次由亮变暗，形成追光效果。
 *
 * 实现：单条无限循环的 ValueAnimator 驱动 0..8 的浮点进度，
 * 每帧根据进度计算各点透明度后整体重绘一次，
 * 不使用帧动画资源，也不额外增加 View 层级。
 *
 * 尺寸由布局决定，默认 20dp；仅在可见时播放，隐藏即停止以省电。
 */
class DotsLoadingView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
    defStyleAttr: Int = 0
) : View(context, attrs, defStyleAttr) {

    private companion object {
        const val DOT_COUNT = 8
        const val CYCLE_MS = 900L
        const val MAX_ALPHA = 255
        const val MIN_ALPHA = 40
        const val DOT_RATIO = 0.20f
        const val RADIUS_RATIO = 0.34f
    }

    private val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = ContextCompat.getColor(context, R.color.colorPrimary)
    }

    private var animator: ValueAnimator? = null
    private var progress = 0f

    override fun onVisibilityChanged(changedView: View, visibility: Int) {
        super.onVisibilityChanged(changedView, visibility)
        if (visibility == VISIBLE) start() else stop()
    }

    override fun onDetachedFromWindow() {
        stop()
        super.onDetachedFromWindow()
    }

    fun start() {
        if (animator?.isRunning == true) return
        animator = ValueAnimator.ofFloat(0f, DOT_COUNT.toFloat()).apply {
            duration = CYCLE_MS
            interpolator = LinearInterpolator()
            repeatCount = ValueAnimator.INFINITE
            addUpdateListener {
                progress = it.animatedValue as Float
                invalidate()
            }
            start()
        }
    }

    fun stop() {
        animator?.cancel()
        animator = null
    }

    override fun onDraw(canvas: Canvas) {
        val w = width.toFloat()
        val h = height.toFloat()
        if (w <= 0f || h <= 0f) return

        val side = minOf(w, h)
        val cx = w / 2f
        val cy = h / 2f
        val radius = side * RADIUS_RATIO
        val dotRadius = side * DOT_RATIO / 2f

        for (i in 0 until DOT_COUNT) {
            // 从正上方开始顺时针排列
            val angle = Math.toRadians(-90.0 + i * (360.0 / DOT_COUNT))
            val x = cx + (radius * Math.cos(angle)).toFloat()
            val y = cy + (radius * Math.sin(angle)).toFloat()

            // 距离当前进度越近越亮
            var diff = (i - progress) % DOT_COUNT
            if (diff < 0) diff += DOT_COUNT
            val ratio = 1f - (diff / DOT_COUNT.toFloat())

            paint.alpha = (MIN_ALPHA + (MAX_ALPHA - MIN_ALPHA) * ratio).toInt()
            canvas.drawCircle(x, y, dotRadius, paint)
        }
    }

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val desired = dp(20).toInt()
        setMeasuredDimension(
            resolve(desired, widthMeasureSpec),
            resolve(desired, heightMeasureSpec)
        )
    }

    private fun resolve(desired: Int, measureSpec: Int): Int {
        val mode = MeasureSpec.getMode(measureSpec)
        val size = MeasureSpec.getSize(measureSpec)
        return when (mode) {
            MeasureSpec.EXACTLY -> size
            MeasureSpec.AT_MOST -> minOf(desired, size)
            else -> desired
        }
    }

    private fun dp(value: Int): Float = value * resources.displayMetrics.density
}
