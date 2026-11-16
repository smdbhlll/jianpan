# 简盘 0.7.18 验证

日期：2026-11-16。正式包名 `dev.jianpan.unified`，versionCode 19。证据在 `verification/unified-0.7.18/`。

## 构建与自动检查

最终 `testDebugUnitTest`、`assembleDebug`、`assembleDebugAndroidTest`、`assembleRelease`、`lintRelease` 全部成功，见 `build-ui-final.log`。127 项单元测试通过，0 失败、0 错误、0 跳过。Lint 为 0 错误、100 警告。

新增 4 项单元测试覆盖：升级或未知设置使用系统默认模式；片源帧率、掉帧数和缓冲时间分别保留；切换后旧解码回调不能污染新会话；缺失帧率显示未报告及无效指标处理。

## Android 实际播放与交互

Android 16 / API 36 模拟器上共 5 项不同设备测试通过。新模式的最终批次见 `device-decoder-ui-final.log`，结果为 `OK (2 tests)`；原播放回归见 `device-regression.log`，结果为 `OK (3 tests)`。

- 使用测试 H.264 / AAC MP4 实际播放，通过播放器视频信息切换模式。检查真实 MediaCodec 适配器对象：系统默认为 `AsynchronousMediaCodecAdapter`，同步兼容为 `SynchronousMediaCodecAdapter`。两个模式均确认呈现首帧。
- 暂停并定位到 5 秒、设置 1.25 倍速后切换，媒体 URI、连接、位置、倍速和暂停状态保持；恢复播放后新解码器继续出画，再切回系统默认也能出画。
- 测试片源报告 24 fps，信息窗口显示解码计数器中的掉帧数、当前缓冲时长与播放状态，并随播放器更新。界面重建后模式仍保持，横屏可直接看到三项关键指标，其余资料支持滚动查看。
- 选择同步模式后两次重新启动播放服务，均使用实际同步适配器并呈现首帧。设置入口与播放器选择同步，切换设置后偏好值正确更新。此项验证服务重启，未单独执行跨应用进程的模式恢复测试。
- 百度原画 HTTPS 请求与后台下载保留有效请求头；原画拒绝及播放中 HTTP 错误后的 HTTPS HLS 回退通过。真实 Media3 多音轨、内嵌字幕选择及关闭字幕回归通过。

初轮脚本使用了错误的 Media3 私有字段名，见 `device-decoder.log`；修正测试定位后，运行中发现仅替换播放器未交接 SurfaceView 输出，见 `device-decoder-verified.log`。补充新解码会话的画面绑定后，实际双向切换通过，见 `device-decoder-final.log`。最终仅调整诊断显示顺序和间距后再次通过 `device-decoder-ui-final.log`。已检查最终 `decoder-default-info.png`、`decoder-sync-info.png` 截图。

片源帧率来自 Media3 识别到的格式信息，不代表实时呈现帧率；掉帧来自实际解码计数器，每秒采样，不必等待累计到通知阈值才显示。新媒体或模式切换重置计数，旧播放器回调通过会话标识隔离。

## 正式安装包

0.7.17 覆盖升级至 0.7.18 成功，versionCode 由 18 升至 19，首次安装时间保持不变；正式包冷启动首页和设置检查通过，见 `release-smoke.json`。

APK v2 签名及 16 KB 对齐检查通过，见 `signature.txt`、`alignment.txt`。证书 SHA-256 沿用 `e2f23fa339cb0bf960ab61d5800d4e7e57225bcc0b5f63dbd2bd1f3485630fea`。

- 交付文件：`/gdrive/网盘融合客户端/简盘-0.7.18-release.apk`。
- 大小：96402699 字节。
- APK SHA-256：`79b9fb418951baf40b131ebe683fc68616b177dd6dd8080f3bf1cacb183d5893`。
- 写入后读回大小及 SHA-256 核对一致，见 `delivery.json`。

## 验证范围

模式切换与诊断使用模拟器上的实际 Media3 / MediaCodec 播放测试片源验证，HTTP 回归使用本机 HTTPS 模拟服务。未在红米 K60 Pro / Android 17 真机或用户的 4K H.264 问题视频上验证，不能据此断定强制同步队列是原卡顿根因，也不宣称已经解决该片源的卡顿。

此版本提供可切换模式及诊断数据以便对照；原有缓冲参数、原画优先顺序及转码选择保持原策略。源码、文档、测试与中间文件留在工作目录，`/gdrive` 只交付完成构建和上述运行验证的 APK。
