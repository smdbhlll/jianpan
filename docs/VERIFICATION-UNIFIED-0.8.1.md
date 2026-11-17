# 简盘 0.8.1 状态栏与冷启动验证

日期：2026-11-17。分支 `refactor/ui-refresh`，正式包名 `dev.jianpan.unified`，versionCode 26。证据位于 `verification/window-theme/`。

## 原因与修复范围

在 Android 16 模拟器上安装原签名 0.8.0，设置应用为“暗”、系统为浅色，结束进程后冷启动，实际录屏复现了浅色系统启动页随后进入暗色正文的过程。原 Manifest 主题固定继承浅色主题，保存的 Compose 主题没有同步给 Android 的应用夜间配置。这是已复现的应用侧问题，见 `baseline-dark-start.mp4`、`baseline-contact.png`、`baseline-colors.json`。

原模拟器静止页面的状态栏底色与正文底色相同，未复现用户手机上独立色块的全部表现；源码仍存在实色系统栏配置以及滚动顶栏自动着色。本次统一资源与运行时系统栏透明、关闭对比度遮罩，图标、窗口和根背景跟随应用主题，滚动顶栏维持同一底色，避免这些应用侧差异。没有认定用户手机系统发生故障。

首次 Android 14 冷启动检查又发现：应用正文已暗，系统启动页仍浅。检查该版本 AOSP 的 `SplashscreenContentDrawer.createContext`，其应用任务配置的条件要求 `windowBackground` 有可加载的资源 ID；原先内联色值不满足条件。现改为独立 drawable 背景资源，并保留该次失败录屏在 `api34/`，修复后的结果位于 `api34-compat/`。

Android 12 及以上用 `UiModeManager.setApplicationNightMode` 持久同步本应用的深浅色，并在升级时重新同步已有选择；“跟随系统”清除应用覆盖，不修改系统全局主题。Android 10 / 11 关闭可能与应用选择冲突的静态启动预览。外部云下载窗口改为遵循应用主题，同时保留透明宿主。

参考：[Android 深色主题指南](https://developer.android.com/develop/ui/views/theming/darktheme)、[Android 14 启动页实现](https://android.googlesource.com/platform/frameworks/base/+/android-14.0.0_r1/libs/WindowManager/Shell/src/com/android/wm/shell/startingsurface/SplashscreenContentDrawer.java)。

## 构建与检查

完整执行 `assembleDebug assembleDebugAndroidTest assembleRelease testDebugUnitTest lintRelease` 成功，最终兼容修复见 `build-compat.log`；最后的资源注释调整后重新构建正式包，见 `build-package.log`。

- 148 项单元测试通过，0 失败、0 错误、0 跳过。
- Lint 0 错误、102 警告，与 0.8.0 相同。
- APK v2 签名验证通过，签名证书 SHA-256 保持 `e2f23fa339cb0bf960ab61d5800d4e7e57225bcc0b5f63dbd2bd1f3485630fea`。
- 16 KB 对齐检查和 `git diff --check` 通过。

汇总为 `checks.json`，签名与对齐分别见 `signature.txt`、`alignment.txt`。

## 运行期检查

独立 Android 16 / API 36 模拟器执行 15 项设备测试，通过；独立 Android 14 / API 34 模拟器执行 4 项，通过，见 `device36.log`、`device34.log`。

新增 `WindowThemeTest` 检查系统栏颜色为透明、没有对比度遮罩、深浅图标正确、状态栏与页面边缘像素一致，以及滚动、主题切换、页面重建和“跟随系统”。同时检查应用不改变系统全局夜间模式，外部下载宿主保持透明。现有主题与外部链接路由回归也通过。截图分别位于 `screenshots36/`、`screenshots34/`。

## 签名正式包冷启动

最终 APK 在 Android 14 和 16 分别完成 5 组冷启动录屏：

| 场景 | API 34 | API 36 |
| --- | --- | --- |
| 应用暗 / 系统浅 | 通过 | 通过 |
| 结束进程后再次启动暗色应用 | 通过 | 通过 |
| 应用白 / 系统暗 | 通过 | 通过 |
| 跟随系统 / 系统暗 | 通过 | 通过 |
| 跟随系统 / 系统浅 | 通过 | 通过 |

每次先结束应用进程，再启动 MainActivity，保存系统启动报告与完整录屏。Android 16 另从原 0.8.0 保存“暗”后覆盖升级最终 0.8.1，首次安装时间保持，升级后的首次冷启动即使用暗色背景。

最终证据为 `api34-compat/summary.json`、`api36-final/summary.json` 及对应 MP4、PNG 和启动报告。各暗色场景均未检出均匀浅色背景帧；浅色场景未检出均匀暗色背景帧。原版暗色启动检出 13 个浅色背景帧。检测使用四处背景采样点，并已查看录屏抽帧；数量不是启动耗时，也不作为所有设备逐帧表现的保证。

## 交付与边界

- 安装包：`/gdrive/网盘融合客户端/简盘-0.8.1-release.apk`。
- 大小：96519083 字节。
- SHA-256：`9cedeca3c98c5371aad7d3f7ebf1d59963e337c468651c5a33d2cbdf914dcae1`。

云端大小及哈希核对记录保留在 `artifact.json`、`remote-delivery.json`、`remote-upload.log`。源码、脚本、录屏、截图和日志留在工作目录，`/gdrive` 仅交付最终 APK。

本轮实际运行验证为 Android 14 和 16 模拟器。Android 10 / 11 的预览兼容分支经过编译及静态检查，未执行对应系统运行测试；未在用户具体手机或厂商 ROM 上实测，也未执行真实百度 / 115 服务的端到端测试。

验证完成后已停止本轮模拟器、ADB、Gradle 和 Kotlin 编译进程，检查结果为 `process-stop.json`。
