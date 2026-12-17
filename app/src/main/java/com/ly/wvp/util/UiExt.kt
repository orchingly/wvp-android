package com.ly.wvp.util

import android.content.Context
import android.view.View
import android.view.inputmethod.InputMethodManager
import androidx.annotation.StringRes
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.fragment.app.Fragment
import com.google.android.material.snackbar.Snackbar
import com.ly.wvp.R
import com.ly.wvp.data.api.WvpException

/** 显示短 Snackbar（替代原 shortToast） */
fun View.snack(message: CharSequence) {
    Snackbar.make(this, message, Snackbar.LENGTH_SHORT).show()
}

fun View.snack(@StringRes resId: Int) = snack(context.getString(resId))

/** 显示操作型 Snackbar */
fun View.snackAction(message: CharSequence, actionLabel: CharSequence, action: () -> Unit) {
    Snackbar.make(this, message, Snackbar.LENGTH_LONG).setAction(actionLabel) { action() }.show()
}

fun View.isVisible(visible: Boolean) {
    visibility = if (visible) View.VISIBLE else View.GONE
}

fun View.hideKeyboard() {
    val imm = context.getSystemService(Context.INPUT_METHOD_SERVICE) as? InputMethodManager
    imm?.hideSoftInputFromWindow(windowToken, 0)
}

/**
 * 渐显 / 渐隐一个 View。
 *
 * 显隐切换时取消正在进行的动画并立即置终态，
 * 避免快速来回切换（如连续刷新）导致动画队列堆积。
 *
 * @param show true 渐显并可见；false 渐隐后隐藏
 */
fun View.fadeTo(show: Boolean, duration: Long = 180L) {
    animate().cancel()
    if (show) {
        if (visibility != View.VISIBLE) {
            alpha = 0f
            visibility = View.VISIBLE
        }
        animate().alpha(1f).setDuration(duration).start()
    } else {
        if (visibility != View.VISIBLE) return
        animate().alpha(0f).setDuration(duration)
            .withEndAction {
                // 动画期间可能又被要求显示，此时不要隐藏
                if (alpha == 0f) visibility = View.INVISIBLE
            }
            .start()
    }
}

// -------------------------------------------------------------------------
// Insets
//
// 说明：为支持重复调用（例如旋转屏幕后重新应用），基准 padding 会记录在
// View 的 tag 上，只在首次调用时采集。否则每次调用都会在"当前 padding"
// 基础上再叠加一次 insets，导致内边距不断累加、内容被挤出可视区。
// -------------------------------------------------------------------------

private const val TAG_BASE_PADDING_TOP = 0x7f0f0001
private const val TAG_BASE_PADDING_BOTTOM = 0x7f0f0002

private fun View.baseTopPadding(): Int {
    @Suppress("UNCHECKED_CAST")
    val cached = getTag(TAG_BASE_PADDING_TOP) as? Int
    if (cached != null) return cached
    val base = paddingTop
    setTag(TAG_BASE_PADDING_TOP, base)
    return base
}

private fun View.baseBottomPadding(): Int {
    @Suppress("UNCHECKED_CAST")
    val cached = getTag(TAG_BASE_PADDING_BOTTOM) as? Int
    if (cached != null) return cached
    val base = paddingBottom
    setTag(TAG_BASE_PADDING_BOTTOM, base)
    return base
}

/**
 * 为顶部容器应用状态栏高度内边距。
 *
 * 幂等：可安全重复调用（旋转屏幕或切回全屏后重新应用不会累加）。
 */
fun View.applyStatusBarPadding(topExtra: Int = 0) {
    val baseTop = baseTopPadding()
    ViewCompat.setOnApplyWindowInsetsListener(this) { v, insets ->
        val bars = insets.getInsets(WindowInsetsCompat.Type.systemBars())
        v.setPadding(
            v.paddingLeft,
            baseTop + bars.top + topExtra,
            v.paddingRight,
            v.paddingBottom
        )
        insets
    }
    ViewCompat.requestApplyInsets(this)
}

/**
 * 为底部容器应用导航栏高度内边距。
 *
 * 幂等：可安全重复调用。
 */
fun View.applyNavigationBarPadding(bottomExtra: Int = 0) {
    val baseBottom = baseBottomPadding()
    ViewCompat.setOnApplyWindowInsetsListener(this) { v, insets ->
        val bars = insets.getInsets(WindowInsetsCompat.Type.systemBars())
        v.setPadding(
            v.paddingLeft,
            v.paddingTop,
            v.paddingRight,
            baseBottom + bars.bottom + bottomExtra
        )
        insets
    }
    ViewCompat.requestApplyInsets(this)
}

/**
 * 同时为容器应用状态栏（顶部）与导航栏（底部）内边距。
 *
 * 幂等：可安全重复调用。
 */
fun View.applySystemBarPadding() {
    val baseTop = baseTopPadding()
    val baseBottom = baseBottomPadding()
    ViewCompat.setOnApplyWindowInsetsListener(this) { v, insets ->
        val bars = insets.getInsets(WindowInsetsCompat.Type.systemBars())
        v.setPadding(
            v.paddingLeft,
            baseTop + bars.top,
            v.paddingRight,
            baseBottom + bars.bottom
        )
        insets
    }
    ViewCompat.requestApplyInsets(this)
}

/**
 * 把 [WvpException] 翻译为用户可读文案。
 *
 * 网络异常分级：
 *  - 无网络 / 连接被拒     -> err_no_network / err_server_unreachable
 *  - 超时                 -> err_timeout
 *  - 鉴权失败             -> err_unauthorized
 *  - 业务错误             -> 服务端 msg 原文
 */
fun WvpException.userMessage(context: Context): String = when (kind) {
    WvpException.KIND_NO_NETWORK -> context.getString(R.string.err_server_unreachable)
    WvpException.KIND_TIMEOUT -> context.getString(R.string.err_timeout)
    WvpException.KIND_UNAUTHORIZED -> context.getString(R.string.err_unauthorized)
    WvpException.KIND_PARSE -> context.getString(R.string.err_unknown)
    else -> message.ifBlank { context.getString(R.string.err_unknown) }
}

fun Throwable.userMessage(context: Context): String = when (this) {
    is WvpException -> userMessage(context)
    else -> context.getString(R.string.err_unknown)
}

/** Fragment 内便捷取出根 View 用于 Snackbar */
val Fragment.rootView: View? get() = view?.rootView

/**
 * 绑定「按住执行、松开停止」的触摸行为。
 *
 * 云台方向盘与变倍按钮都是这个交互：按下发移动指令，抬起/取消发停止指令。
 * 统一到这里，避免两处重复写 actionMasked 判断。
 *
 * @param onStart 按下时执行（发移动指令）
 * @param onStop 抬起/取消时执行（发停止指令）
 */
fun View.setOnHoldTouchListener(onStart: () -> Unit, onStop: () -> Unit) {
    setOnTouchListener { v, event ->
        when (event.actionMasked) {
            android.view.MotionEvent.ACTION_DOWN -> {
                v.isPressed = true
                onStart()
                true
            }
            android.view.MotionEvent.ACTION_UP,
            android.view.MotionEvent.ACTION_CANCEL -> {
                v.isPressed = false
                onStop()
                true
            }
            else -> false
        }
    }
}
