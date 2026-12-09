package com.ly.wvp.data.storage

import android.annotation.SuppressLint
import android.content.Context
import android.content.Context.MODE_PRIVATE
import android.content.SharedPreferences
import android.util.Log
import com.ly.wvp.auth.TokenSession

/**
 * 本地配置存储。
 *
 * 仅负责服务器地址/端口/HTTPS 开关、记住的账号密码、登录 token 的持久化。
 * 设备与通道数据不再本地缓存（改为每次从服务端拉取），避免 2.0 数据结构
 * 与新接口字段不一致导致的反序列化问题。
 */
class DataStorage(context: Context) {

    companion object {

        private const val TAG = "DataStorage"

        private const val IP = "ip"
        private const val PORT = "port"
        private const val TLS = "tls"
        private const val REMEMBER_PASSWD = "remember_passwd"
        private const val PASSWD = "passwd"
        private const val USER = "user"

        /**
         * 缓存结构版本号。
         *
         * 升级到 3.0 接口后，2.0 遗留的本地缓存结构已不再兼容。
         * 版本号变化时清空一次旧缓存，避免反序列化崩溃。
         */
        private const val KEY_CACHE_VERSION = "cache_version"
        private const val CURRENT_CACHE_VERSION = 2

        @SuppressLint("StaticFieldLeak")
        @Volatile
        private var instance: DataStorage? = null

        fun getInstance(context: Context): DataStorage {
            instance?.let { return it }
            return synchronized(this) {
                instance ?: DataStorage(context).also { instance = it }
            }
        }

        /**
         * 供非 UI 层（接口层）直接获取当前配置。
         * 若尚未初始化则返回默认配置，避免 NPE。
         */
        fun requireConfig(): SettingsConfig {
            return instance?.getConfig() ?: SettingsConfig(ip = "", port = 0, enableTls = false)
        }

        /** 已初始化的实例（可能为 null，调用方需自行判空） */
        fun peek(): DataStorage? = instance
    }

    private val sp: SharedPreferences

    @Volatile
    private var mConfig: SettingsConfig? = null

    init {
        val appContext = context.applicationContext
        sp = appContext.getSharedPreferences("wvp", MODE_PRIVATE)
        migrateCacheIfNeeded()
    }

    /**
     * 缓存版本迁移：版本不匹配时清理旧键。
     */
    private fun migrateCacheIfNeeded() {
        val stored = sp.getInt(KEY_CACHE_VERSION, 0)
        if (stored == CURRENT_CACHE_VERSION) return

        Log.i(TAG, "migrateCacheIfNeeded: $stored -> $CURRENT_CACHE_VERSION, clearing legacy cache")
        val editor = sp.edit()
        // 2.0 遗留的缓存键（多屏选择、报警过滤）
        editor.remove("multi_play_device_selection")
        editor.putInt(KEY_CACHE_VERSION, CURRENT_CACHE_VERSION)
        editor.commit()
        mConfig = null
    }

    fun saveConfig(config: SettingsConfig): Boolean {
        val editor = sp.edit()
            .putString(IP, config.ip)
            .putInt(PORT, config.port)
            .putBoolean(TLS, config.enableTls)
            .putBoolean(REMEMBER_PASSWD, config.rememberPasswd)
            .putString(PASSWD, config.passwd)
            .putString(USER, config.user)
            .putString(TokenSession.TOKEN_HEADER, config.sessionToken)

        val success = editor.commit()
        if (success) {
            mConfig = config
        }
        return success
    }

    fun getConfig(): SettingsConfig {
        mConfig?.let { return it }

        val loaded = SettingsConfig(
            ip = sp.getString(IP, "").orEmpty(),
            port = sp.getInt(PORT, 0),
            enableTls = sp.getBoolean(TLS, false),
            rememberPasswd = sp.getBoolean(REMEMBER_PASSWD, false),
            passwd = sp.getString(PASSWD, "").orEmpty(),
            user = sp.getString(USER, "").orEmpty(),
            sessionToken = sp.getString(TokenSession.TOKEN_HEADER, TokenSession.EMPTY_TOKEN)
                ?: TokenSession.EMPTY_TOKEN
        )
        mConfig = loaded
        return loaded
    }

    /** 仅更新 token，避免为保存 token 而重写整个配置 */
    fun updateToken(token: String) {
        sp.edit().putString(TokenSession.TOKEN_HEADER, token).apply()
        mConfig = (mConfig ?: getConfig()).copy(sessionToken = token)
    }
}
