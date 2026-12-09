package com.ly.wvp.data.api.dto

import com.google.gson.annotations.SerializedName

/**
 * 登录返回（/api/user/login 的 data 字段）。
 *
 * 注意：accessToken 同时会写入响应头 access-token，客户端应优先读响应头。
 */
data class LoginDto(
    @SerializedName("accessToken") val accessToken: String? = null,
    @SerializedName("id") val id: Int = 0,
    @SerializedName("username") val username: String? = null,
    @SerializedName("serverId") val serverId: String? = null,
    @SerializedName("role") val role: RoleDto? = null
)

data class RoleDto(
    @SerializedName("id") val id: Int = 0,
    @SerializedName("name") val name: String? = null,
    @SerializedName("authority") val authority: String? = null
)

/**
 * 当前登录用户信息（/api/user/userInfo）。
 */
data class UserInfoDto(
    @SerializedName("id") val id: Int = 0,
    @SerializedName("username") val username: String? = null,
    @SerializedName("role") val role: RoleDto? = null
)
