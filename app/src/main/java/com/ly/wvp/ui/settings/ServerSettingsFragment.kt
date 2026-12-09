package com.ly.wvp.ui.settings

import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import androidx.core.view.isVisible
import androidx.fragment.app.Fragment
import androidx.lifecycle.lifecycleScope
import androidx.navigation.fragment.findNavController
import com.google.android.material.snackbar.Snackbar
import com.ly.wvp.R
import com.ly.wvp.auth.TokenSession
import com.ly.wvp.data.api.WvpApi
import com.ly.wvp.data.api.WvpException
import com.ly.wvp.data.storage.DataStorage
import com.ly.wvp.data.storage.SettingsConfig
import com.ly.wvp.databinding.FragmentServerSettingsBinding
import com.ly.wvp.util.applyStatusBarPadding
import com.ly.wvp.util.applyNavigationBarPadding
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * 服务器配置页：地址 / 端口 / HTTPS 开关 + 连通性测试。
 */
class ServerSettingsFragment : Fragment() {

    private var _binding: FragmentServerSettingsBinding? = null
    private val binding get() = _binding!!

    private lateinit var storage: DataStorage

    override fun onCreateView(
        inflater: LayoutInflater,
        container: ViewGroup?,
        savedInstanceState: Bundle?
    ): View {
        _binding = FragmentServerSettingsBinding.inflate(inflater, container, false)
        return binding.root
    }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)
        storage = DataStorage.getInstance(requireContext())

        // Edge-to-Edge：顶栏避让状态栏，内容区避让导航栏
        binding.toolbar.applyStatusBarPadding()
        binding.root.applyNavigationBarPadding()

        binding.toolbar.setNavigationOnClickListener { findNavController().navigateUp() }

        restore()
        binding.btnSave.setOnClickListener { save() }
        binding.btnTest.setOnClickListener { testConnection() }
    }

    private fun restore() {
        val config = storage.getConfig()
        if (config.ip.isNotEmpty()) binding.etHost.setText(config.ip)
        binding.etPort.setText(if (config.port > 0) config.port.toString() else DEFAULT_PORT.toString())
        binding.switchHttps.isChecked = config.enableTls
    }

    private fun readInput(): SettingsConfig? {
        val host = binding.etHost.text?.toString()?.trim().orEmpty()
        val portText = binding.etPort.text?.toString()?.trim().orEmpty()

        if (host.isBlank()) {
            binding.tilHost.error = getString(R.string.server_err_host_empty)
            return null
        }
        binding.tilHost.error = null

        val port = portText.toIntOrNull()
        if (port == null || port !in 1..65535) {
            binding.tilPort.error = getString(R.string.server_err_port_invalid)
            return null
        }
        binding.tilPort.error = null

        val saved = storage.getConfig()
        return SettingsConfig(
            ip = host,
            port = port,
            enableTls = binding.switchHttps.isChecked,
            rememberPasswd = saved.rememberPasswd,
            passwd = saved.passwd,
            user = saved.user,
            sessionToken = saved.sessionToken
        )
    }

    private fun save() {
        val config = readInput() ?: return
        // 地址变更后旧 token 可能失效，这里不清空 token，由启动页/请求层校验失效后清除
        val ok = storage.saveConfig(config)
        if (ok) {
            Snackbar.make(binding.root, R.string.common_save, Snackbar.LENGTH_SHORT).show()
            findNavController().navigateUp()
        } else {
            Snackbar.make(binding.root, R.string.err_unknown, Snackbar.LENGTH_SHORT).show()
        }
    }

    /**
     * 连通性测试：直接请求在线流媒体节点列表。
     *
     * 该接口需要鉴权，因此可同时验证「网络可达」与「token 有效」。
     * 若返回鉴权失败，说明网络通畅但凭证失效，也视为连接成功。
     */
    private fun testConnection() {
        val config = readInput() ?: return
        binding.pbTest.isVisible = true
        binding.btnTest.isEnabled = false

        lifecycleScope.launch {
            val result = withContext(Dispatchers.IO) {
                runCatching {
                    // 临时使用待测试配置
                    val api = WvpApi { config }
                    api.onlineMediaServers()
                }
            }
            binding.pbTest.isVisible = false
            binding.btnTest.isEnabled = true

            result.onSuccess {
                Snackbar.make(binding.root, R.string.server_test_ok, Snackbar.LENGTH_SHORT).show()
            }.onFailure { throwable ->
                val message = if (throwable is WvpException && throwable.kind == WvpException.KIND_UNAUTHORIZED) {
                    getString(R.string.server_test_ok)
                } else {
                    getString(R.string.server_test_fail)
                }
                Snackbar.make(binding.root, message, Snackbar.LENGTH_LONG).show()
            }
        }
    }

    override fun onDestroyView() {
        super.onDestroyView()
        _binding = null
    }

    companion object {
        private const val DEFAULT_PORT = 18080
    }
}
