package com.ly.wvp.device.play

import android.content.pm.ActivityInfo
import android.os.Bundle
import android.util.Log
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.LinearLayout
import android.widget.Toast
import androidx.activity.OnBackPressedCallback
import androidx.core.view.isVisible
import androidx.core.view.updateLayoutParams
import androidx.fragment.app.Fragment
import androidx.fragment.app.viewModels
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import androidx.navigation.fragment.findNavController
import com.ly.wvp.R
import com.ly.wvp.databinding.FragmentPlayerBinding
import com.ly.wvp.device.channel.ChannelListFragment
import com.ly.wvp.device.record.CloudRecordFragment
import com.ly.wvp.util.applyNavigationBarPadding
import com.ly.wvp.util.applyStatusBarPadding
import com.ly.wvp.util.setOnHoldTouchListener
import com.shuyu.gsyvideoplayer.GSYVideoManager
import com.shuyu.gsyvideoplayer.builder.GSYVideoOptionBuilder
import com.shuyu.gsyvideoplayer.listener.GSYSampleCallBack
import kotlinx.coroutines.launch

/**
 * 实时播放页。
 *
 * 布局结构（竖屏）：
 * ```
 * MaterialToolbar          ← 页面唯一返回入口
 * 播放器（16:9）
 * 操作栏（截图/云台/录像/全屏）
 * 云台面板
 * ```
 *
 * 全屏时：
 *  - 隐藏 Toolbar / 操作栏 / 云台面板
 *  - 播放器铺满屏幕
 *  - 顶部浮层显示「返回 + 标题 + 退出全屏」
 *
 * 生命周期约束：
 *  - onStop 时 stop()，释放服务端 SIP 会话与 RTP 端口（红线 R1）
 *  - onDestroyView 兜底调用（stop 幂等）
 */
class PlayerFragment : Fragment() {

    private var _binding: FragmentPlayerBinding? = null
    private val binding get() = _binding!!

    private val viewModel: PlayerViewModel by viewModels()

    private var deviceId: String = ""
    private var channelId: String = ""
    private var channelName: String = ""

    private var isFullscreen = false

    /**
     * 竖屏下播放器的可用宽度。
     *
     * 退出全屏时屏幕可能尚未完成旋转，displayMetrics 仍是横屏值，
     * 因此优先使用进入全屏前记录的宽度。
     */
    private var playerWidthHint = 0

    override fun onCreateView(
        inflater: LayoutInflater,
        container: ViewGroup?,
        savedInstanceState: Bundle?
    ): View {
        _binding = FragmentPlayerBinding.inflate(inflater, container, false)
        return binding.root
    }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)

        val args = requireArguments()
        deviceId = args.getString(ChannelListFragment.ARG_PLAY_DEVICE_ID).orEmpty()
        channelId = args.getString(ChannelListFragment.ARG_PLAY_CHANNEL_ID).orEmpty()
        channelName = args.getString(ChannelListFragment.ARG_PLAY_CHANNEL_NAME).orEmpty()
        val channelKey = args.getInt(ChannelListFragment.ARG_PLAY_CHANNEL_KEY, 0)

        binding.toolbar.applyStatusBarPadding()
        binding.actionBar.applyNavigationBarPadding()

        viewModel.bind(deviceId, channelId, channelKey)

        setupToolbar()
        setupPlayer()
        setupActions()
        setupBackHandling()
        observeState()

        // 初始按 16:9 设置播放器高度
        applyPortraitPlayerSize()

        viewModel.start()
    }

    /**
     * 竖屏下播放器尺寸：宽度铺满，高度按 16:9 计算。
     *
     * 不能用 wrap_content，因为 GSY 内部 surface 是 match_parent，
     * 会把父容器撑满整屏，导致下方操作栏被挤出可视区。
     *
     * 宽度以当前视图实际宽度（或屏幕较短边）为准：
     * 旋转刚完成时 resources.displayMetrics 可能还是旋转前的值，
     * 直接用它会导致竖屏下播放器高度算错。
     */
    private fun applyPortraitPlayerSize() {
        val metrics = resources.displayMetrics
        val width = if (playerWidthHint > 0) {
            playerWidthHint
        } else {
            minOf(metrics.widthPixels, metrics.heightPixels)
        }
        binding.playerContainer.updateLayoutParams<LinearLayout.LayoutParams> {
            height = width * 9 / 16
            weight = 0f
        }
        binding.playerContainer.requestLayout()
    }

    private fun setupToolbar() {
        binding.toolbar.title = channelName.ifBlank { getString(R.string.play_title) }
        binding.toolbar.setNavigationOnClickListener { handleBack() }
        binding.tvTitle.text = channelName.ifBlank { getString(R.string.play_title) }
    }

    private fun setupPlayer() {
        val player = binding.player
        // 直播不响应手势，避免误触
        player.setIsTouchWiget(false)
        player.setShowFullAnimation(false)
        // 关闭内置全屏按钮（页面有自己的全屏入口）
        player.setHideKey(false)
    }

    /**
     * 统一返回处理：
     *  - 全屏中 → 退出全屏
     *  - 非全屏 → 交给 Navigation 返回上一页
     */
    private fun setupBackHandling() {
        requireActivity().onBackPressedDispatcher.addCallback(
            viewLifecycleOwner,
            object : OnBackPressedCallback(true) {
                override fun handleOnBackPressed() {
                    handleBack()
                }
            }
        )
        binding.btnBack.setOnClickListener { handleBack() }
        binding.btnExitFullscreen.setOnClickListener { exitFullscreen() }
    }

    private fun handleBack() {
        if (isFullscreen) {
            exitFullscreen()
        } else {
            findNavController().navigateUp()
        }
    }

    private fun setupActions() {
        binding.actionSnapshot.setOnClickListener {
            viewModel.snapshot { bytes ->
                if (_binding == null) return@snapshot
                Toast.makeText(
                    requireContext(),
                    if (bytes != null) R.string.play_snapshot_saved else R.string.play_snapshot_failed,
                    Toast.LENGTH_SHORT
                ).show()
            }
        }

        binding.actionPtz.setOnClickListener { togglePtzPanel() }

        binding.actionRecord.setOnClickListener {
            findNavController().navigate(
                R.id.action_player_to_cloud_record,
                Bundle().apply {
                    putString(CloudRecordFragment.ARG_DEVICE_ID, deviceId)
                    putString(CloudRecordFragment.ARG_CHANNEL_ID, channelId)
                    putString(CloudRecordFragment.ARG_CHANNEL_NAME, channelName)
                }
            )
        }

        binding.actionFullscreen.setOnClickListener { enterFullscreen() }

        binding.btnRetry.setOnClickListener {
            binding.overlayError.isVisible = false
            viewModel.start()
        }

        binding.ptzPad.onDirection = { command, _ ->
            viewModel.ptz(command, PTZ_SPEED)
        }

        // 变倍：按下发 zoomin/zoomout，抬起/取消发 stop（与方向盘一致）
        setupPtzZoomButton(binding.btnZoomIn, "zoomin")
        setupPtzZoomButton(binding.btnZoomOut, "zoomout")
    }

    private fun setupPtzZoomButton(view: View, command: String) {
        view.setOnHoldTouchListener(
            onStart = { viewModel.ptz(command, PTZ_SPEED) },
            onStop = { viewModel.ptz("stop", PTZ_SPEED) }
        )
    }

    private fun togglePtzPanel() {
        binding.ptzPanel.isVisible = !binding.ptzPanel.isVisible
    }

    // ---------------------------------------------------------------------
    // 全屏
    // ---------------------------------------------------------------------

    private fun enterFullscreen() {
        if (isFullscreen) return
        // 记录竖屏时的真实宽度，供退出全屏恢复使用
        if (binding.playerContainer.width > 0) {
            playerWidthHint = binding.playerContainer.width
        }
        isFullscreen = true

        // 1. 隐藏页面级 UI，显示播放器顶部浮层
        binding.toolbar.isVisible = false
        binding.actionBar.isVisible = false
        binding.ptzPanel.isVisible = false
        binding.layerTop.isVisible = true

        // 2. 播放器铺满（移除 16:9 的高度约束）
        binding.playerContainer.updateLayoutParams<LinearLayout.LayoutParams> {
            height = LinearLayout.LayoutParams.MATCH_PARENT
            weight = 1f
        }
        binding.root.requestLayout()

        // 3. 旋转到横屏
        requireActivity().requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE

        // 4. 隐藏状态栏，进入沉浸式
        setSystemBarsVisible(false)
    }

    private fun exitFullscreen() {
        if (!isFullscreen) return
        isFullscreen = false

        // 1. 明确回到竖屏（用 UNSPECIFIED 会跟随传感器，手机横拿时不回竖屏）
        requireActivity().requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_PORTRAIT

        // 2. 恢复系统栏
        setSystemBarsVisible(true)

        // 3. 恢复页面 UI
        binding.toolbar.isVisible = true
        binding.actionBar.isVisible = true
        binding.layerTop.isVisible = false

        // 4. 播放器恢复 16:9（以旋转后的宽度为准）
        binding.playerContainer.post {
            if (_binding == null) return@post
            applyPortraitPlayerSize()
            binding.toolbar.applyStatusBarPadding()
            binding.actionBar.applyNavigationBarPadding()
        }
    }

    private fun setSystemBarsVisible(visible: Boolean) {
        val window = requireActivity().window
        val controller = androidx.core.view.WindowCompat.getInsetsController(window, window.decorView)
        if (visible) {
            controller.show(androidx.core.view.WindowInsetsCompat.Type.systemBars())
        } else {
            controller.hide(androidx.core.view.WindowInsetsCompat.Type.systemBars())
        }
    }

    // ---------------------------------------------------------------------
    // 播放
    // ---------------------------------------------------------------------

    private fun observeState() {
        viewLifecycleOwner.lifecycleScope.launch {
            viewLifecycleOwner.repeatOnLifecycle(Lifecycle.State.STARTED) {
                viewModel.uiState.collect { state ->
                    binding.overlayLoading.isVisible = state.loading

                    if (state.error != null) {
                        binding.overlayError.isVisible = true
                        binding.tvError.text = state.error
                        viewModel.consumeError()
                    } else {
                        binding.overlayError.isVisible = false
                    }

                    state.playUrl?.let { url ->
                        Log.d(TAG, "playing url=$url protocol=${state.protocol}")
                        startPlayback(url)
                    }
                }
            }
        }
    }

    private fun startPlayback(url: String) {
        val player = binding.player
        GSYVideoOptionBuilder()
            .setUrl(url)
            .setCacheWithPlay(false)
            .setIsTouchWiget(false)
            .setRotateWithSystem(false) // 全屏由本页面控制，避免与 GSY 内部旋转冲突
            .setVideoTitle(channelName)
            .setVideoAllCallBack(object : GSYSampleCallBack() {
                override fun onPlayError(url: String?, vararg objects: Any?) {
                    super.onPlayError(url, *objects)
                    if (_binding == null) return
                    binding.overlayError.isVisible = true
                    binding.tvError.text = getString(R.string.play_failed)
                }
            })
            .build(player)
        player.startPlayLogic()
    }

    override fun onConfigurationChanged(newConfig: android.content.res.Configuration) {
        super.onConfigurationChanged(newConfig)
        // Manifest 声明了 configChanges，Activity 不会重建，
        // 因此需手动根据当前全屏状态重新计算播放器尺寸。
        if (!isFullscreen) {
            applyPortraitPlayerSize()
        }
    }

    override fun onPause() {
        super.onPause()
        binding.player.onVideoPause()
    }

    override fun onResume() {
        super.onResume()
        binding.player.onVideoResume()
    }

    override fun onStop() {
        super.onStop()
        binding.player.onVideoPause()
        GSYVideoManager.releaseAllVideos()
        viewModel.stop()
    }

    override fun onDestroyView() {
        // 恢复竖屏，避免影响其他页面
        requireActivity().requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED
        setSystemBarsVisible(true)
        // 兜底：stop 幂等
        viewModel.stop()
        binding.player.release()
        super.onDestroyView()
        _binding = null
    }

    companion object {
        private const val TAG = "PlayerFragment"

        /** 云台速度档位，服务端取值范围 1~100 */
        private const val PTZ_SPEED = 60
    }
}
