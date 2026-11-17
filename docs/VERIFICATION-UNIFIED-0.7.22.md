# 简盘 0.7.22 验证

日期：2026-11-17。正式包名 `dev.jianpan.unified`，versionCode 23。证据保留在 `verification/unified-0.7.22/`。

## 构建与检查

最终源码执行 `testDebugUnitTest assembleDebug assembleDebugAndroidTest assembleRelease lintRelease` 成功，见 `build-verified.log`。148 项单元测试通过，0 失败、0 错误、0 跳过；Lint 为 0 错误、102 警告，与上一版警告数相同。`git diff --check` 通过，汇总见 `checks.json`，单测 XML 已保留至 `unit-results/`。

新增 8 项单元测试覆盖 ed2k 的文件名、大小及 MD4 校验、中文和百分号编码、字面加号、超过 4 GiB 的大小、AICH / 分片哈希 / 来源扩展、分享文字提取、重复与混合链接、截断和非法字段，以及原 magnet / 裸 BTIH / Base32 行为。模拟接口实际解密提交报文，核对 `add_task_url`、完整 ed2k URL 与目录 ID；确认不传 BT 文件序号，服务端拒绝会报错且不自动重发。

## Android 实际运行

Android 16 / API 36 模拟器执行 `ExternalMagnetRoutingTest` 和 `PostFilterFlowTest`，最终结果 `OK (20 tests)`，见 `device-verified.log`、`device-results.json`。

- 系统解析 ed2k 的 `ACTION_VIEW` 到独立云下载窗口；冷启动、未登录、打开并取消登录、页面重建、重复唤起同一链接和切换另一链接均保留或更新表单，不自动添加任务。取消返回来源应用。
- `ACTION_SEND`、`ACTION_PROCESS_TEXT` 兼容系统传入的带样式 `CharSequence`。含 115 分享网址及 ed2k 的文字优先进入下载表单，无路由循环。非法或混合多条下载链接显示错误，不加入队列。
- 应用内通过「更多操作 → 115 云下载」粘贴 ed2k，确认后进入后台队列；本机 HTTPS 模拟服务收到完整 URL 及所选目录 `77`。
- 分别启用下载前、完成后两种磁力过滤模式，ed2k 均可直接确认；未读取 BT 清单、创建整理目录或删除文件，未保存磁力过滤快照和文件序号，账号原过滤设置保持。检查队列持久化和重复任务识别。
- 回归原 magnet 外部窗口、精确链接保留、默认目录隔离，以及磁力完成后整理、失败重试、账号隔离、已有任务核对、百度和 115 分享保存目录、115 分享接口兼容与会话保留。

首次设备批次在更换待下载链接后，ActivityScenario 因 Intent 变化而忽略窗口销毁事件，导致测试关闭阶段失败。已在测试收尾恢复启动 Intent，并更新重建后的 Activity 引用；最终完整批次通过。正式逻辑没有为测试关闭问题添加特殊处理。

已查看 `ed2k-manual.png`、`ed2k-confirm-before.png` 及正式包 `release-ed2k-external.png`，核对文件名、大小、目录、单文件过滤提示和确认 / 取消按钮。

## 正式包与交付

正式包从 0.7.21 覆盖升级至 0.7.22 成功，首次安装时间保持。通过系统隐式 Intent 实测 ed2k 注册、浏览器入口、文字分享、选中文字、主页转发、非法链接提示及 magnet 回归；取消后回到系统设置来源窗口。记录见 `release-smoke.json`、`release-smoke.log` 和正式包截图。

APK v2 签名和 16 KB 对齐检查通过；证书 SHA-256 沿用 `e2f23fa339cb0bf960ab61d5800d4e7e57225bcc0b5f63dbd2bd1f3485630fea`。

- 最终安装包：`/gdrive/网盘融合客户端/简盘-0.7.22-release.apk`。
- 大小：96468287 字节。
- APK SHA-256：`2123938dc9f9ce8a80ea04e46ae136eeeea7399d5e04b6c660177e82993dc939`。
- 上传、云端哈希及 `/gdrive` 读回核对见 `remote-upload.log`、`remote-delivery.json`、`delivery.json`。

源码、文档、测试脚本及中间文件保留在工作目录，`/gdrive` 仅交付经过上述构建及运行验证的最终 APK。

## 验证边界

云下载提交和后台处理使用本机 HTTPS 模拟服务及合成会话验证。未使用真实 115 账号提交 ed2k，未验证真实账号权限、风控、资源可用性及离线下载完成，也未在实体手机上验证。正式包实测覆盖升级、系统路由和表单交互；不将模拟服务接收等同于真实 115 下载成功。
