package com.ly.wvp.ui.login

import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import androidx.core.view.isVisible
import androidx.core.widget.doAfterTextChanged
import androidx.fragment.app.Fragment
import androidx.fragment.app.viewModels
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import androidx.navigation.fragment.findNavController
import com.google.android.material.snackbar.Snackbar
import com.ly.wvp.R
import com.ly.wvp.databinding.FragmentLoginV2Binding
import com.ly.wvp.data.storage.DataStorage
import com.ly.wvp.data.storage.SettingsConfig
import com.ly.wvp.util.hideKeyboard
import com.ly.wvp.util.applySystemBarPadding
import kotlinx.coroutines.launch

/**
 * 登录页（Material3）。
 */
class LoginFragmentV2 : Fragment() {

    private var _binding: FragmentLoginV2Binding? = null
    private val binding get() = _binding!!

    private val viewModel: LoginViewModelV2 by viewModels()

    private lateinit var storage: DataStorage

    override fun onCreateView(
        inflater: LayoutInflater,
        container: ViewGroup?,
        savedInstanceState: Bundle?
    ): View {
        _binding = FragmentLoginV2Binding.inflate(inflater, container, false)
        return binding.root
    }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)
        storage = DataStorage.getInstance(requireContext())
        viewModel.attach(storage)

        // Edge-to-Edge：内容避让系统栏
        binding.root.applySystemBarPadding()

        restoreSavedCredentials()
        bindInputs()
        observeState()
    }

    override fun onResume() {
        super.onResume()
        // 从设置页返回后刷新服务器提示
        renderServerHint(storage.getConfig())
    }

    private fun restoreSavedCredentials() {
        val config = storage.getConfig()
        if (config.user.isNotEmpty()) {
            binding.etUsername.setText(config.user)
        }
        if (config.rememberPasswd && config.passwd.isNotEmpty()) {
            binding.etPassword.setText(config.passwd)
        }
        binding.cbRemember.isChecked = config.rememberPasswd
        renderServerHint(config)

        // 用户名已填、密码已存时直接聚焦登录按钮，减少一次点击
        if (binding.etUsername.text?.isNotBlank() == true) {
            binding.etPassword.requestFocus()
        }
    }

    private fun renderServerHint(config: SettingsConfig) {
        binding.tvServerHint.text = if (config.ip.isBlank()) {
            getString(R.string.login_server_settings)
        } else {
            val scheme = if (config.enableTls) "https" else "http"
            val port = if (config.port > 0) config.port else 18080
            "$scheme://${config.ip}:$port"
        }
    }

    private fun bindInputs() {
        binding.etUsername.doAfterTextChanged {
            binding.tilUsername.error = null
        }
        binding.etPassword.doAfterTextChanged {
            binding.tilPassword.error = null
        }

        binding.etPassword.setOnEditorActionListener { _, _, _ ->
            binding.root.hideKeyboard()
            attemptLogin()
            true
        }

        binding.btnLogin.setOnClickListener {
            binding.root.hideKeyboard()
            attemptLogin()
        }

        binding.btnServerSettings.setOnClickListener {
            findNavController().navigate(R.id.action_login_to_server_settings)
        }
    }

    private fun attemptLogin() {
        val username = binding.etUsername.text?.toString().orEmpty()
        val password = binding.etPassword.text?.toString().orEmpty()

        viewModel.validate(username, password)
        val state = viewModel.uiState.value

        if (!state.usernameValid) {
            binding.tilUsername.error = getString(R.string.login_err_username_empty)
            binding.etUsername.requestFocus()
            return
        }
        if (!state.passwordValid) {
            binding.tilPassword.error = getString(R.string.login_err_password_short)
            binding.etPassword.requestFocus()
            return
        }

        viewModel.login(username, password, binding.cbRemember.isChecked)
    }

    private fun observeState() {
        viewLifecycleOwner.lifecycleScope.launch {
            viewLifecycleOwner.repeatOnLifecycle(Lifecycle.State.STARTED) {
                viewModel.uiState.collect { state ->
                    binding.pbLogin.isVisible = state.submitting
                    binding.btnLogin.isEnabled = !state.submitting
                    binding.etUsername.isEnabled = !state.submitting
                    binding.etPassword.isEnabled = !state.submitting

                    state.error?.let { error ->
                        Snackbar.make(binding.root, error, Snackbar.LENGTH_LONG).show()
                        viewModel.consumeError()
                    }

                    if (state.success) {
                        navigateToDevices()
                    }
                }
            }
        }
    }

    private fun navigateToDevices() {
        val nav = findNavController()
        val current = nav.currentDestination?.id
        if (current == R.id.loginFragmentV2) {
            nav.navigate(R.id.action_login_to_devices)
        }
    }

    override fun onDestroyView() {
        super.onDestroyView()
        _binding = null
    }
}
