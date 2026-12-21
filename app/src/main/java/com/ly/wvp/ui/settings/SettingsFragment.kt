package com.ly.wvp.ui.settings

import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import androidx.fragment.app.Fragment
import androidx.lifecycle.lifecycleScope
import androidx.navigation.NavOptions
import androidx.navigation.fragment.findNavController
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.ly.wvp.MainActivity
import com.ly.wvp.R
import com.ly.wvp.auth.TokenSession
import com.ly.wvp.data.api.SessionEvents
import com.ly.wvp.data.storage.DataStorage
import com.ly.wvp.data.storage.SettingsConfig
import com.ly.wvp.databinding.FragmentSettingsBinding
import com.ly.wvp.util.applyNavigationBarPadding
import com.ly.wvp.util.applyStatusBarPadding
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch

/**
 * 设置页。
 *
 * 提供登录后的配置入口：
 *  - 服务器地址（可修改，保存后 token 依然保留，由请求层校验失效）
 *  - 当前登录账号
 *  - 退出登录
 */
class SettingsFragment : Fragment() {

    private var _binding: FragmentSettingsBinding? = null
    private val binding get() = _binding!!

    private lateinit var storage: DataStorage

    override fun onCreateView(
        inflater: LayoutInflater,
        container: ViewGroup?,
        savedInstanceState: Bundle?
    ): View {
        _binding = FragmentSettingsBinding.inflate(inflater, container, false)
        return binding.root
    }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)
        storage = DataStorage.getInstance(requireContext())

        binding.toolbar.applyStatusBarPadding()
        binding.root.applyNavigationBarPadding()

        binding.toolbar.setNavigationIcon(R.drawable.ic_menu)
        binding.toolbar.setNavigationOnClickListener {
            (requireActivity() as? MainActivity)?.openDrawer()
        }

        binding.itemServerAddress.setOnClickListener {
            findNavController().navigate(R.id.action_settings_to_server_settings)
        }

        binding.itemAccount.setOnClickListener {
            // 账号修改需要重新登录，这里直接引导退出
            confirmLogout()
        }

        binding.itemLogout.setOnClickListener { confirmLogout() }

        binding.tvVersion.text = readAppVersion()
    }

    /** 从 PackageManager 读取版本名，避免为取版本号而开启 buildConfig */
    private fun readAppVersion(): String = runCatching {
        val info = requireContext().packageManager
            .getPackageInfo(requireContext().packageName, 0)
        info.versionName.orEmpty()
    }.getOrDefault("")

    override fun onResume() {
        super.onResume()
        // 从服务器设置页返回后刷新展示
        renderConfig(storage.getConfig())
    }

    private fun renderConfig(config: SettingsConfig) {
        binding.tvServerAddress.text = if (config.ip.isBlank()) {
            getString(R.string.settings_server_address)
        } else {
            val scheme = if (config.enableTls) "https" else "http"
            val port = if (config.port > 0) config.port else 18080
            "$scheme://${config.ip}:$port"
        }
        binding.tvAccount.text = config.user.ifBlank { "—" }
    }

    private fun confirmLogout() {
        MaterialAlertDialogBuilder(requireContext())
            .setMessage(R.string.settings_logout_confirm)
            .setNegativeButton(R.string.common_cancel, null)
            .setPositiveButton(R.string.settings_logout) { _, _ -> performLogout() }
            .show()
    }

    /**
     * 退出登录：清空凭证并回到登录页，保留服务器地址与记住的账号便于再次登录。
     */
    private fun performLogout() {
        TokenSession.setToken(TokenSession.EMPTY_TOKEN)
        SessionEvents.reset()

        lifecycleScope.launch(Dispatchers.IO) {
            val saved = storage.getConfig()
            storage.saveConfig(
                saved.copy(
                    sessionToken = "",
                    // 未勾选记住密码时顺带清空密码
                    passwd = if (saved.rememberPasswd) saved.passwd else ""
                )
            )
        }

        val nav = findNavController()
        nav.navigate(
            R.id.loginFragmentV2,
            null,
            NavOptions.Builder()
                .setPopUpTo(nav.graph.id, true)
                .build()
        )
    }

    override fun onDestroyView() {
        super.onDestroyView()
        _binding = null
    }
}
