package com.ly.wvp.widget

import android.content.Context
import android.util.AttributeSet
import android.view.LayoutInflater
import android.view.View
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import androidx.annotation.DrawableRes
import androidx.annotation.StringRes
import com.google.android.material.button.MaterialButton
import com.ly.wvp.R

/**
 * 统一的四态容器：加载 / 空 / 错误 / 内容。
 *
 * 用法（在布局中包裹内容）：
 * ```
 * <com.ly.wvp.widget.StateLayout ...>
 *     <androidx.recyclerview.widget.RecyclerView ... />
 * </com.ly.wvp.widget.StateLayout>
 * ```
 *
 * 代码中调用 [showLoading]、[showEmpty]、[showError]、[showContent] 切换状态。
 */
class StateLayout @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
    defStyleAttr: Int = 0
) : FrameLayout(context, attrs, defStyleAttr) {

    private val contentContainer: FrameLayout
    private val loadingView: LinearLayout
    private val loadingText: TextView
    private val emptyView: LinearLayout
    private val emptyText: TextView
    private val emptyIcon: ImageView
    private val errorView: LinearLayout
    private val errorText: TextView
    private val retryButton: MaterialButton

    init {
        LayoutInflater.from(context).inflate(R.layout.view_state_layout, this, true)
        contentContainer = findViewById(R.id.state_content)
        loadingView = findViewById(R.id.state_loading)
        loadingText = findViewById(R.id.state_loading_text)
        emptyView = findViewById(R.id.state_empty)
        emptyText = findViewById(R.id.state_empty_text)
        emptyIcon = findViewById(R.id.state_empty_icon)
        errorView = findViewById(R.id.state_error)
        errorText = findViewById(R.id.state_error_text)
        retryButton = findViewById(R.id.state_error_retry)
        showContent()
    }

    /**
     * 把外部声明的子 View 移入内容容器。
     * StateLayout 自身只承载状态视图，业务内容统一放入 contentContainer。
     */
    override fun onFinishInflate() {
        super.onFinishInflate()
        val children = ArrayList<View>(childCount)
        for (i in 0 until childCount) {
            val child = getChildAt(i)
            if (child !== contentContainer && child !== loadingView &&
                child !== emptyView && child !== errorView
            ) {
                children.add(child)
            }
        }
        children.forEach { child ->
            removeView(child)
            contentContainer.addView(child)
        }
    }

    fun showContent() {
        contentContainer.visibility = VISIBLE
        loadingView.visibility = GONE
        emptyView.visibility = GONE
        errorView.visibility = GONE
    }

    fun showLoading(message: CharSequence? = null) {
        contentContainer.visibility = GONE
        emptyView.visibility = GONE
        errorView.visibility = GONE
        loadingView.visibility = VISIBLE
        loadingText.text = message ?: context.getString(R.string.common_loading)
    }

    fun showEmpty(
        message: CharSequence? = null,
        @DrawableRes iconRes: Int = R.drawable.ic_empty_device
    ) {
        contentContainer.visibility = GONE
        loadingView.visibility = GONE
        errorView.visibility = GONE
        emptyView.visibility = VISIBLE
        emptyText.text = message ?: context.getString(R.string.common_empty)
        emptyIcon.setImageResource(iconRes)
    }

    fun showError(
        message: CharSequence? = null,
        @StringRes retryLabel: Int = R.string.common_retry,
        onRetry: (() -> Unit)? = null
    ) {
        contentContainer.visibility = GONE
        loadingView.visibility = GONE
        emptyView.visibility = GONE
        errorView.visibility = VISIBLE
        errorText.text = message ?: context.getString(R.string.err_unknown)
        retryButton.setText(retryLabel)
        retryButton.visibility = if (onRetry != null) VISIBLE else GONE
        retryButton.setOnClickListener { onRetry?.invoke() }
    }

    fun contentView(): FrameLayout = contentContainer
}
