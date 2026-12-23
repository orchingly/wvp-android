# WVP-Android (云监控视频)

[![Android](https://img.shields.io/badge/Platform-Android_11+-green.svg)](https://developer.android.com)
[![Gradle](https://img.shields.io/badge/Gradle-8.x-blue.svg)](https://gradle.org)
[![Material3](https://img.shields.io/badge/UI-Material_3-7B1FA2.svg)](https://m3.material.io)

WVP-Android 是基于 **WVP-GB28181-Pro** 视频管理平台开发的现代 Android 客户端。采用 **Single-Activity + Jetpack Navigation** 架构与 **Google Material 3 侧滑抽屉（Navigation Drawer）** 交互风格，提供 GB28181 设备与通道管理、实时视频点播流播放、云台 PTZ 控制及云端录像检索回放等功能。

配套后端项目：[WVP-GB28181-Pro](https://github.com/648540858/wvp-GB28181-pro)

---

## 📱 页面架构与导航设计

应用采用 **Material 3 侧边抽屉** 导航模式，在顶层入口与深层业务页面间实现流畅且安全的导航体验：

```
                              ┌────────────────────────┐
                              │  侧边抽屉 (Navigation)  │
                              └───────────┬────────────┘
                                          │
        ┌─────────────────────────────────┼─────────────────────────────────┐
        ▼                                 ▼                                 ▼
┌────────────────────────┐    ┌────────────────────────┐    ┌────────────────────────┐
│ 📱 设备列表 (Top-Level) │    │ 👁️ 通道列表 (Top-Level) │    │   ⚙️ 设置 (Top-Level)  │
└───────────┬────────────┘    └───────────┬────────────┘    └───────────┬────────────┘
            │ 点击设备                    │ 点击通道                    │ 点击服务器配置
            ▼                             │                             ▼
┌────────────────────────┐                │                 ┌────────────────────────┐
│  通道列表 (二级页面)   │                │                 │  服务器配置 (二级页面) │
└───────────┬────────────┘                │                 └────────────────────────┘
            │ 点击通道                    │
            └──────────────┬──────────────┘
                           ▼
              ┌────────────────────────┐
              │  实时播放 (三级页面)   │
              └────────────┬───────────┘
                           │ 点击云端录像
                           ▼
              ┌────────────────────────┐
              │  云端录像 (四级页面)   │
              └────────────┬───────────┘
```

- **顶层入口（Top-Level Destinations）**：设备列表、通道列表（全量通道直达）、设置。Toolbar 左侧提供汉堡包菜单图标 (`☰`)，支持手势从屏幕左边缘滑动呼出抽屉。
- **深层业务页面**：设备专属通道列表、实时播放、云端录像。进入后抽屉**自动锁定闭合 (`LOCK_MODE_LOCKED_CLOSED`)**，防止侧滑手势与视频手势/云台控制冲突，Toolbar 左侧自动过渡为返回箭头 (`←`)。
- **会话失效全局处理**：全局监听 Token 失效（401）事件，自动清空本地凭证并安全重置至登录页。

---

## ✨ 核心功能特性

### 1. 设备与通道管理
- **设备列表 (`DeviceListFragmentV2`)**：
  - 支持关键字模糊搜索与在线/离线状态筛选。
  - 支持下拉刷新与上拉自动加载更多。
  - Material 3 扁平卡片化展示设备注册状态与通道数量。
- **通道列表 (`ChannelListFragment`)**：
  - 展示特定 GB28181 设备下辖的摄像头通道。
  - 支持按通道名称过滤与一键点击点播。

### 2. 实时视频点播与云台控制 (`PlayerFragment`)
- 基于 **GSYVideoPlayer** 实现 GB28181 视频流（RTSP/RTMP/FLV/HLS）流畅播放。
- 支持画面比例切换（默认、16:9、4:3、全屏拉伸）。
- 内置 **四向 PTZ 云台控制盘 (`PtzPad`)**：支持上、下、左、右四方向操控与中央停止指令。
- 视频播放界面快捷跳转至当前通道的云端录像回放。

### 3. 云端录像检索与回放 (`CloudRecordFragment`)
- 集成自定义日历控件 (`CalendarView`)，支持按指定日期检索云端历史录像。
- **可视化时间轴 (`RecordTimeWallView` / `RecordTimelineView`)**：清晰直观呈现全天录像时间段与报警标记。
- 支持录像切片精准定位与按时间轴自动关联播放。

### 4. 系统设置与服务器配置 (`SettingsFragment` / `ServerSettingsFragment`)
- 动态配置 WVP 服务器域名/IP、HTTP/HTTPS 协议及服务端口号（默认 18080）。
- 支持账号登录凭证记忆与一键安全退出登录。

---

## 🛠️ 编译与开发环境

- **JDK**：Java 17 / Kotlin 1.9+
- **Gradle**：8.3+ (Kotlin DSL)
- **SDK 版本**：
  - `compileSdk`: 33
  - `targetSdk`: 33
  - `minSdk`: 30 (Android 11+)
- **关键依赖库**：
  - UI / 导航: `androidx.navigation:navigation-ui-ktx`, `com.google.android.material:material:1.9.0`
  - 视频播放器: `com.github.CarGuo.GSYVideoPlayer:gsyVideoPlayer-java:v8.4.0-release-jitpack`
  - 网络请求: `okhttp3`, `Gson`

---

## 📝 TODO 路线图与待办事项

- [ ] **多设备同屏预览**：支持 2x2 / 3x3 多通道监控画面同屏实时轮播与预览。
- [ ] **云端录像倍速播放**：支持 0.5x / 1x / 2x / 4x 多倍速回放控制。
- [ ] **系统信息监控面板**：集成 WVP 后端服务与 ZLM (ZLMediaKit) 节点运行状态、CPU/内存/网络带宽使用率视图。
- [ ] **录像配置与留存策略**：支持在移动端配置前端设备与云端录像计划、存储天数及报警联动规整。

---

## 📄 开源协议 (License)

The MIT License (MIT)
Copyright © 2023-present WVP-Android Contributors
