package com.ly.wvp.data.api

import com.ly.wvp.data.storage.DataStorage

/**
 * 全局 [WvpApi] 提供者。
 *
 * 每次调用都会读取最新的服务器配置，因此用户在设置页修改地址后
 * 无需重建 Api 实例。
 */
object ApiProvider {

    fun api(): WvpApi = WvpApi { DataStorage.requireConfig() }
}
