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
 *  - **线性映射**：整天 0..86400 秒均匀铺开，不做任何空白压缩。
 *    好处是刻度绝对均匀、两段录像之间的空白也如实反映，
 *    用户看到的就是真实的时间密度。
 *  - **直角**：所有录像段、轨道一律直角（矩形），不用圆角。
 *  - **连续**：录像段首尾相接时看起来就是一条连续的高亮带，中间不插任何占位。
 *
 * ## 中轴线即选中时刻
 *
 * 视图中央有一条固定的中轴线（[bandTop]..[bandBottom]），
 * 内容在其下方流动，中轴线上指向的时刻就是「当前选中时刻」。
 *
 * ## 吸附
 *
 * 松手后若中轴线落在没有任何录像的时段，会平滑滚动到最近的一段录像内，
 * 保证选中时刻永远有内容可播。
 */
class RecordTimeWallView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
    defStyleAttr: Int = 0
) : View(context, attrs, defStyleAttr) {

    // ---------------------------------------------------------------------
    // 数据
    // ---------------------------------------------------------------------

    /** 录像段（当天 0 点起的秒），按开始时间升序 */
    private var segments: List<Pair<Int, Int>> = emptyList()

    /** 当前选中时刻（当天 0 点起的秒），-1 表示当天无录像 */
    var selectedSec: Int = -1
        private set

    /**
     * 选中时刻变化回调（拖动/惯性/吸附过程中高频触发，用于实时显示时间）。
     *
     * @param sec 选中的秒数，-1 表示无录像
     * @param inSegment 是否落在录像段内
     */
    var onSelectionChanged: ((sec: Int, inSegment: Boolean) -> Unit)? = null

    /** 吸附完成后确认选择，用于触发播放跳转 */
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
    /** 录像段填充（直角矩形） */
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
    /** 时间胶囊底色（主题色实心，保证文字可读） */
    private val capsulePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = ContextCompat.getColor(context, R.color.colorPrimary)
    }
    /** 时间胶囊文字：白色，居中于胶囊内 */
    private val axisTextPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = ContextCompat.getColor(context, R.color.colorOnPrimary)
        textAlign = Paint.Align.CENTER
        isFakeBoldText = true
    }

    /** 时间尺本体宽度 */
    private val rulerWidthPx = dp(10f)
    /** 中轴线（选择带）高度 */
    private val bandHeightPx = dp(40f)

    private var rulerLeft = 0f
    private var rulerRight = 0f
    private var bandTop = 0f
    private var bandBottom = 0f

    /** 内容滚动偏移：中轴线对应的内容坐标 = scrollY + height/2 */
    private var scrollY = 0f

    /** 每分钟占用的像素（线性映射，整天均匀） */
    private var pxPerMinute = 0f

    private val contentHeight: Float
        get() = pxPerMinute * MINUTES_PER_DAY

    /**
     * 滚动下限（最小 scrollY）。
     *
     * 中轴线在视图中央（height/2），要让 00:00 落在中轴线上，
     * 内容必须向上偏移 height/2（即 scrollY = -height/2），
     * 因此下限不能是 0，否则永远滑不到 0 点。
     */
    private val minScroll: Float
        get() = -height / 2f

    /**
     * 滚动上限（最大 scrollY）。
     *
     * 同理，要让 24:00 落在中轴线上，contentHeight 的末尾需对齐到视图中心。
     */
    private val maxScroll: Float
        get() = (contentHeight - height / 2f).coerceAtLeast(minScroll)

    // 触摸与惯性
    private val scroller = OverScroller(context)
    private var lastTouchY = 0f
    private val touchSlop = ViewConfiguration.get(context).scaledTouchSlop
    private var dragging = false
    private var velocityTracker: VelocityTracker? = null

    init {
        tickTextPaint.textSize = dp(11f)
        // 时间墙只有 76dp 宽，HH:mm:ss 需 11sp 才能放下
        axisTextPaint.textSize = dp(11f)
    }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        super.onSizeChanged(w, h, oldw, oldh)
        // 尺子靠右侧：左侧完整留给中轴线的时间文字，两者不重叠
        rulerRight = w - paddingRight - dp(RULER_RIGHT_MARGIN_DP)
        rulerLeft = rulerRight - rulerWidthPx
        bandTop = h / 2f - bandHeightPx / 2f
        bandBottom = h / 2f + bandHeightPx / 2f
        recomputeScale()
        scrollY = scrollY.coerceIn(minScroll, maxScroll)
        updateSelection()
    }

    /**
     * 计算线性比例尺。
     *
     * 采用 [PX_PER_MINUTE_DP] 作为基础密度，保证整天约 1 分钟 = 2.2dp，
     * 24h 的内容总高约 3168dp，用户从 0 点到 24 点需要滑过约 10 屏 —— 可接受。
     */
    private fun recomputeScale() {
        pxPerMinute = resources.displayMetrics.density * PX_PER_MINUTE_DP
    }

    // ---------------------------------------------------------------------
    // 数据入口
    // ---------------------------------------------------------------------

    /**
     * 设置当天的录像段。
     *
     * 相邻段之间如果只隔很短的时间（如 1 秒，源于分段文件的时间戳取整），
     * 会合并成一段，从而渲染为一条连续色带，而不是一堆碎片。
     *
     * @param segments 每段为 [startSec, endSec]，单位为当天 0 点起的秒数
     */
    fun setSegments(segments: List<Pair<Int, Int>>) {
        this.segments = mergeAdjacent(segments.sortedBy { it.first })
        // 数据变更后修正滚动范围（高度/内容未变时也会扫一遍，代价极低）
        scrollY = scrollY.coerceIn(minScroll, maxScroll)
        android.util.Log.d(
            "TimeWall",
            "setSegments n=${this.segments.size} h=$height min=$minScroll max=$maxScroll scrollY=$scrollY"
                + " first=${this.segments.firstOrNull()} last=${this.segments.lastOrNull()}"
        )
        updateSelection()
        invalidate()
    }

    /** 合并起始时间相距小于 [MERGE_GAP_SEC] 的相邻段 */
    private fun mergeAdjacent(sorted: List<Pair<Int, Int>>): List<Pair<Int, Int>> {
        if (sorted.isEmpty()) return emptyList()
        val merged = ArrayList<Pair<Int, Int>>(sorted.size)
        var curStart = sorted[0].first
        var curEnd = sorted[0].second

        for (i in 1 until sorted.size) {
            val (start, end) = sorted[i]
            if (start - curEnd <= MERGE_GAP_SEC) {
                // 间隔极小，视为同一段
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

        // 1. 时间尺底轨（直角矩形）
        canvas.drawRect(
            rulerLeft, paddingTop.toFloat(),
            rulerRight, height - paddingBottom.toFloat(),
            rulerPaint
        )

        // 2. 录像段（直角矩形，首尾相接即为连续色带）
        for ((startSec, endSec) in segments) {
            val top = secToY(startSec)
            val bottom = secToY(endSec)
            if (bottom < 0f || top > height) continue
            canvas.drawRect(
                rulerLeft,
                top.coerceAtLeast(0f),
                rulerRight,
                bottom.coerceAtMost(height.toFloat()),
                segmentPaint
            )
        }

        // 3. 刻度线 + 时间文字（整点 / 半点 / 15 分）
        drawTicks(canvas)

        // 4. 中轴线
        drawCenterAxis(canvas)
    }

    /** 内容秒 -> 屏幕 y */
    private fun secToY(sec: Int): Float = sec / 60f * pxPerMinute - scrollY

    /** 屏幕 y -> 内容秒（可能超出 0..86400，由调用方裁剪） */
    private fun yToSec(y: Float): Int = ((y + scrollY) / pxPerMinute * 60f).toInt()

    /**
     * 刻度：每 15 分钟一条。整点最长，半点次之，15/45 分最短。
     * 由于是线性映射，刻度间距恒定均匀。
     */
    private fun drawTicks(canvas: Canvas) {
        val firstSec = ((scrollY / pxPerMinute) * 60).toInt() / (TICK_STEP_MIN * 60) * (TICK_STEP_MIN * 60)
        var sec = firstSec.coerceAtLeast(0)

        while (sec <= MAX_SEC) {
            val y = secToY(sec)
            if (y < paddingTop) {
                sec += TICK_STEP_MIN * 60
                continue
            }
            if (y > height - paddingBottom) break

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

            // 刻度线画在尺子左侧，朝外伸出（右侧没有空间，且会与时间文字重叠）
            canvas.drawLine(rulerLeft - len, y, rulerLeft, y, tickPaint)

            // 只在整点标文字，放在刻度线左侧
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
            sec += TICK_STEP_MIN * 60
        }
        tickPaint.alpha = 255
        tickTextPaint.alpha = 255
    }

    /**
     * 中轴线：居中的横向指示线 + 指向尺子的箭头 + 上方的时间胶囊。
     *
     * 布局（纵向）：
     *
     *     ┌──────────┐
     *     │ 07:23:45 │  ← 时间胶囊，悬浮在中线上方
     *     └────┬─────┘
     *     ─────►──▓▓▓   ← 中轴线 + 箭头 + 尺子
     *
     * 时间胶囊放在中线**上方**，不再与指示线/刻度文字重叠。
     * 胶囊使用主题色实心背景，保证在深浅两种主题下都可读。
     */
    private fun drawCenterAxis(canvas: Canvas) {
        val cy = bandTop + bandHeightPx / 2f

        // 1. 横向指示线：横穿整个控件（到尺子右边缘）
        axisPaint.strokeWidth = dp(1.5f)
        axisPaint.alpha = 210
        canvas.drawLine(dp(2f), cy, rulerRight, cy, axisPaint)
        axisPaint.alpha = 255

        // 2. 箭头：紧贴在尺子左侧，尖端指向尺子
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

        // 3. 时间胶囊：横向居中，悬浮在中线上方
        drawTimeCapsule(canvas, cy)
    }

    /**
     * 绘制时间胶囊：圆角矩形底 + 主题色文字，位于中轴线上方。
     */
    private fun drawTimeCapsule(canvas: Canvas, cy: Float) {
        val label = String.format(
            Locale.getDefault(), "%02d:%02d:%02d",
            (selectedSec / 3600) % 24, (selectedSec / 60) % 60, selectedSec % 60
        )

        val padH = dp(5f)
        val padV = dp(3f)

        // 可用宽度：从 paddingLeft 到尺子左侧
        val availableLeft = paddingLeft + dp(1f)
        val availableRight = rulerLeft - dp(2f)
        val maxWidth = (availableRight - availableLeft).coerceAtLeast(dp(24f))

        // 字号自适应：文字 + 内边距放不下时逐步缩小，避免溢出胶囊。
        // 每帧从基准字号重新算，避免上帧缩小的结果累积。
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

        // 右边缘停在尺子左侧（rulerLeft），绝不盖到尺子与刻度上
        val right = availableRight
        val left = right - capsuleW

        val bottom = cy - dp(7f)
        val top = bottom - capsuleH

        // 避免胶囊超出控件顶部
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

    // ---------------------------------------------------------------------
    // 选中计算
    // ---------------------------------------------------------------------

    /** 中轴线对应的秒（已裁剪到 0..86400） */
    private fun secAtCenter(): Int = yToSec(height / 2f).coerceIn(0, MAX_SEC)

    private fun isInSegment(sec: Int): Boolean =
        segments.any { sec in it.first..it.second }

    /** 更新选中状态并回调（仅在选中时刻真正变化时回调，避免无谓刷新） */
    private fun updateSelection() {
        val sec = secAtCenter()
        if (sec != selectedSec) {
            selectedSec = sec
            onSelectionChanged?.invoke(sec, isInSegment(sec))
        }
        invalidate()
    }

    // ---------------------------------------------------------------------
    // 触摸
    // ---------------------------------------------------------------------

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
                // 新一次用户操作：允许重新吸附一次，并立即恢复对外部回写的响应
                snapHandled = false
                flingPending = false
                ignoreExternalUntil = 0L
                // 上一轮确认的位置作废，本次拖动需要自由定位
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
                    // 用户操作结束后的这一次落点才是「需要确认」的，先解锁
                    flingPending = false
                    snapHandled = false
                    if (kotlin.math.abs(vy) > dp(MIN_FLING_VELOCITY_DP)) {
                        // 有惯性：等惯性结束后再检查是否需要吸附
                        flingPending = true
                        scroller.fling(
                            0, scrollY.toInt(), 0, -vy.toInt(),
                            0, 0, minScroll.toInt(), maxScroll.toInt()
                        )
                        invalidate()
                    } else {
                        // 无惯性：直接检查并吸附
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

    /**
     * 惯性滚动尚未结束。
     *
     * 只有真正由用户发起的 fling 才置 true，吸附动画不置位，
     * 避免把吸附动画当成「惯性结束」而反复触发吸附。
     */
    private var flingPending = false

    /**
     * 本次用户操作是否已处理过吸附。
     *
     * 它只在用户按下（ACTION_DOWN）或松手时才重置，
     * 外部通过 [scrollToSec] 驱动的滚动**不会**重置它，
     * 否则会出现「吸附 → onSeek → 回写进度 → scrollToSec → 再次吸附」的回弹循环。
     */
    private var snapHandled = false

    override fun computeScroll() {
        if (scroller.computeScrollOffset()) {
            scrollY = scroller.currY.toFloat().coerceIn(minScroll, maxScroll)
            updateSelection()
            invalidate()
            return
        }
        // 惯性自然结束的那一帧，才检查是否需要吸附
        if (flingPending) {
            flingPending = false
            settleAndConfirm()
        }
    }

    /**
     * 落点确认：如果中轴线落在无录像的空白区，平滑吸附到最近的一段；
     * 否则直接确认当前时刻。
     *
     * 每个用户操作只会执行一次（由 [snapHandled] 保证），避免回弹。
     */
    private fun settleAndConfirm() {
        if (snapHandled) return
        snapHandled = true

        // 落点已由用户确定：记住精确的 scrollY，后续外部回写若指向同一时刻就不动，
        // 避免「整秒截断 → 回写 → 位置微调」造成的回弹跳动。
        confirmedScrollY = scrollY
        ignoreExternalUntil = System.currentTimeMillis() + EXTERNAL_IGNORE_MS

        val sec = secAtCenter()
        if (isInSegment(sec) || segments.isEmpty()) {
            onSeek?.invoke(sec)
            return
        }

        // 找到距离当前时刻最近的段边界（前或后，取更近的）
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

        val targetScrollY = (targetSec / 60f * pxPerMinute - height / 2f)
            .coerceIn(minScroll, maxScroll)
        val delta = (targetScrollY - scrollY).toInt()

        if (kotlin.math.abs(delta) < 1) {
            onSeek?.invoke(targetSec)
            return
        }

        // 吸附动画：不置 flingPending，所以 computeScroll 不会再次触发 settle
        scroller.startScroll(0, scrollY.toInt(), 0, delta, SNAP_DURATION_MS)
        invalidate()
        onSeek?.invoke(targetSec)
    }

    // ---------------------------------------------------------------------
    // 外部定位
    // ---------------------------------------------------------------------

    /**
     * 用户刚完成一次选择后，在该时间戳之前忽略外部（播放进度）的反向回写。
     *
     * 原因：[settleAndConfirm] 里 _secAtCenter() 是整数秒（截断取整），
     * 而用户实际落点是带小数的。若把截断后的整秒再回写到滚动位置，
     * 中轴线会被“归零”到整秒点，视觉上就是“突然上下跳一下”。
     */
    private var ignoreExternalUntil = 0L

    /**
     * 把某个时刻滚到中轴线上（播放进度跟随用）。
     *
     * 注意：**不重置 [snapHandled]**。这是外部驱动的被动滚动，
     * 若在此重置，会导致「吸附 → onSeek → 进度回写 → scrollToSec
     * → 标志被清 → 再次吸附」的无限回弹。
     */
    /**
     * 播放进度跟随（由外部定时器调用，约 200ms 一次）。
     *
     * 与 [scrollToSec] 的区别：本方法**不拒绝微小位移**。
     * 时间尺精度是 2.2dp/分钟，1 秒仅 0.13dp，任何「太小就不动」的阈值
     * 都会导致刻度彻底不动。
     */
    fun followPlayback(sec: Int) {
        if (dragging) return                     // 用户拖动优先
        if (System.currentTimeMillis() < ignoreExternalUntil) return

        val clamped = sec.coerceIn(0, MAX_SEC)
        val targetScrollY = (clamped / 60f * pxPerMinute - height / 2f)
            .coerceIn(minScroll, maxScroll)

        // 用 sub-pixel 精度累积，避免小步长被取整丢弃
        scrollY = targetScrollY
        updateSelection()
        invalidate()
    }

    /**
     * 用户刚确认的精确滚动位置（带小数的 scrollY）。
     *
     * [settleAndConfirm] 会把当时的 scrollY 存在这里；若外部回写请求的时刻
     * 与它对应同一整秒，则保持不动，避免因整秒截断把位置“拉直”造成微跳。
     */
    private var confirmedScrollY = Float.NaN

    /**
     * 定位到某个非播放位置（如用户选择、切段）。
     */
    fun scrollToSec(sec: Int) {
        if (dragging) return
        val clamped = sec.coerceIn(0, MAX_SEC)
        val targetScrollY = (clamped / 60f * pxPerMinute - height / 2f)
            .coerceIn(minScroll, maxScroll)

        // 与刚确认的位置指向同一整秒：保持用户原始落点，不微调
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
        /** 一天的秒数 */
        const val MAX_SEC = 24 * 3600

        /** 一天的总分钟数 */
        private const val MINUTES_PER_DAY = 24 * 60

        /** 每分钟像素密度（dp）。整天 = 2.2dp * 1440 = 3168dp */
        private const val PX_PER_MINUTE_DP = 2.2f

        /** 刻度步长（分钟）：15 分钟一条，整点加长 */
        private const val TICK_STEP_MIN = 15

        /** 尺子到控件右边的距离（dp） */
        private const val RULER_RIGHT_MARGIN_DP = 8f

        /** 吸附动画时长（ms） */
        private const val SNAP_DURATION_MS = 320

        /**
         * 用户选择后忽略外部回写的时长（ms）。
         *
         * 播放进度每 500ms 回写一次，取 1200ms 可跳过至少两个回写周期，
         * 让用户落点稳定下来；超过这个窗口后恢复跟随播放进度。
         */
        private const val EXTERNAL_IGNORE_MS = 1200L

        /**
         * 跟随播放进度时的最小同步步长（像素）。
         *
         * 取 2dp 换算后的像素：小于这个距离时重绘无意义，
         * 超过则立即跟随，保证播放时中轴线持续平滑地向上走。
         */
        private const val SEC_SYNC_MIN_PX = 4f

        /** 触发惯性滚动的最小速度（dp/s） */
        private const val MIN_FLING_VELOCITY_DP = 200f

        /**
         * 相邻段间隔小于该值（秒）即合并为一段。
         *
         * 服务端分段文件的时间戳常有 1 秒取整误差（如 00:01:14 结束、
         * 00:01:15 开始），在时间尺上会形成无意义的碎缝，合并后才能表现为连续色带。
         */
        private const val MERGE_GAP_SEC = 5
    }
}
