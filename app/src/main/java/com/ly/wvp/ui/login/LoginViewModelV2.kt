package com.ly.wvp.ui.login

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.ly.wvp.auth.TokenSession
import com.ly.wvp.data.api.ApiProvider
import com.ly.wvp.data.api.SessionEvents
import com.ly.wvp.data.api.WvpException
import com.ly.wvp.data.storage.DataStorage
import com.ly.wvp.data.storage.SettingsConfig
import com.ly.wvp.util.Md5Util
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * 登录页状态。
 */
data class LoginUiState(
    val submitting: Boolean = false,
    /** 登录成功 */
    val success: Boolean = false,
    /** 错误提示（已翻译为可读文案，null 表示无错误） */
    val error: String? = null,
    /** 密码是否合法（长度 >= 5） */
    val passwordValid: Boolean = true,
    /** 用户名是否非空 */
    val usernameValid: Boolean = true
)

class LoginViewModelV2 : ViewModel() {

    private val _uiState = MutableStateFlow(LoginUiState())
    val uiState: StateFlow<LoginUiState> = _uiState.asStateFlow()

    private lateinit var storage: DataStorage

    fun attach(storage: DataStorage) {
        this.storage = storage
    }

    fun validate(username: String, password: String) {
        _uiState.update {
            it.copy(
                usernameValid = username.isNotBlank(),
                passwordValid = password.length >= MIN_PASSWORD_LENGTH
            )
        }
    }

    /**
     * 执行登录。
     *
     * 密码先做 32 位小写 md5（与服务端 DigestUtils.md5DigestAsHex 一致）。
     */
    fun login(username: String, password: String, rememberPassword: Boolean) {
        if (username.isBlank()) {
            _uiState.update { it.copy(usernameValid = false, error = null) }
            return
        }
        if (password.length < MIN_PASSWORD_LENGTH) {
            _uiState.update { it.copy(passwordValid = false, error = null) }
            return
        }
        if (_uiState.value.submitting) return

        _uiState.update { it.copy(submitting = true, error = null) }

        viewModelScope.launch {
            val result = withContext(Dispatchers.IO) {
                runCatching {
                    ApiProvider.api().login(username.trim(), Md5Util.md5(password))
                }
            }

            result.onSuccess { dto ->
                val token = dto.accessToken
                if (token.isNullOrBlank()) {
                    _uiState.update { it.copy(submitting = false, error = "登录成功但未获取到凭证") }
                    return@onSuccess
                }
                TokenSession.setToken(token)
                // 清除历史失效事件，避免下次进入时被 replay 误触发
                SessionEvents.reset()

                // 持久化配置（密码仅在勾选记住时保存）
                val saved = storage.getConfig()
                val config = SettingsConfig(
                    ip = saved.ip,
                    port = saved.port,
                    enableTls = saved.enableTls,
                    rememberPasswd = rememberPassword,
                    passwd = if (rememberPassword) password else "",
                    user = username.trim(),
                    sessionToken = token
                )
                withContext(Dispatchers.IO) { storage.saveConfig(config) }

                _uiState.update { it.copy(submitting = false, success = true) }
            }.onFailure { throwable ->
                val message = resolveError(throwable)
                _uiState.update { it.copy(submitting = false, error = message) }
            }
        }
    }

    fun consumeError() {
        _uiState.update { it.copy(error = null) }
    }

    private fun resolveError(throwable: Throwable): String {
        return when (throwable) {
            is WvpException -> when (throwable.kind) {
                WvpException.KIND_NO_NETWORK -> "无法连接服务器，请检查地址和端口"
                WvpException.KIND_TIMEOUT -> "连接超时，请检查网络"
                else -> throwable.message
            }
            else -> throwable.message ?: "登录失败"
        }
    }

    companion object {
        const val MIN_PASSWORD_LENGTH = 5
    }
}
