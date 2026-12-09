package com.ly.wvp.data.api.dto

import com.google.gson.annotations.SerializedName

/**
 * 流内容（/api/play/start 的 data 字段）。
 *
 * 服务端共返回 20+ 种协议地址。是否可用取决于 ZLM 配置，
 * 因此客户端必须按优先级做多协议回退（见 [pickPlayUrl]）。
 */
data class StreamContentDto(
    @SerializedName("app") val app: String? = null,
    @SerializedName("stream") val stream: String? = null,
    @SerializedName("ip") val ip: String? = null,
    @SerializedName("mediaServerId") val mediaServerId: String? = null,

    @SerializedName("flv") val flv: String? = null,
    @SerializedName("https_flv") val httpsFlv: String? = null,
    @SerializedName("ws_flv") val wsFlv: String? = null,
    @SerializedName("wss_flv") val wssFlv: String? = null,

    @SerializedName("fmp4") val fmp4: String? = null,
    @SerializedName("https_fmp4") val httpsFmp4: String? = null,
    @SerializedName("ws_fmp4") val wsFmp4: String? = null,
    @SerializedName("wss_fmp4") val wssFmp4: String? = null,

    @SerializedName("hls") val hls: String? = null,
    @SerializedName("https_hls") val httpsHls: String? = null,
    @SerializedName("ws_hls") val wsHls: String? = null,
    @SerializedName("wss_hls") val wssHls: String? = null,

    @SerializedName("ts") val ts: String? = null,
    @SerializedName("https_ts") val httpsTs: String? = null,

    @SerializedName("rtmp") val rtmp: String? = null,
    @SerializedName("rtmps") val rtmps: String? = null,
    @SerializedName("rtsp") val rtsp: String? = null,
    @SerializedName("rtsps") val rtsps: String? = null,
    @SerializedName("rtc") val rtc: String? = null,
    @SerializedName("rtcs") val rtcs: String? = null
) {
    /**
     * 按优先级选取播放地址：FMP4 > FLV > HLS。
     *
     * 为什么 FMP4 优先于 FLV：
     * GSYVideoPlayer 内置的 IJK 内核（k0.8.8，2021 年编译）对 FLV 封装中的
     * H.265（HEVC）解析有缺陷，会将其误判为 CodecID=1（H.263），
     * 导致日志输出 "Video codec (1) is not implemented" 并黑屏。
     * FMP4 对 H.265 支持成熟，因此优先使用。
     *
     * HLS 放在最后：延迟较高，仅作为兼容性兜底。
     *
     * @param useHttps 是否优先使用 HTTPS 地址
     * @return 选中的 URL，全部为空时返回 null
     */
    fun pickPlayUrl(useHttps: Boolean): PlayUrl? {
        val candidates: List<Pair<String?, String>> = if (useHttps) {
            listOf(
                httpsFmp4 to "HTTPS-FMP4",
                httpsFlv to "HTTPS-FLV",
                httpsHls to "HTTPS-HLS",
                fmp4 to "HTTP-FMP4",
                flv to "HTTP-FLV",
                hls to "HTTP-HLS"
            )
        } else {
            listOf(
                fmp4 to "HTTP-FMP4",
                flv to "HTTP-FLV",
                hls to "HTTP-HLS",
                httpsFmp4 to "HTTPS-FMP4",
                httpsFlv to "HTTPS-FLV",
                httpsHls to "HTTPS-HLS"
            )
        }
        for ((url, name) in candidates) {
            if (!url.isNullOrBlank()) return PlayUrl(url, name)
        }
        return null
    }

    data class PlayUrl(val url: String, val protocol: String)
}
