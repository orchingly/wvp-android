package com.ly.wvp.util

import java.security.MessageDigest
import java.util.Locale

/**
 * MD5 工具。
 *
 * WVP 服务端使用 Spring 的 DigestUtils.md5DigestAsHex()，
 * 输出为 32 位小写十六进制、无盐值。此处必须保持一致。
 */
object Md5Util {

    fun md5(input: String): String {
        return try {
            val digest = MessageDigest.getInstance("MD5")
            val bytes = digest.digest(input.toByteArray(Charsets.UTF_8))
            buildString(bytes.size * 2) {
                bytes.forEach { b ->
                    val v = b.toInt() and 0xFF
                    if (v < 0x10) append('0')
                    append(Integer.toHexString(v))
                }
            }.lowercase(Locale.US)
        } catch (e: Exception) {
            ""
        }
    }
}
