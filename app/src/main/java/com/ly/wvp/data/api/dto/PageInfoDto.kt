package com.ly.wvp.data.api.dto

import com.google.gson.annotations.SerializedName

/**
 * PageHelper 分页结构。
 *
 * 字段：pageNum / pageSize / size / pages / total / hasNextPage / isLastPage / list
 */
data class PageInfoDto<T>(
    @SerializedName("pageNum") val pageNum: Int = 1,
    @SerializedName("pageSize") val pageSize: Int = 0,
    @SerializedName("size") val size: Int = 0,
    @SerializedName("pages") val pages: Int = 0,
    @SerializedName("total") val total: Int = 0,
    @SerializedName("hasNextPage") val hasNextPage: Boolean = false,
    @SerializedName("isLastPage") val isLastPage: Boolean = true,
    @SerializedName("list") val list: List<T> = emptyList()
) {
    val isEmpty: Boolean get() = list.isEmpty()

    companion object {
        fun <T> empty(): PageInfoDto<T> = PageInfoDto()
    }
}
