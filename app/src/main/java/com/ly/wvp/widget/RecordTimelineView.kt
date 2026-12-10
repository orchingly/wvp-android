package com.ly.wvp.widget

import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF
import android.util.AttributeSet
import android.view.MotionEvent
import android.view.View
import androidx.core.content.ContextCompat
import com.ly.wvp.R

/**
 * 一天 24 小时录像时间轴。
 *
 * 与通用的 SubsectionSeekBar 相比，本控件专为「当天录像」场景设计：
 *  - 坐标固定为 0..86400 秒，无需外部设置 max
 *  - 录像段 = 水平色块；报警 = 单点圆点
 *  - 拖动时回调 onScrub（不停顿），松手回调 onSeek
 *
 * 不依赖任何特定父容器或外部 View，可独立放入任意布局。
 */
class RecordTimelineView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
    defStyleAttr: Int = 0
) : View(context, attrs, defStyleAttr) {

    /** 录像段：[startSec, endSec] */
    private var segments: List<Pair<Int, Int>> = emptyList()

    /** 报警点（秒） */
    private var alarmPoints: List<Int> = emptyList()

    /** 当前游标位置（秒） */
    var progress: Int = 0
        set(value) {
            val clamped = value.coerceIn(0, MAX_SEC)
            if (field != clamped) {
                field = clamped
                invalidate()
            }
        }

    /** 拖动中回调（仅更新游标） */
    var onScrub: ((Int) -> Unit)? = null

    /** 松手回调（触发播放） */
    var onSeek: ((Int) -> Unit)? = null

    private val trackPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = ContextCompat.getColor(context, R.color.colorOutlineVariant)
    }
    private val segmentPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = ContextCompat.getColor(context, R.color.colorPrimary)
    }
    private val alarmPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = ContextCompat.getColor(context, R.color.colorError)
    }
    private val thumbPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = ContextCompat.getColor(context, R.color.colorOnSurface)
    }

    private val thumbRadiusPx = dp(6f)
    private val trackHeightPx = dp(8f)
    private val alarmRadiusPx = dp(3f)
    private val segmentRadiusPx = dp(2f)

    private var trackRect = RectF()
    private var left = 0f
    private var width = 0f

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        super.onSizeChanged(w, h, oldw, oldh)
        left = paddingLeft + thumbRadiusPx
        width = (w - paddingLeft - paddingRight - thumbRadiusPx * 2).coerceAtLeast(1f)
        val cy = h / 2f
        trackRect.set(left, cy - trackHeightPx / 2f, left + width, cy + trackHeightPx / 2f)
    }

    fun setData(segments: List<Pair<Int, Int>>, alarmPoints: List<Int>) {
        this.segments = segments
        this.alarmPoints = alarmPoints
        invalidate()
    }

    override fun onDraw(canvas: Canvas) {
        // 轨道底色
        canvas.drawRoundRect(trackRect, segmentRadiusPx, segmentRadiusPx, trackPaint)

        // 录像段
        for ((start, end) in segments) {
            val x1 = left + width * (start.toFloat() / MAX_SEC)
            val x2 = left + width * (end.toFloat() / MAX_SEC)
            if (x2 - x1 < 1f) continue
            canvas.drawRoundRect(
                RectF(x1, trackRect.top, x2, trackRect.bottom),
                segmentRadiusPx, segmentRadiusPx, segmentPaint
            )
        }

        // 报警点
        val cy = trackRect.centerY()
        for (sec in alarmPoints) {
            val x = left + width * (sec.toFloat() / MAX_SEC)
            canvas.drawCircle(x, cy, alarmRadiusPx, alarmPaint)
        }

        // 游标
        val thumbX = left + width * (progress.toFloat() / MAX_SEC)
        canvas.drawCircle(thumbX, cy, thumbRadiusPx, thumbPaint)
        // 游标内圈用背景色，形成环形
        thumbPaint.color = ContextCompat.getColor(context, R.color.colorSurface)
        canvas.drawCircle(thumbX, cy, thumbRadiusPx / 2f, thumbPaint)
        thumbPaint.color = ContextCompat.getColor(context, R.color.colorOnSurface)
    }

    override fun onTouchEvent(event: MotionEvent): Boolean {
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN,
            MotionEvent.ACTION_MOVE -> {
                parent?.requestDisallowInterceptTouchEvent(true)
                val sec = xToSec(event.x)
                progress = sec
                onScrub?.invoke(sec)
                return true
            }

            MotionEvent.ACTION_UP,
            MotionEvent.ACTION_CANCEL -> {
                parent?.requestDisallowInterceptTouchEvent(false)
                onSeek?.invoke(progress)
                return true
            }
        }
        return super.onTouchEvent(event)
    }

    private fun xToSec(x: Float): Int {
        val ratio = ((x - left) / width).coerceIn(0f, 1f)
        return (ratio * MAX_SEC).toInt()
    }

    private fun dp(value: Float): Float = value * resources.displayMetrics.density

    companion object {
        /** 一天的秒数 */
        const val MAX_SEC = 24 * 3600
    }
}
