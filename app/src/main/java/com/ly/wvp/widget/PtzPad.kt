package com.ly.wvp.widget

import android.content.Context
import android.util.AttributeSet
import android.view.LayoutInflater
import android.view.MotionEvent
import android.view.View
import android.widget.FrameLayout
import android.widget.ImageView
import com.ly.wvp.R

/**
 * 环形云台方向盘。
 *
 * 位置在 onLayout 中按半径计算，因此任意尺寸自适应，
 * 不使用绝对坐标与固定 dp。
 *
 * 交互：按下立即发方向指令；抬起发 stop。
 */
class PtzPad @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
    defStyleAttr: Int = 0
) : FrameLayout(context, attrs, defStyleAttr) {

    /** 方向回调：(command, pressed) */
    var onDirection: ((command: String, pressed: Boolean) -> Unit)? = null

    private val directions = listOf(
        DirectionKey("upleft", -135.0),
        DirectionKey("up", -90.0),
        DirectionKey("upright", -45.0),
        DirectionKey("left", 180.0),
        DirectionKey("right", 0.0),
        DirectionKey("downleft", 135.0),
        DirectionKey("down", 90.0),
        DirectionKey("downright", 45.0)
    )

    private val buttons = ArrayList<Pair<DirectionKey, View>>()
    private lateinit var centerButton: View

    init {
        buildButtons()
    }

    private fun buildButtons() {
        directions.forEach { dir ->
            val view = LayoutInflater.from(context)
                .inflate(R.layout.view_ptz_key, this, false)
            view.layoutParams = LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT)
            view.findViewById<ImageView>(R.id.iv_arrow).rotation = dir.angle.toFloat() + 90f
            view.setOnTouchListener { v, event ->
                when (event.actionMasked) {
                    MotionEvent.ACTION_DOWN -> {
                        v.isPressed = true
                        onDirection?.invoke(dir.command, true)
                        true
                    }
                    MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                        v.isPressed = false
                        onDirection?.invoke(STOP, false)
                        true
                    }
                    else -> false
                }
            }
            addView(view)
            buttons.add(dir to view)
        }

        centerButton = LayoutInflater.from(context)
            .inflate(R.layout.view_ptz_center, this, false)
        centerButton.layoutParams =
            LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT)
        centerButton.setOnClickListener { onDirection?.invoke(STOP, false) }
        addView(centerButton)
    }

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val w = MeasureSpec.getSize(widthMeasureSpec)
        val h = MeasureSpec.getSize(heightMeasureSpec)
        val side = if (w == 0 || h == 0) dp(240) else minOf(w, h)

        // 方向键尺寸按半径比例换算
        val keySize = (side * KEY_RATIO).toInt()
        val centerSize = (side * CENTER_RATIO).toInt()
        buttons.forEach { (_, v) ->
            v.measure(
                MeasureSpec.makeMeasureSpec(keySize, MeasureSpec.EXACTLY),
                MeasureSpec.makeMeasureSpec(keySize, MeasureSpec.EXACTLY)
            )
        }
        centerButton.measure(
            MeasureSpec.makeMeasureSpec(centerSize, MeasureSpec.EXACTLY),
            MeasureSpec.makeMeasureSpec(centerSize, MeasureSpec.EXACTLY)
        )

        setMeasuredDimension(side, side)
    }

    override fun onLayout(changed: Boolean, l: Int, t: Int, r: Int, b: Int) {
        val w = r - l
        val h = b - t
        val cx = w / 2f
        val cy = h / 2f

        buttons.forEach { (dir, view) ->
            val childW = view.measuredWidth
            val childH = view.measuredHeight
            val radius = w / 2f - maxOf(childW, childH) / 2f * RADIUS_FACTOR
            val rad = Math.toRadians(dir.angle)
            val x = cx + (radius * Math.cos(rad)).toFloat()
            val y = cy + (radius * Math.sin(rad)).toFloat()
            view.layout(
                (x - childW / 2f).toInt(),
                (y - childH / 2f).toInt(),
                (x + childW / 2f).toInt(),
                (y + childH / 2f).toInt()
            )
        }

        val cw = centerButton.measuredWidth
        val ch = centerButton.measuredHeight
        centerButton.layout(
            (cx - cw / 2f).toInt(),
            (cy - ch / 2f).toInt(),
            (cx + cw / 2f).toInt(),
            (cy + ch / 2f).toInt()
        )
    }

    private fun dp(value: Int): Int = (value * resources.displayMetrics.density).toInt()

    private class DirectionKey(val command: String, val angle: Double)

    companion object {
        const val STOP = "stop"
        private const val KEY_RATIO = 0.24f
        private const val CENTER_RATIO = 0.26f
        private const val RADIUS_FACTOR = 1.0f
    }
}
