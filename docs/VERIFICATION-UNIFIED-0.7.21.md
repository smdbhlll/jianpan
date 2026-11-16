# 简盘 0.7.21 验证

日期：2026-11-16。正式包名 `dev.jianpan.unified`，versionCode 22。证据在 `verification/unified-0.7.21/`。

## 构建与检查

`testDebugUnitTest assembleDebug assembleRelease lintRelease` 全部成功，见 `build.log`。140 项单元测试通过，0 失败、0 错误、0 跳过；Lint 为 0 错误、102 警告。设备测试包最终构建见 `build-picker-stable.log`，结果为成功。`git diff --check` 通过，汇总见 `checks.json`。

新增 8 项加密测试覆盖两种网盘账号及 Cookie 属性还原、每次导出的随机性与明文不外露、错误密码、盐 / nonce / 密文篡改、版本或迭代参数异常、过短密码与账号数量上限、跨网盘或伪造域名、过期或不完整登录，以及文件读取大小上限。

## 播放回退

5 项 Media3 依赖恢复至 0.7.17 使用的 1.10.1。115 渲染工厂恢复强制同步队列；窗口刷新率请求、解码模式切换和卡顿自动转码代码及对应入口已移除。播放线路、缓冲、请求头、HDR 策略与手动操作恢复 0.7.17 行为。相较 0.7.17 仅保留诊断状态隔离、帧率与计数器采集、显示刷新率读取及信息窗口的显示和滚动。

模拟器实际解码 H.264 / AAC 测试片，检查实际适配器为 `SynchronousMediaCodecAdapter`，窗口 `preferredDisplayModeId` 为 0，片源帧率、时间戳帧率、送显帧率及系统报告刷新率均能采集。运行日志 `media3-runtime.log` 确认 `AndroidXMedia3/1.10.1`。已查看 `rollback-video-info.png`：测试片片源与时间戳均为 24 fps，送显 23.0 fps，系统报告 60 Hz，掉帧 0；该截图不代表用户的 4K 片源或红米设备表现。

## 登录备份实际运行

Android 16 / API 36 模拟器上共 9 项不同设备测试通过。新增备份与回退批次 `device-backup-rollback-verified.log` 为 `OK (4 tests)`，原有登录和播放回归 `device-regression.log` 为 `OK (5 tests)`。

- 两种网盘的合成登录会话经密码加密后还原，检查账号绑定标识、Cookie 值与域名 / 属性保持；使用新的 SessionStore 实例确认本地 AndroidKeyStore 加密后的会话可以重新加载，偏好中的密文不含原 Cookie 值。
- 已有账号再次导入时跳过，原账号 Cookie 不变，当前活动账号不变。多账号数据中任一账号校验失败时，账号列表保持原样。
- 在实际备份页面输入密码，验证确认密码不一致时阻止导出；使用系统 DocumentsUI 选择 Downloads 保存备份。删除测试账号后，通过系统文件选择器读取同一文件；错误密码不会添加账号，正确密码成功恢复。测试备份仅使用合成凭据，完成后清理测试账号及文件。
- 正式回归覆盖 Cookie 特定域名优先与重复去除、百度原画及下载请求头、HTTP 失败后的 HLS 回退、多音轨 / 内嵌字幕及关闭、退出播放后通知和会话释放。

已查看 `login-backup-import.png`，记录成功导入结果及统一主题。初次设备脚本误定位到只读语义标签，随后遇到系统选择器重建导致失效节点；修正测试输入定位和节点重取后，最终完整批次通过。上述调整仅涉及测试脚本，正式包源码未在构建后修改。

## 正式包与交付

0.7.20 覆盖升级至 0.7.21 成功，versionCode 从 21 升至 22，首次安装时间保持。首页、设置及新备份入口和页面检查通过，见 `release-smoke.json` 与正式包截图。APK v2 签名和 16 KB 对齐检查通过，证书 SHA-256 沿用 `e2f23fa339cb0bf960ab61d5800d4e7e57225bcc0b5f63dbd2bd1f3485630fea`。

- 交付文件：`/gdrive/网盘融合客户端/简盘-0.7.21-release.apk`。
- 大小：96468255 字节。
- APK SHA-256：`34305148d26f0143c67f2a1e339b097d15cfe0c8b36b69b135bd78e6ef5ec117`。
- 交付核对记录见 `delivery.json`。

已关闭模拟器并停止 Gradle / Kotlin 编译进程，无对应进程残留，见 `process-stop.json`。回退前源码保存在当前工作目录的验证目录中，源码、文档及中间产物均留在工作目录，`/gdrive` 仅交付通过构建与上述运行验证的最终 APK。

## 验证边界

未在红米 K60 Pro / Android 17、用户问题片源、真实网盘账号或另一台物理设备上验证。本次确认的是播放策略回退、详情保留、密码备份及系统选择器流程，不宣称修复先前的原画卡顿，也不保证已经在服务端失效的 Cookie 能恢复登录。备份格式不依赖导出设备的 AndroidKeyStore 密钥；真实跨手机登录效果仍需实测。
