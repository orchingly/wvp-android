package com.ly.wvp.record.play;

import android.content.Context;
import android.graphics.Point;
import android.util.AttributeSet;
import android.view.MotionEvent;
import android.view.Surface;
import android.view.View;
import android.view.ViewGroup;
import android.view.Window;
import android.widget.SeekBar;

import com.ly.wvp.R;
import com.ly.wvp.widget.progress.SectionBean;
import com.ly.wvp.widget.progress.SubsectionSeekBar;
import com.shuyu.gsyvideoplayer.utils.CommonUtil;
import com.shuyu.gsyvideoplayer.utils.Debuger;
import com.shuyu.gsyvideoplayer.utils.GSYVideoType;
import com.shuyu.gsyvideoplayer.video.StandardGSYVideoPlayer;
import com.shuyu.gsyvideoplayer.video.base.GSYBaseVideoPlayer;

import java.util.ArrayList;
import java.util.List;


public class SampleCoverVideo extends StandardGSYVideoPlayer {


    private SubsectionSeekBar eventSegmentBar;

    private ArrayList<SectionBean> eventSegments = new ArrayList<>();

    private int eventsMax = 0;

    public SampleCoverVideo(Context context, Boolean fullFlag) {
        super(context, fullFlag);
    }

    public SampleCoverVideo(Context context) {
        super(context);
    }

    public SampleCoverVideo(Context context, AttributeSet attrs) {
        super(context, attrs);
    }

    @Override
    protected void init(Context context) {
        super.init(context);
//        mCoverImage = (ImageView) findViewById(R.id.thumbImage);

        if (mThumbImageViewLayout != null &&
                (mCurrentState == -1 || mCurrentState == CURRENT_STATE_NORMAL || mCurrentState == CURRENT_STATE_ERROR)) {
            mThumbImageViewLayout.setVisibility(VISIBLE);
        }
        eventSegmentBar = findViewById(R.id.record_event_action_progress);
    }

    @Override
    public int getLayoutId() {
        return R.layout.video_layout_cover;
    }

    public void updateProgressBarSeg(List<SectionBean> segList, int max){
        eventsMax = max;
        eventSegments.clear();
        eventSegments.addAll(segList);
        eventSegmentBar.setMax(eventsMax);
        eventSegmentBar.setSectionBeans(eventSegments);
    }

    public void refreshEventProgressBar(){
        eventSegmentBar.setMax(eventsMax);
        eventSegmentBar.setSectionBeans(eventSegments);
    }

//    public void loadCoverImage(String url, int res) {
//        mCoverOriginUrl = url;
//        mDefaultRes = res;
////        Glide.with(getContext().getApplicationContext())
////                .setDefaultRequestOptions(
////                        new RequestOptions()
////                                .frame(1000000)
////                                .centerCrop()
////                                .error(res)
////                                .placeholder(res))
////                .load(url)
////                .into(mCoverImage);
//    }

//    public void loadCoverImageBy(int id, int res) {
//        mCoverOriginId = id;
//        mDefaultRes = res;
////        mCoverImage.setImageResource(id);
//    }

    @Override
    public GSYBaseVideoPlayer startWindowFullscreen(Context context, boolean actionBar, boolean statusBar) {
        return super.startWindowFullscreen(context, actionBar, statusBar);
    }


    @Override
    public GSYBaseVideoPlayer showSmallVideo(Point size, boolean actionBar, boolean statusBar) {
        //下面这里替换成你自己的强制转化
        SampleCoverVideo sampleCoverVideo = (SampleCoverVideo) super.showSmallVideo(size, actionBar, statusBar);
        sampleCoverVideo.mStartButton.setVisibility(GONE);
        sampleCoverVideo.mStartButton = null;
        return sampleCoverVideo;
    }

    @Override
    protected void cloneParams(GSYBaseVideoPlayer from, GSYBaseVideoPlayer to) {
        super.cloneParams(from, to);
        SampleCoverVideo sf = (SampleCoverVideo) from;
        SampleCoverVideo st = (SampleCoverVideo) to;
        st.mShowFullAnimation = sf.mShowFullAnimation;
        st.eventsMax = sf.eventsMax;
        st.eventSegments = sf.eventSegments;
    }


    /**
     * 退出window层播放全屏效果
     */
    @SuppressWarnings("ResourceType")
    @Override
    protected void clearFullscreenLayout() {
        if (!mFullAnimEnd) {
            return;
        }
        mIfCurrentIsFullscreen = false;
        int delay = 0;
        // ------- ！！！如果不需要旋转屏幕，可以不调用！！！-------
        // 不需要屏幕旋转，还需要设置 setNeedOrientationUtils(false)
        if (mOrientationUtils != null) {
            delay = mOrientationUtils.backToProtVideo();
            mOrientationUtils.setEnable(false);
            if (mOrientationUtils != null) {
                mOrientationUtils.releaseListener();
                mOrientationUtils = null;
            }
        }

        if (!mShowFullAnimation) {
            delay = 0;
        }

        final ViewGroup vp = (CommonUtil.scanForActivity(getContext())).findViewById(Window.ID_ANDROID_CONTENT);
        final View oldF = vp.findViewById(getFullId());
        if (oldF != null) {
            //此处fix bug#265，推出全屏的时候，虚拟按键问题
            SampleCoverVideo gsyVideoPlayer = (SampleCoverVideo) oldF;
            gsyVideoPlayer.mIfCurrentIsFullscreen = false;
        }

        if (delay == 0) {
            backToNormal();
        } else {
            postDelayed(this::backToNormal, delay);
        }

    }


    /******************* 下方两个重载方法，在播放开始前不屏蔽封面，不需要可屏蔽 ********************/
    @Override
    public void onSurfaceUpdated(Surface surface) {
        super.onSurfaceUpdated(surface);
        if (mThumbImageViewLayout != null && mThumbImageViewLayout.getVisibility() == VISIBLE) {
            mThumbImageViewLayout.setVisibility(INVISIBLE);
        }
    }

    @Override
    protected void setViewShowState(View view, int visibility) {
        if (view == mThumbImageViewLayout && visibility != VISIBLE) {
            return;
        }
        super.setViewShowState(view, visibility);
    }

    @Override
    public void onSurfaceAvailable(Surface surface) {
        super.onSurfaceAvailable(surface);
        if (GSYVideoType.getRenderType() != GSYVideoType.TEXTURE) {
            if (mThumbImageViewLayout != null && mThumbImageViewLayout.getVisibility() == VISIBLE) {
                mThumbImageViewLayout.setVisibility(INVISIBLE);
            }
        }
    }

    /******************* 下方重载方法，在播放开始不显示底部进度和按键，不需要可屏蔽 ********************/

    protected boolean byStartedClick;

    @Override
    protected void onClickUiToggle(MotionEvent e) {
        if (mIfCurrentIsFullscreen && mLockCurScreen && mNeedLockFull) {
            setViewShowState(mLockScreen, VISIBLE);
            return;
        }
        byStartedClick = true;
        super.onClickUiToggle(e);

    }

    @Override
    protected void changeUiToNormal() {
        super.changeUiToNormal();
        byStartedClick = false;
    }

    @Override
    protected void changeUiToPreparingShow() {
        super.changeUiToPreparingShow();
        Debuger.printfLog("Sample changeUiToPreparingShow");
        setViewShowState(mBottomContainer, INVISIBLE);
        setViewShowState(mStartButton, INVISIBLE);
    }

    @Override
    protected void changeUiToPlayingBufferingShow() {
        super.changeUiToPlayingBufferingShow();
        Debuger.printfLog("Sample changeUiToPlayingBufferingShow");
        if (!byStartedClick) {
            setViewShowState(mBottomContainer, INVISIBLE);
            setViewShowState(mStartButton, INVISIBLE);
        }
    }

    @Override
    protected void changeUiToPlayingShow() {
        super.changeUiToPlayingShow();
        Debuger.printfLog("Sample changeUiToPlayingShow");
        if (!byStartedClick) {
            setViewShowState(mBottomContainer, INVISIBLE);
            setViewShowState(mStartButton, INVISIBLE);
        }
    }

    @Override
    public void startAfterPrepared() {
        super.startAfterPrepared();
        Debuger.printfLog("Sample startAfterPrepared");
        setViewShowState(mBottomContainer, INVISIBLE);
        setViewShowState(mStartButton, INVISIBLE);
        setViewShowState(mBottomProgressBar, VISIBLE);
    }

    @Override
    public void onStartTrackingTouch(SeekBar seekBar) {
        byStartedClick = true;
        super.onStartTrackingTouch(seekBar);
    }

    /**
     * 拖动进度条松手后的回调。
     *
     * 默认实现是本地 seekTo，云端录像（mp4 实时转码流）不支持本地 seek，
     * 因此外部可通过 [seekHandler] 接管，改由服务端通知 ZLM 跳转。
     *
     * @return true 表示已由外部处理，不再走本地 seekTo
     */
    public interface SeekHandler {
        boolean onSeekRequested(long positionMs, long durationMs);
    }

    private SeekHandler seekHandler;

    public void setSeekHandler(SeekHandler handler) {
        this.seekHandler = handler;
    }

    @Override
    public void onStopTrackingTouch(SeekBar seekBar) {
        long duration = getDuration();
        long position = duration * seekBar.getProgress() / 100;
        android.util.Log.d("SampleCoverVideo",
                "onStopTrackingTouch progress=" + seekBar.getProgress()
                        + " max=" + seekBar.getMax()
                        + " duration=" + duration
                        + " position=" + position
                        + " hasHandler=" + (seekHandler != null));
        if (seekHandler != null) {
            if (seekHandler.onSeekRequested(position, duration)) {
                // 外部已处理，用目标位置当作新的进度基准，避免定时器把指针拉回 0
                applyVirtualPosition(position);
                return;
            }
        }
        super.onStopTrackingTouch(seekBar);
    }

    /**
     * 结束拖动状态，恢复 GSY 的进度定时器。
     *
     * GSY 在拖动开始时会置 mHadSeekTouch = true，
     * 而 setTextAndProgress() 一旦看到它就直接 return，
     * 导致进度条与时间文本永久停更（默认是靠 super.onStopTrackingTouch 里的
     * seekTo 回调来复位的，我们接管后不会走那条路径）。
     * 因此这里在放手的时机自己复位。
     */
    private void resumeProgressUpdates() {
        mHadSeekTouch = false;
        mTouchingProgressBar = false;
    }

    // =====================================================================
    // 云端录像进度基准
    //
    // 云端录像通过 loadRecord 返回的是 mp4 实时流（*.live.mp4），
    // 播放器会把它当直播：拿到的 duration 只是当前缓冲长度（如 2s），
    // getCurrentPosition() 也总是从 0 开始，与录制文件的真实进度无关。
    //
    // 因此这里允许外部指定：
    //   1. 真实时长（服务端 timeLen），覆盖 getDuration()
    //   2. 真实进度（服务端 seek 位置 + 墙钟推算），覆盖 getCurrentPosition()
    // 这样 GSY 内部所有进度条 / 时间文本都会按真实值展示，
    // 不需要再去逐个干预内部控件。
    // =====================================================================

    /** 外部指定的时长（毫秒），<= 0 表示使用播放器实测值 */
    private long overrideDuration = 0L;

    /** 外部指定的进度基准（毫秒），< 0 表示使用播放器实测值 */
    private long virtualPosition = -1L;

    /** virtualPosition 被设定的墙钟时间，用于往后推算实时进度 */
    private long virtualPositionBaseAt = 0L;

    /** 时钟暂停的时间点，0 表示当前在走。用于把暂停期间的时间从进度中扣除 */
    private long clockPausedAt = 0L;

    @Override
    public void onVideoPause() {
        // 暂停前先结算：把已播放时长固化进 virtualPosition，并冻结时钟
        if (virtualPosition >= 0L && clockPausedAt == 0L) {
            long now = System.currentTimeMillis();
            long played = now - virtualPositionBaseAt;
            if (played > 0L) {
                virtualPosition += played;
            }
            virtualPositionBaseAt = now;
            clockPausedAt = now;
            // 立即重绘一次，让 UI 立刻停在冻结值上
            refreshProgressUi();
        }
        super.onVideoPause();
    }

    @Override
    public void onVideoResume() {
        super.onVideoResume();
        // 恢复播放：基准对齐到现在，暂停时长不计入
        if (virtualPosition >= 0L && clockPausedAt > 0L) {
            clockPausedAt = 0L;
            virtualPositionBaseAt = System.currentTimeMillis();
        }
    }

    /** 设置外部指定时长；传 0 恢复使用播放器实测值 */
    public void setOverrideDuration(long durationMs) {
        this.overrideDuration = durationMs;
    }

    /**
     * 设置进度基准位点（毫秒，相对本段开始）。
     *
     * 调用后，[getCurrentPositionWhenPlaying] 返回「该位点 + 设定后经过的墙钟时间」，
     * 从而与 ZLM 在流内跳转后的真实播放进度保持一致。
     */
    public void applyVirtualPosition(long positionMs) {
        long now = System.currentTimeMillis();
        this.virtualPosition = Math.max(0L, positionMs);
        this.virtualPositionBaseAt = now;
        // 若此刻并未在播放（暂停/缓冲/未就绪），先把时钟停在当下，
        // 等真正播放后才开始累加。
        this.clockPausedAt = isClockRunning() ? 0L : now;
        // 关键：必须解除 GSY 的拖动屏蔽，否则 setTextAndProgress() 会直接 return，
        // 进度条与当前时间文本从此不再刷新。
        resumeProgressUpdates();
        refreshProgressUi();
        // 兜底：若 onPrepared 时期定时器没跑起来（如切换片段重建），主动拉一次
        startProgressTimer();
    }

    /** 恢复为播放器实测进度 */
    public void clearVirtualPosition() {
        this.virtualPosition = -1L;
        this.virtualPositionBaseAt = 0L;
        resumeProgressUpdates();
    }

    // =====================================================================
    // 虚拟播放时钟
    //
    // 虚拟基准只在「真正播放中」时累加时间。暂停、缓冲、播完都应停住，
    // 否则会出现「视频画面停了、进度条还在走」的错误表现。
    // =====================================================================

    /** 是否处于可累加时间的状态：正在播放，且未处于缓冲或播完 */
    private boolean isClockRunning() {
        int state = getCurrentState();
        return state == CURRENT_STATE_PLAYING;
    }

    /**
     * 把虚拟时钟推进到当前时刻，并在暂停时把已走过的时长固化下来。
     *
     * 关键：暂停时必须把「已经播放的时长」累加进 [virtualPosition] 并重置基准，
     * 仅记录一个 clockPausedAt 是不够的——否则 elapsed 仍按 now - base 计算，
     * 进度条会继续往前走。
     */
    private void syncVirtualClock() {
        if (virtualPosition < 0L) {
            return;
        }

        long now = System.currentTimeMillis();

        if (isClockRunning()) {
            if (clockPausedAt > 0L) {
                // 从暂停恢复：跳过暂停期间，基准对齐到现在
                clockPausedAt = 0L;
                virtualPositionBaseAt = now;
            }
        } else {
            if (clockPausedAt == 0L) {
                // 刚刚进入暂停：把「基准→现在」这段真实播放时长固化进 virtualPosition
                long played = now - virtualPositionBaseAt;
                if (played > 0L) {
                    virtualPosition += played;
                }
                virtualPositionBaseAt = now;
                clockPausedAt = now;
            } else {
                // 持续暂停中：基准跟着走，elapsed 恒为 0，进度自然冻结
                virtualPositionBaseAt = now;
            }
        }
    }

    /** 按当前进度立即刷新一次进度条与时间文本 */
    private void refreshProgressUi() {
        if (mProgressBar == null) return;
        long duration = getDuration();
        long position = getCurrentPositionWhenPlaying();
        long progress = position * 100 / (duration == 0 ? 1 : duration);
        mProgressBar.setProgress((int) progress);
        if (mBottomProgressBar != null) {
            mBottomProgressBar.setProgress((int) progress);
        }
        if (mTotalTimeTextView != null) {
            mTotalTimeTextView.setText(CommonUtil.stringForTime(duration));
        }
        if (mCurrentTimeTextView != null) {
            mCurrentTimeTextView.setText(CommonUtil.stringForTime(position));
        }
    }

    @Override
    public long getDuration() {
        if (overrideDuration > 0) {
            return overrideDuration;
        }
        return super.getDuration();
    }

    @Override
    public long getCurrentPositionWhenPlaying() {
        if (virtualPosition >= 0L) {
            // 先扣除暂停期间的时间，再推算当前进度
            syncVirtualClock();
            long elapsed = System.currentTimeMillis() - virtualPositionBaseAt;
            long position = virtualPosition + elapsed;
            long duration = getDuration();
            return duration > 0 ? Math.min(position, duration) : position;
        }
        return super.getCurrentPositionWhenPlaying();
    }
}
