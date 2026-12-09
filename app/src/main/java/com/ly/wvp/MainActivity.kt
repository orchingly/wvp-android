package com.ly.wvp

import android.os.Bundle
import android.util.Log
import androidx.appcompat.app.AppCompatActivity
import androidx.core.view.WindowCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import androidx.navigation.NavOptions
import androidx.navigation.fragment.NavHostFragment
import com.ly.wvp.auth.TokenSession
import com.ly.wvp.data.api.SessionEvents
import com.ly.wvp.data.storage.DataStorage
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch

/**
 * 应用唯一 Activity，承载 Navigation 宿主。
 *
 * 额外职责：订阅 [SessionEvents.expired]，在 token 失效时把用户送回登录页。
 * 集中在这里处理，避免每个页面各自实现导致遗漏（例如停留在播放页时无法重新登录）。
 */
class MainActivity : AppCompatActivity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        // Edge-to-Edge：内容延伸到系统栏下方，由各页面通过 Insets 自行避让
        WindowCompat.setDecorFitsSystemWindows(window, false)
        setContentView(R.layout.activity_main)

        observeSessionExpiry()
    }

    private fun observeSessionExpiry() {
        lifecycleScope.launch {
            repeatOnLifecycle(Lifecycle.State.STARTED) {
                SessionEvents.expired.collect {
                    handleSessionExpired()
                }
            }
        }
    }

    /**
     * 处理会话失效：清空本地凭证并跳转登录页。
     *
     * 防重：当前已在登录页时什么都不做，避免用户正在输入密码被反复打断。
     */
    private fun handleSessionExpired() {
        val navController = (supportFragmentManager
            .findFragmentById(R.id.fragmentContainerView) as? NavHostFragment)
            ?.navController ?: return

        val currentDest = navController.currentDestination?.id
        Log.w(TAG, "handleSessionExpired: currentDest=$currentDest")
        if (currentDest == R.id.loginFragmentV2 || currentDest == R.id.launcherFragment) {
            // 已经在登录相关页面，只需确保 token 已清空
            TokenSession.setToken(TokenSession.EMPTY_TOKEN)
            return
        }

        // 清理内存与持久化凭证
        TokenSession.setToken(TokenSession.EMPTY_TOKEN)
        lifecycleScope.launch(Dispatchers.IO) {
            DataStorage.peek()?.updateToken(TokenSession.EMPTY_TOKEN)
        }

        // 清空返回栈回到登录页
        Log.w(TAG, "handleSessionExpired: navigate to login, popUpTo graph")
        val options = NavOptions.Builder()
            .setPopUpTo(navController.graph.id, true)
            .build()
        navController.navigate(R.id.loginFragmentV2, null, options)
    }

    companion object {
        private const val TAG = "MainActivity"
    }
}
