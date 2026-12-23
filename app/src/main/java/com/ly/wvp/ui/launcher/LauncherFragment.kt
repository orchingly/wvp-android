package com.ly.wvp.ui.launcher

import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import androidx.fragment.app.Fragment
import androidx.lifecycle.lifecycleScope
import androidx.navigation.NavOptions
import androidx.navigation.fragment.findNavController
import com.ly.wvp.R
import com.ly.wvp.auth.TokenSession
import com.ly.wvp.data.api.ApiProvider
import com.ly.wvp.data.api.SessionEvents
import com.ly.wvp.data.storage.DataStorage
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * 启动页：决定进入设备列表还是登录页。
 *
 * 判定逻辑：
 *  1. 未配置服务器地址          -> 登录页
 *  2. 无 token                 -> 登录页
 *  3. token 有效（userInfo 成功）-> 设备列表
 *  4. token 失效               -> 清空 token，登录页
 */
class LauncherFragment : Fragment() {

    override fun onCreateView(
        inflater: LayoutInflater,
        container: ViewGroup?,
        savedInstanceState: Bundle?
    ): View? = inflater.inflate(R.layout.fragment_launcher, container, false)

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)

        val storage = DataStorage.getInstance(requireContext())
        val config = storage.getConfig()

        lifecycleScope.launch {
            val hasSession = withContext(Dispatchers.IO) {
                if (config.ip.isBlank()) return@withContext false
                // 恢复持久化的 token 到内存单例
                if (config.sessionToken.isNotEmpty()) {
                    TokenSession.setToken(config.sessionToken)
                }
                if (TokenSession.getToken().isBlank()) return@withContext false
                runCatching { ApiProvider.api().currentUser() }.isSuccess
            }

            if (!hasSession) {
                TokenSession.setToken(TokenSession.EMPTY_TOKEN)
                val cleared = storage.getConfig().copy(sessionToken = "")
                withContext(Dispatchers.IO) { storage.saveConfig(cleared) }
            } else {
                // 会话有效，清除校验过程中可能产生的失效事件，
                // 避免 MainActivity 收到后与本次导航冲突。
                SessionEvents.reset()
            }

            val target = if (hasSession) R.id.allChannelListFragment else R.id.loginFragmentV2
            findNavController().navigate(target, null, navOptionsSingleTop())
        }
    }

    private fun navOptionsSingleTop() = NavOptions.Builder()
        .setPopUpTo(R.id.launcherFragment, true)
        .build()
}
