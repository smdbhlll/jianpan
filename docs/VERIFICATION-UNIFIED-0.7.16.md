# 简盘 0.7.16 验证

日期：2026-11-16。正式包名 `dev.jianpan.unified`，versionCode 17。证据保存在 `verification/unified-0.7.16/`。

## 构建和自动检查

`testDebugUnitTest`、`assembleDebug`、`assembleDebugAndroidTest`、`assembleRelease`、`lintRelease` 均成功，见 `build.log`。120 项单元测试全部通过，0 失败、0 错误、0 跳过。Lint 为 0 错误、99 警告，与上一版相同。

新增 11 项分享兼容测试覆盖网页认证拒绝后的公开读取及 App 读取、子目录沿用成功接口、分享响应不能清空原 Cookie、分享错误不等同于主会话失效、提取码和安全验证保留原意、转存仅在明确认证拒绝后切换一次、结果未知或部分失败不重复提交，以及分享分页完整性检查。

## Android 模拟服务验证

Android 模拟器的 4 项相关场景通过，分别记录在 `device-auth.log`、`device-share-isolated.log`，每批均为 `OK (2 tests)`。

- 网页及匿名分享读取拒绝，并返回删除 UID 的 Cookie 响应；App 接口成功读取和转存。原 CK 保持不变，后续文件夹请求仍通过鉴权。
- 所有分享接口均拒绝时，界面显示分享专用错误，不显示“CK 已失效”。账号、会话及原 Cookie 保持不变，后续文件夹和媒体 HTTP 请求仍通过鉴权。
- 百度及 115 应用内输入分享链接后均能打开目录选择器。取消不改变保存位置；确认并重建界面后仍保留所选目录，实际转存请求带有对应的目标 `path` 或 `cid`，云下载默认目录保持原值。

目录选择测试首轮有 1 项因不同测试服务共用了同一模拟账号的目录缓存而失败，见 `device-share-regression.log`。在测试 Fixture 初始化时隔离目录缓存后，两项均通过，见 `build-device-isolation.log`、`device-share-isolated.log`；该调整仅涉及测试。

媒体检查使用测试 MP4 文件，验证原 Cookie 对应的 HTTP 200 响应及 MP4 字节读取。此项没有启动 Media3 播放器，不代表视频播放端到端验证。

## 正式安装包

0.7.15 覆盖升级至 0.7.16 成功，versionCode 由 16 升至 17，首次安装时间保持不变。首页、设置和百度及 115 外部网页分享唤起均通过，见 `release-smoke.json`。外部链接测试先模拟用户允许域名，再发起未指定包名的 ACTION_VIEW；域名关联仍受系统及用户设置控制。

APK v2 签名及 16 KB 对齐检查通过，见 `signature.txt`、`alignment.txt`。沿用证书 SHA-256 `e2f23fa339cb0bf960ab61d5800d4e7e57225bcc0b5f63dbd2bd1f3485630fea`。

- 交付文件：`/gdrive/网盘融合客户端/简盘-0.7.16-release.apk`。
- 大小：96353543 字节。
- APK SHA-256：`75019d852eae3eced611ddc719ef32d72372fa874c5d94587dd91b054b0cc9f7`。
- 写入后读回核对大小及 SHA-256 均一致，见 `delivery.json`。

## 验证范围

分享读取、兼容接口切换、转存及拒绝后会话保留均使用本机 HTTPS 模拟服务完成验证。未使用用户真实 CK 或真实分享复现服务端故障，未验证实体手机上的真实账号权限及风控。该版本修复客户端将分享认证错误误报为整个 CK 失效的处理，并增加兼容接口；不能据此保证所有账号和分享均能读取、转存。

源码、测试、文档及构建中间文件保留在工作目录，`/gdrive` 仅交付完成构建和模拟器运行验证的正式 APK。
