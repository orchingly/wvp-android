package com.ly.wvp.widget

import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.util.AttributeSet
import android.view.MotionEvent
import android.view.VelocityTracker
import android.view.View
import android.view.ViewConfiguration
import android.widget.OverScroller
import androidx.core.content.ContextCompat
import com.ly.wvp.R
import java.util.Locale

/**
 * 竖向时间墙：一整天的录像时间尺，滚轮式选择时刻。
 *
 * ## 设计原则：它是一把「尺子」，不是「卡片列表」
 *
 *  - **间隙压缩（Gap Compression）**：整天 0..86400 秒中，无录像的超长空白段（>30分钟）会被折叠压缩为固定短高度，
 *    有录像的片段及短间隙保持原比例显示，确保用户无需漫长滚动即可一键滑过半天空白。
 *  - **直角**：所有录像段、轨道一律直角（矩形），不用圆角。
 *  - **连续**：录像段首尾相接时看起来就是一条连续的高亮带，中间不插任何占位。
 */
class RecordTimeWallView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
    defStyleAttr: Int = 0
) : View(context, attrs, defStyleAttr) {

    // ---------------------------------------------------------------------
    // 数据与分段区块（支持空白压缩）
    // ---------------------------------------------------------------------

    /** 录像段（当天 0 点起的秒），按开始时间升序 */
    private var segments: List<Pair<Int, Int>> = emptyList()

    data class TimeWallAlarm(
        val sec: Int,
        val type: String?,
        val description: String?
    )

    private var alarms: List<TimeWallAlarm> = emptyList()

    private data class TimeBlock(
        val startSec: Int,
        val endSec: Int,
        val isSegment: Boolean,
        val virtualTop: Float,
        val virtualHeight: Float
    ) {
        val virtualBottom: Float get() = virtualTop + virtualHeight
    }

    private var timeBlocks: List<TimeBlock> = emptyList()
    private var totalVirtualHeight: Float = 0f

    private val alarmDotPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.FILL
    }

    /** 当前选中时刻（当天 0 点起的秒），-1 表示当天无录像 */
    var selectedSec: Int = -1
        private set

    /** 选中时刻变化回调 */
    var onSelectionChanged: ((sec: Int, inSegment: Boolean) -> Unit)? = null

    /** 吸附完成后确认选择 */
    var onSeek: ((sec: Int) -> Unit)? = null

    /** 用户是否正在拖动或惯性滚动 */
    val isUserDragging: Boolean
        get() = dragging || !scroller.isFinished

    // ---------------------------------------------------------------------
    // 画笔
    // ---------------------------------------------------------------------

    private val rulerPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = ContextCompat.getColor(context, R.color.colorOutlineVariant)
    }
    private val segmentPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = ContextCompat.getColor(context, R.color.colorPrimary)
    }
    private val tickPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = ContextCompat.getColor(context, R.color.colorOnSurfaceVariant)
    }
    private val tickTextPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = ContextCompat.getColor(context, R.color.colorOnSurfaceVariant)
        textAlign = Paint.Align.LEFT
    }
    private val axisPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = ContextCompat.getColor(context, R.color.colorPrimary)
        style = Paint.Style.STROKE
        strokeWidth = dp(1.5f)
    }
    private val axisArrowPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = ContextCompat.getColor(context, R.color.colorPrimary)
    }
    private val capsulePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = ContextCompat.getColor(context, R.color.colorPrimary)
    }
    private val axisTextPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = ContextCompat.getColor(context, R.color.colorOnPrimary)
        textAlign = Paint.Align.CENTER
        isFakeBoldText = true
    }

    private val rulerWidthPx = dp(10f)
    private val bandHeightPx = dp(40f)

    private var rulerLeft = 0f
    private var rulerRight = 0f
    private var bandTop = 0f
    private var bandBottom = 0f

    private var scrollY = 0f
    private var pxPerMinute = 0f

    private val contentHeight: Float
        get() = totalVirtualHeight

    private val minScroll: Float
        get() = -height / 2f

    private val maxScroll: Float
        get() = (contentHeight - height / 2f).coerceAtLeast(minScroll)

    private val scroller = OverScroller(context)
    private var lastTouchY = 0f
    private val touchSlop = ViewConfiguration.get(context).scaledTouchSlop
    private var dragging = false
    private var velocityTracker: VelocityTracker? = null

    init {
        tickTextPaint.textSize = dp(11f)
        axisTextPaint.textSize = dp(11f)
    }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        super.onSizeChanged(w, h, oldw, oldh)
        rulerRight = w - paddingRight - dp(RULER_RIGHT_MARGIN_DP)
        rulerLeft = rulerRight - rulerWidthPx
        bandTop = h / 2f - bandHeightPx / 2f
        bandBottom = h / 2f + bandHeightPx / 2f
        recomputeScale()
        scrollY = scrollY.coerceIn(minScroll, maxScroll)
        updateSelection()
    }

    private fun recomputeScale() {
        pxPerMinute = resources.displayMetrics.density * PX_PER_MINUTE_DP
        recomputeBlocks()
    }

    /**
     * 重建时间分块（实现空白间隙压缩）：
     * 录像段保持全比例，超过 30 分钟的无录像空白段被折叠压缩为 28dp。
     */
    private fun recomputeBlocks() {
        val blocks = mutableListOf<TimeBlock>()
        var currentSec = 0
        val normalPxPerSec = pxPerMinute / 60f
        val compressedGapHeight = dp(28f)
        val compressThresholdSec = 30 * 60 // 超过 30 分钟的空白进行压缩

        val sortedSegments = segments.sortedBy { it.first }

        for ((start, end) in sortedSegments) {
            if (start > currentSec) {
                val gapSec = start - currentSec
                val height = if (gapSec > compressThresholdSec) {
                    compressedGapHeight
                } else {
                    gapSec * normalPxPerSec
                }
                val top = blocks.lastOrNull()?.virtualBottom ?: 0f
                blocks.add(TimeBlock(currentSec, start, isSegment = false, virtualTop = top, virtualHeight = height))
            }
            val segSec = end - start
            val height = segSec * normalPxPerSec
            val top = blocks.lastOrNull()?.virtualBottom ?: 0f
            blocks.add(TimeBlock(start, end, isSegment = true, virtualTop = top, virtualHeight = height))
            currentSec = end
        }

        if (currentSec < MAX_SEC) {
            val gapSec = MAX_SEC - currentSec
            val height = if (gapSec > compressThresholdSec) {
                compressedGapHeight
            } else {
                gapSec * normalPxPerSec
            }
            val top = blocks.lastOrNull()?.virtualBottom ?: 0f
            blocks.add(TimeBlock(currentSec, MAX_SEC, isSegment = false, virtualTop = top, virtualHeight = height))
        }

        timeBlocks = blocks
        totalVirtualHeight = blocks.lastOrNull()?.virtualBottom ?: (MAX_SEC / 60f * pxPerMinute)
    }

    private fun secToVirtualY(sec: Int): Float {
        if (timeBlocks.isEmpty()) return sec / 60f * pxPerMinute
        val clamped = sec.coerceIn(0, MAX_SEC)
        val block = timeBlocks.find { clamped in it.startSec..it.endSec }
            ?: timeBlocks.lastOrNull()
            ?: return 0f
        val nonNullBlock = block ?: return 0f
        val blockSpan = (nonNullBlock.endSec - nonNullBlock.startSec).coerceAtLeast(1)
        val ratio = (clamped - nonNullBlock.startSec).toFloat() / blockSpan.toFloat()
        return nonNullBlock.virtualTop + ratio * nonNullBlock.virtualHeight
    }

    private fun virtualYToSec(virtualY: Float): Int {
        if (timeBlocks.isEmpty()) return (virtualY / pxPerMinute * 60f).toInt().coerceIn(0, MAX_SEC)
        val block = timeBlocks.find { virtualY in it.virtualTop..it.virtualBottom }
            ?: if (virtualY < 0f) timeBlocks.firstOrNull() else timeBlocks.lastOrNull()
            ?: return 0
        val nonNullBlock = block ?: return 0
        val blockSpan = (nonNullBlock.endSec - nonNullBlock.startSec).coerceAtLeast(1)
        val ratio = ((virtualY - nonNullBlock.virtualTop) / nonNullBlock.virtualHeight.coerceAtLeast(1f)).coerceIn(0f, 1f)
        return (nonNullBlock.startSec + ratio * blockSpan).toInt().coerceIn(0, MAX_SEC)
    }

    private fun secToY(sec: Int): Float = secToVirtualY(sec) - scrollY
    private fun yToSec(y: Float): Int = virtualYToSec(y + scrollY)

    // ---------------------------------------------------------------------
    // 数据入口
    // ---------------------------------------------------------------------

    fun setSegments(segments: List<Pair<Int, Int>>) {
        setSegmentsAndAlarms(segments, emptyList())
    }

    fun setSegmentsAndAlarms(segments: List<Pair<Int, Int>>, alarms: List<TimeWallAlarm>) {
        this.segments = mergeAdjacent(segments.sortedBy { it.first })
        this.alarms = alarms.sortedBy { it.sec }
        recomputeBlocks()
        scrollY = scrollY.coerceIn(minScroll, maxScroll)
        updateSelection()
        invalidate()
    }

    private fun mergeAdjacent(sorted: List<Pair<Int, Int>>): List<Pair<Int, Int>> {
        if (sorted.isEmpty()) return emptyList()
        val merged = ArrayList<Pair<Int, Int>>(sorted.size)
        var curStart = sorted[0].first
        var curEnd = sorted[0].second

        for (i in 1 until sorted.size) {
            val (start, end) = sorted[i]
            if (start - curEnd <= MERGE_GAP_SEC) {
                curEnd = maxOf(curEnd, end)
            } else {
                merged.add(curStart to curEnd)
                curStart = start
                curEnd = end
            }
        }
        merged.add(curStart to curEnd)
        return merged
    }

    // ---------------------------------------------------------------------
    // 绘制
    // ---------------------------------------------------------------------

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)

        // 1. 时间尺底轨
        canvas.drawRect(
            rulerLeft, paddingTop.toFloat(),
            rulerRight, height - paddingBottom.toFloat(),
            rulerPaint
        )

        // 2. 录像段与压缩空白段
        for (block in timeBlocks) {
            val top = block.virtualTop - scrollY
            val bottom = block.virtualBottom - scrollY
            if (bottom < 0f || top > height) continue

            if (block.isSegment) {
                canvas.drawRect(
                    rulerLeft,
                    top.coerceAtLeast(0f),
                    rulerRight,
                    bottom.coerceAtMost(height.toFloat()),
                    segmentPaint
                )
            } else {
                // 空白段：如果被压缩了，画一个小横线指示
                if (block.virtualHeight < dp(35f)) {
                    val cy = (top + bottom) / 2f
                    if (cy >= 0f && cy <= height) {
                        tickPaint.alpha = 70
                        canvas.drawLine(rulerLeft + dp(2f), cy, rulerRight - dp(2f), cy, tickPaint)
                        tickPaint.alpha = 255
                    }
                }
            }
        }

        // 3. 刻度线 + 时间文字
        drawTicks(canvas)

        // 4. 报警点高亮（加长高亮刻度线 + 警报圆点）
        drawAlarms(canvas)

        // 5. 中轴线
        drawCenterAxis(canvas)
    }

    private fun drawTicks(canvas: Canvas) {
        // 遍历真实时间刻度，跳过落在被压缩空白段内的刻度，避免压缩后刻度堆叠叠叠在一起
        var sec = 0

        while (sec <= MAX_SEC) {
            val y = secToY(sec)
            if (y > height - paddingBottom) break

            val block = blockOf(sec)
            // 被压缩的空白段内部不画任何刻度（保留段首尾边界的时间）
            val isCompressedGap = block != null && !block.isSegment && block.virtualHeight < dp(35f)
            val isBoundary = block != null && (sec == block.startSec || sec == block.endSec)

            if (y >= paddingTop && (!isCompressedGap || isBoundary)) {
                val minute = (sec / 60) % 60
                val isHour = minute == 0
                val isHalf = minute == 30

                val len = when {
                    isHour -> dp(9f)
                    isHalf -> dp(6f)
                    else -> dp(3f)
                }
                tickPaint.strokeWidth = if (isHour) dp(1.5f) else dp(1f)
                tickPaint.alpha = if (isHour) 255 else if (isHalf) 180 else 110

                canvas.drawLine(rulerLeft - len, y, rulerLeft, y, tickPaint)

                if (isHour) {
                    tickTextPaint.alpha = 220
                    tickTextPaint.textSize = dp(11f)
                    val label = String.format(Locale.getDefault(), "%02d:00", (sec / 3600) % 24)
                    canvas.drawText(
                        label,
                        rulerLeft - dp(9f) - tickTextPaint.measureText(label),
                        y + tickTextPaint.textSize / 3f,
                        tickTextPaint
                    )
                }
            }
            sec += TICK_STEP_MIN * 60
        }
        tickPaint.alpha = 255
        tickTextPaint.alpha = 255
    }

    /** 绘制报警事件刻度：加长刻度线与彩色警报圆点 */
    private fun drawAlarms(canvas: Canvas) {
        if (alarms.isEmpty()) return

        val motionColor = ContextCompat.getColor(context, R.color.colorAlarmMotion)
        val peopleColor = ContextCompat.getColor(context, R.color.colorAlarmPeople)
        val defaultColor = ContextCompat.getColor(context, R.color.colorError)

        for (alarm in alarms) {
            val y = secToY(alarm.sec)
            if (y < paddingTop || y > height - paddingBottom) continue

            val rawType = alarm.type ?: ""
            val color = when {
                rawType.contains("Motion", ignoreCase = true) || rawType.contains("Mobile", ignoreCase = true) -> motionColor
                rawType.contains("Intrusion", ignoreCase = true) || rawType.contains("Crowd", ignoreCase = true) || rawType.contains("Tripwire", ignoreCase = true) -> peopleColor
                else -> defaultColor
            }

            alarmDotPaint.color = color

            // 1. 在时间尺刻度左侧绘制加粗、加长的高亮报警刻度线
            val alarmTickLen = dp(13f)
            tickPaint.color = color
            tickPaint.strokeWidth = dp(2f)
            tickPaint.alpha = 255
            canvas.drawLine(rulerLeft - alarmTickLen, y, rulerLeft, y, tickPaint)

            // 2. 刻度线左端绘制报警红点/标记圆点
            val dotRadius = dp(3.5f)
            canvas.drawCircle(rulerLeft - alarmTickLen - dotRadius - dp(1f), y, dotRadius, alarmDotPaint)
        }
    }

    /** 找到秒对应的时间区块 */
    private fun blockOf(sec: Int): TimeBlock? {
        if (timeBlocks.isEmpty()) return null
        return timeBlocks.find { sec >= it.startSec && sec <= it.endSec }
    }

    private fun drawCenterAxis(canvas: Canvas) {
        val cy = bandTop + bandHeightPx / 2f

        axisPaint.strokeWidth = dp(1.5f)
        axisPaint.alpha = 210
        canvas.drawLine(dp(2f), cy, rulerRight, cy, axisPaint)
        axisPaint.alpha = 255

        val arrowTipX = rulerLeft - dp(1f)
        val arrowW = dp(6f)
        val arrowH = dp(5f)
        val arrow = Path().apply {
            moveTo(arrowTipX - arrowW, cy - arrowH)
            lineTo(arrowTipX, cy)
            lineTo(arrowTipX - arrowW, cy + arrowH)
            close()
        }
        canvas.drawPath(arrow, axisArrowPaint)

        if (selectedSec < 0) return
        drawTimeCapsule(canvas, cy)
    }

    private fun drawTimeCapsule(canvas: Canvas, cy: Float) {
        val nearbyAlarm = alarms.find { kotlin.math.abs(it.sec - selectedSec) <= 15 }
        val timeStr = String.format(
            Locale.getDefault(), "%02d:%02d:%02d",
            (selectedSec / 3600) % 24, (selectedSec / 60) % 60, selectedSec % 60
        )
        val label = if (nearbyAlarm != null) {
            "$timeStr ${nearbyAlarm.description ?: "报警"}"
        } else {
            timeStr
        }

        val padH = dp(5f)
        val padV = dp(3f)

        val availableLeft = paddingLeft + dp(1f)
        val availableRight = rulerLeft - dp(2f)
        val maxWidth = (availableRight - availableLeft).coerceAtLeast(dp(24f))

        axisTextPaint.textSize = dp(11f)
        var textSize = axisTextPaint.textSize
        var textW = axisTextPaint.measureText(label)
        while (textW + padH * 2 > maxWidth && textSize > dp(8f)) {
            textSize -= dp(0.5f)
            axisTextPaint.textSize = textSize
            textW = axisTextPaint.measureText(label)
        }

        val capsuleW = (textW + padH * 2).coerceAtMost(maxWidth)
        val capsuleH = axisTextPaint.textSize + padV * 2

        val right = availableRight
        val left = right - capsuleW

        val bottom = cy - dp(7f)
        val top = bottom - capsuleH

        val clampedTop = top.coerceAtLeast(paddingTop + dp(1f))
        val rect = RectF(left, clampedTop, right, clampedTop + capsuleH)

        capsulePaint.alpha = 235
        canvas.drawRoundRect(rect, capsuleH / 2f, capsuleH / 2f, capsulePaint)

        axisTextPaint.textAlign = Paint.Align.CENTER
        canvas.drawText(
            label,
            rect.centerX(),
            rect.centerY() - (axisTextPaint.descent() + axisTextPaint.ascent()) / 2f,
            axisTextPaint
        )
    }

    private fun secAtCenter(): Int = yToSec(height / 2f).coerceIn(0, MAX_SEC)

    private fun isInSegment(sec: Int): Boolean =
        segments.any { sec in it.first..it.second }

    private fun updateSelection() {
        val sec = secAtCenter()
        if (sec != selectedSec) {
            selectedSec = sec
            onSelectionChanged?.invoke(sec, isInSegment(sec))
        }
        invalidate()
    }

    override fun onTouchEvent(event: MotionEvent): Boolean {
        if (segments.isEmpty()) return false

        if (velocityTracker == null) velocityTracker = VelocityTracker.obtain()
        velocityTracker?.addMovement(event)

        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                parent?.requestDisallowInterceptTouchEvent(true)
                scroller.forceFinished(true)
                lastTouchY = event.y
                dragging = true
                snapHandled = false
                flingPending = false
                ignoreExternalUntil = 0L
                confirmedScrollY = Float.NaN
                return true
            }

            MotionEvent.ACTION_MOVE -> {
                val dy = event.y - lastTouchY
                if (!dragging && kotlin.math.abs(dy) > touchSlop) dragging = true
                if (dragging && dy != 0f) {
                    lastTouchY = event.y
                    scrollBy(-dy)
                }
                return true
            }

            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                parent?.requestDisallowInterceptTouchEvent(false)
                dragging = false

                if (event.actionMasked == MotionEvent.ACTION_UP) {
                    velocityTracker?.computeCurrentVelocity(1000)
                    val vy = velocityTracker?.yVelocity ?: 0f
                    flingPending = false
                    snapHandled = false
                    if (kotlin.math.abs(vy) > dp(MIN_FLING_VELOCITY_DP)) {
                        flingPending = true
                        scroller.fling(
                            0, scrollY.toInt(), 0, -vy.toInt(),
                            0, 0, minScroll.toInt(), maxScroll.toInt()
                        )
                        invalidate()
                    } else {
                        settleAndConfirm()
                    }
                }
                velocityTracker?.recycle()
                velocityTracker = null
                return true
            }
        }
        return super.onTouchEvent(event)
    }

    private fun scrollBy(dy: Float) {
        scrollY = (scrollY + dy).coerceIn(minScroll, maxScroll)
        updateSelection()
    }

    private var flingPending = false
    private var snapHandled = false

    override fun computeScroll() {
        if (scroller.computeScrollOffset()) {
            scrollY = scroller.currY.toFloat().coerceIn(minScroll, maxScroll)
            updateSelection()
            invalidate()
            return
        }
        if (flingPending) {
            flingPending = false
            settleAndConfirm()
        }
    }

    private fun settleAndConfirm() {
        if (snapHandled) return
        snapHandled = true

        confirmedScrollY = scrollY
        ignoreExternalUntil = System.currentTimeMillis() + EXTERNAL_IGNORE_MS

        val sec = secAtCenter()
        if (isInSegment(sec) || segments.isEmpty()) {
            onSeek?.invoke(sec)
            return
        }

        val target = segments.minByOrNull { (start, end) ->
            when {
                sec < start -> start - sec
                sec > end -> sec - end
                else -> 0
            }
        } ?: return

        val targetSec = when {
            sec < target.first -> target.first
            sec > target.second -> target.second
            else -> sec
        }

        val targetScrollY = (secToVirtualY(targetSec) - height / 2f)
            .coerceIn(minScroll, maxScroll)
        val delta = (targetScrollY - scrollY).toInt()

        if (kotlin.math.abs(delta) < 1) {
            onSeek?.invoke(targetSec)
            return
        }

        scroller.startScroll(0, scrollY.toInt(), 0, delta, SNAP_DURATION_MS)
        invalidate()
        onSeek?.invoke(targetSec)
    }

    private var ignoreExternalUntil = 0L

    fun followPlayback(sec: Int) {
        if (dragging) return
        if (System.currentTimeMillis() < ignoreExternalUntil) return

        val clamped = sec.coerceIn(0, MAX_SEC)
        val targetScrollY = (secToVirtualY(clamped) - height / 2f)
            .coerceIn(minScroll, maxScroll)

        scrollY = targetScrollY
        updateSelection()
        invalidate()
    }

    private var confirmedScrollY = Float.NaN

    fun scrollToSec(sec: Int) {
        if (dragging) return
        val clamped = sec.coerceIn(0, MAX_SEC)
        val targetScrollY = (secToVirtualY(clamped) - height / 2f)
            .coerceIn(minScroll, maxScroll)

        if (!confirmedScrollY.isNaN() &&
            kotlin.math.abs(targetScrollY - confirmedScrollY) < pxPerMinute / 60f
        ) {
            return
        }

        confirmedScrollY = Float.NaN
        scrollY = targetScrollY
        updateSelection()
        invalidate()
    }

    private fun dp(value: Float): Float = value * resources.displayMetrics.density

    companion object {
        const val MAX_SEC = 24 * 3600
        private const val MINUTES_PER_DAY = 24 * 60
        private const val PX_PER_MINUTE_DP = 2.2f
        private const val TICK_STEP_MIN = 15
        private const val RULER_RIGHT_MARGIN_DP = 8f
        private const val SNAP_DURATION_MS = 320
        private const val EXTERNAL_IGNORE_MS = 1200L
        private const val MIN_FLING_VELOCITY_DP = 200f
        private const val MERGE_GAP_SEC = 5
    }
}
