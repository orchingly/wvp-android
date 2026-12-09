package com.ly.wvp.util

import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale

/**
 * 格式化工具：时间、时长、文件大小、md5。
 */
object FormatUtil {

    private val TIME_FULL = "yyyy-MM-dd HH:mm:ss"
    private val TIME_HMS = "HH:mm:ss"
    private val DATE_YMD = "yyyy-MM-dd"

    fun millisToTime(millis: Long): String =
        SimpleDateFormat(TIME_HMS, Locale.getDefault()).format(Date(millis))

    fun millisToDateTime(millis: Long): String =
        SimpleDateFormat(TIME_FULL, Locale.getDefault()).format(Date(millis))

    /** 当天 00:00:00 的毫秒时间戳 */
    fun startOfDayMillis(millis: Long): Long {
        val cal = Calendar.getInstance().apply {
            timeInMillis = millis
            set(Calendar.HOUR_OF_DAY, 0)
            set(Calendar.MINUTE, 0)
            set(Calendar.SECOND, 0)
            set(Calendar.MILLISECOND, 0)
        }
        return cal.timeInMillis
    }

    /** 当天 23:59:59 的毫秒时间戳 */
    fun endOfDayMillis(millis: Long): Long = startOfDayMillis(millis) + 24 * 60 * 60 * 1000L - 1000L

    /** 服务端要求的 yyyy-MM-dd HH:mm:ss */
    fun formatServerTime(millis: Long): String =
        SimpleDateFormat(TIME_FULL, Locale.getDefault()).format(Date(millis))

    fun formatDate(year: Int, month: Int, day: Int): String =
        String.format(Locale.getDefault(), "%04d-%02d-%02d", year, month, day)

    /** 时长：毫秒 -> mm:ss 或 hh:mm:ss */
    fun formatDuration(millis: Long): String {
        if (millis <= 0) return "00:00"
        val totalSeconds = millis / 1000
        val h = totalSeconds / 3600
        val m = (totalSeconds % 3600) / 60
        val s = totalSeconds % 60
        return if (h > 0) {
            String.format(Locale.getDefault(), "%d:%02d:%02d", h, m, s)
        } else {
            String.format(Locale.getDefault(), "%02d:%02d", m, s)
        }
    }

    /** 文件大小 */
    fun formatFileSize(bytes: Long): String {
        if (bytes <= 0) return "0 B"
        val kb = 1024.0
        val mb = kb * 1024
        val gb = mb * 1024
        return when {
            bytes >= gb -> String.format(Locale.getDefault(), "%.2f GB", bytes / gb)
            bytes >= mb -> String.format(Locale.getDefault(), "%.1f MB", bytes / mb)
            bytes >= kb -> String.format(Locale.getDefault(), "%.0f KB", bytes / kb)
            else -> "$bytes B"
        }
    }
}
