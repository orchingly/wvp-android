package com.ly.wvp.device.play

import android.content.Context
import android.util.AttributeSet
import android.view.MotionEvent
import android.view.View
import com.ly.wvp.record.play.SampleCoverVideo

/**
 * 直播播放器。
 *
 * 在 [SampleCoverVideo] 基础上做了两件事：
 *
 *  1. 排除直播不需要的控件（底部进度条、开始按钮、总时长）
 *  2. **完全屏蔽 GSY 内置标题栏与返回按钮**
 *     —— 页面已使用 MaterialToolbar + 自绘浮层统一管理导航，
 *        若保留内置标题栏会出现"两层返回箭头"，且内置按钮不受本页面控制。
 */
open class LiveVideoPlayer : SampleCoverVideo {

    companion object {
        const val TAG = "LiveVideoPlayer"
    }

    constructor(context: Context?, fullFlag: Boolean?) : super(context, fullFlag)
    constructor(context: Context?) : super(context)
    constructor(context: Context?, attrs: AttributeSet?) : super(context, attrs)

    override fun init(context: Context?) {
        super.init(context)
        // 关闭内置标题栏容器（含返回按钮、标题文本），避免与页面 Toolbar 重复
        mTitleTextView?.visibility = View.GONE
        mBackButton?.visibility = View.GONE
    }

    /** 禁用双击 */
    override fun touchDoubleUp(e: MotionEvent?) = Unit

    /** 禁用左右快进（直播不允许拖动进度） */
    override fun touchSurfaceMove(deltaX: Float, deltaY: Float, y: Float) {
        if (mChangePosition) return
        super.touchSurfaceMove(deltaX, deltaY, y)
    }

    /***************** 下方重载：直播不显示进度与播放按钮 ********************/

    override fun changeUiToPreparingShow() {
        super.changeUiToPreparingShow()
        hideLiveCommonWidget()
    }

    override fun changeUiToPlayingBufferingShow() {
        super.changeUiToPlayingBufferingShow()
        hideLiveCommonWidget()
    }

    override fun changeUiToPlayingShow() {
        super.changeUiToPlayingShow()
        hideLiveCommonWidget()
    }

    override fun changeUiToNormal() {
        super.changeUiToNormal()
        hideLiveCommonWidget()
    }

    override fun startAfterPrepared() {
        super.startAfterPrepared()
        hideLiveCommonWidget()
    }

    override fun changeUiToCompleteClear() {
        super.changeUiToCompleteClear()
        hideLiveCommonWidget()
    }

    override fun hideAllWidget() {
        super.hideAllWidget()
        setViewShowState(mBottomProgressBar, INVISIBLE)
    }

    override fun changeUiToPlayingClear() {
        super.changeUiToPlayingClear()
        setViewShowState(mBottomProgressBar, INVISIBLE)
    }

    /**
     * 隐藏直播不需要的公共控件。
     *
     * 同时再次隐藏内置标题栏，防止 GSY 在状态切换时把它们重新显示出来。
     */
    private fun hideLiveCommonWidget() {
        setViewShowState(mProgressBar, INVISIBLE)
        setViewShowState(mBottomProgressBar, INVISIBLE)
        setViewShowState(mStartButton, INVISIBLE)
        setViewShowState(mTotalTimeTextView, INVISIBLE)
        mTitleTextView?.visibility = View.GONE
        mBackButton?.visibility = View.GONE
    }
}
