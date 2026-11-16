# 简盘 0.7.19 验证

日期：2026-11-16。正式包名 `dev.jianpan.unified`，versionCode 20。证据保留在 `verification/unified-0.7.19/`。

## 问题与调整范围

用户报告红米 K60 Pro / Android 17 上部分 115 原画视频声音连续、画面卡顿，转码及官方客户端原画流畅；0.7.18 的系统默认与同步兼容模式均未解决。已提供的片源信息为 3840 × 2160、H.264 High Level 5.1、23.976 fps，高通硬件解码器 `c2.qti.avc.decoder`，缓冲充足。这些证据将排查重点指向解码和画面调度，但尚不能确认具体根因。

本版将 Media3 从 1.10.1 更新至 1.11.1，结合上游对缺失格式帧率时的解码运行速率回退、帧率估算、动态调度及显示变化时 Choreographer 重复回调的修复。参考 [1.11.0 发布说明](https://github.com/androidx/media/releases/tag/1.11.0)、[1.11.1 发布说明](https://github.com/androidx/media/releases/tag/1.11.1) 与 [Android 帧率文档](https://developer.android.com/media/optimize/performance/frame-rate)。相关上游改动不构成对本问题根因的确认。

115 前台实际播放按视频帧率和倍速请求窗口内匹配的刷新模式，仅使用同分辨率模式；无匹配则交给系统。新增解码输出时间戳帧率、送显帧率及系统报告刷新率，以便后续区分解码输出不足和显示节奏。送显帧率来自渲染计数器，不是面板实际呈现帧率；系统报告值也不代表外部仪器测量。

## 构建与自动检查

最终执行 `testDebugUnitTest assembleDebug assembleDebugAndroidTest assembleRelease lintRelease` 全部成功，见 `build-final.log`。136 项单元测试通过，0 失败、0 错误、0 跳过。Lint 为 0 错误、95 警告。`git diff --check` 通过。汇总见 `checks.json`，可用 `check_release.py` 复核现有报告。

新增单元测试覆盖 23.976 fps 估算、重复及跳转时间戳、丢帧间隔、可变帧率拒绝、送显计数器采样、暂停与计数器重置、匹配刷新模式和分辨率限制，以及未知采样不覆盖已知格式帧率。在提供同分辨率 60 / 90 / 120 Hz 的输入时，23.976 fps 的选择结果为 120 Hz；这是策略测试，并非真机刷新率切换验证。

初轮构建曾因源码调整期间的缩进检查失败，保留在 `build.log`；完成调整后的最终完整构建与检查以 `build-final.log` 为准。

## Android 实际运行

Android 16 / API 36 模拟器上 7 项不同设备测试通过：`device-cadence.log` 为 `OK (3 tests)`，`device-regression.log` 为 `OK (4 tests)`。

- 实际解码合成的 3840 × 2160、H.264 High Level 5.1、24000/1001 fps、AAC LC 测试视频，验证尺寸、时间戳帧率、正的送显帧率和系统报告刷新率；暂停后窗口刷新模式 preference 恢复为 0。测试素材仅存在于 androidTest 资源，规格见 `fixture-info.json`。
- 两种解码模式实际切换后均出画，媒体、位置、倍速与暂停状态保持，信息更新；服务重启后模式与设置选择一致。保留新播放器的 SurfaceView 重新绑定，避免只有声音没有画面。
- 百度原画与后台下载的有效请求头回归、原画拒绝及播放中 HTTP 错误后的 HTTPS HLS 回退、实际多音轨与内嵌字幕切换和关闭、退出播放器后通知及会话释放均通过。HTTP 检查使用本地 HTTPS 模拟服务。
- `media3-runtime.log` 确认运行时加载 `AndroidXMedia3/1.11.1`。

已查看 `cadence-4k-info.png`：片源和时间戳帧率均为 23.976 fps，送显为 10.8 fps，系统报告 60 Hz，累计掉帧 34，缓冲 34.5 秒。这证明测试片能解码且诊断能采集；模拟器上的 4K 播放仍有掉帧，不能称为流畅验证。模拟器只有 60 Hz，未验证物理设备的 120 Hz 切换或系统是否接受对应请求。

## 正式包与交付

0.7.18 覆盖升级至 0.7.19 成功，versionCode 从 19 升至 20，首次安装时间保持；正式包冷启动首页及设置通过，见 `release-smoke.json` 及截图。APK v2 签名、16 KB 对齐检查通过，证书 SHA-256 沿用 `e2f23fa339cb0bf960ab61d5800d4e7e57225bcc0b5f63dbd2bd1f3485630fea`。

- 交付文件：`/gdrive/网盘融合客户端/简盘-0.7.19-release.apk`。
- 大小：96436375 字节。
- APK SHA-256：`86d79f5ccf0330fbb480d8ee41950ec61179d615c80747435d72b615c1ed2c84`。
- 写入后读回大小及 SHA-256 一致，见 `delivery.json`。

交付后已关闭模拟器并停止 Gradle，确认无模拟器、Gradle 或 Kotlin 编译守护进程残留。源码、测试、日志与文档留在工作目录，`/gdrive` 仅写入最终 APK。

## 验证边界

未在红米 K60 Pro / Android 17、用户问题视频或真实 115 账号上完成端到端验证，不能据此宣称用户卡顿已修复。本次交付是通过构建、模拟器功能与正式包安装验证的改进版本；真机效果需覆盖安装后使用系统默认模式、同一原画片段复验。若仍卡顿，新诊断中的时间戳帧率、送显帧率和系统报告刷新率将用于下一步定位。
