# 简盘115 0.1.0 验证记录

日期：2026-11-13。安装包名称「简盘115」，包名 `dev.jianpan.cloud115`，最低 API 29、目标 API 36。115 版与现有百度版使用不同包名，可独立安装。登录方式仅 CK。

## 通过的检查

- 43 项 JVM 单元测试通过，0 失败、0 错误、0 跳过，其中 13 项为新增 115 接口/协议检查。覆盖文件与目录的 ID 差异、大整数 ID 持久化、分页、目录错位和不完整响应、HTML 登录页、CK 失效、操作拒绝、磁力格式及目标目录参数、播放线路隔离、媒体域名与 HTTPS、分享解析等。
- 上传 AES 使用 OpenSSL 独立产生的已知答案校验；上传 token 使用 CRC 固定向量；OSS HMAC 使用 RFC 2202 向量。下载 RSA 验证仅覆盖本地请求封装与损坏响应拒绝，未取得真实 115 加密下载响应做互操作验证。
- Android 16 / API 36 模拟器上的 2 项 115 流程测试通过。检查 CK 输入入口、Keystore 加密落盘与重新读取、Cookie 作用域、HTTPS 目录浏览、文本预览、Media3 实际解码原文件，以及真实 WorkManager 前台下载任务完成写入和 SHA1 校验。
- 同一模拟服务还覆盖上传分片确认后中断、保留检查点、重新读取服务端分片并继续完成上传；原有分片没有重复传输，落盘结果经过核对。临时 OSS 密钥不进入检查点。
- 云下载测试验证磁力链接签名提交、目标目录和服务端任务列表，不包含公网资源搜索。模拟服务检查账号 Cookie 没有被发送到 CDN 或 OSS。
- 4 项百度版 Android 回归通过：Cookie 作用域、目录/文本/缩略图缓存、原文件播放与后台下载请求头、原文件失败后 HLS 回退。
- `assembleRelease lintRelease` 通过，Lint 为 0 错误、80 警告。APK v2 签名验证通过，证书与现有个人签名一致。
- 最终 release APK 实际安装返回 `Success`，冷启动返回 `Status: ok`。再次读取 UI，确认首页仅提供「使用 CK 登录 115」，传输和设置页面可打开，设置仅提供 CK 登录/更换账号。

## 未验证的范围

**没有使用真实 115 CK，没有真实 115 账号端到端验证，也没有中国大陆运营商网络实测。不能据模拟测试称为完整可用。**

文件管理、分享、上传、下载、转码和云下载调用依赖 115 当前会话接口、账号权限和服务端响应；真实分享创建/转存、各类 CK 的设备兼容性、会员权益、服务器风控和上传凭证真实过期行为仍待联调。网络报错会呈现失败原因，接口响应不被当作已经完成真实业务。

站点清单中的色情资源搜索、聚合和导流未实现。当前磁力入口是粘贴单条 magnet 后提交到 115 云下载，并查询任务状态。

## 安装包

- 文件：`/gdrive/115网盘客户端/简盘115-0.1.0-验证版.apk`
- 大小：31,861,467 字节。
- SHA-256：`540ef470318e195c5d1b887fdbc2dab7f420a30970f2bf55c6f5e2607dc7ec85`。
- 证书 SHA-256：`e2f23fa339cb0bf960ab61d5800d4e7e57225bcc0b5f63dbd2bd1f3485630fea`。

仅 APK 交付到 `/gdrive`，源码、资料和测试记录留在工作目录。交付后读回 SHA-256 与构建文件比较；结果保存于 `verification/115-0.1.0/delivery.json`。

## 重现与证据

```bash
./gradlew -Pcloud115=true testDebugUnitTest connectedDebugAndroidTest \
  -Pandroid.testInstrumentationRunnerArguments.class=dev.jianpan.Cloud115FlowTest

./gradlew -I verification/v0.6.3/test.init.gradle connectedDebugAndroidTest \
  -Pandroid.testInstrumentationRunnerArguments.class=dev.jianpan.SessionProfileTest,dev.jianpan.BrowserCacheTest,dev.jianpan.RemotePlaybackTest

./gradlew -Pcloud115=true testDebugUnitTest assembleRelease lintRelease
```

日志与 XML 结果保留在 `verification/115-0.1.0/`：`final-tests.log`、`baidu-regression.log`、`final-build.log`、`unit-results/`、`device-results/`、`baidu-device-results/`。签名、安装和启动证据为 `signature.txt`、`install-release.txt`、`launch-release.txt`。最终界面截图为 `release-home.png`、`release-settings.png`，UI 文本也另存 XML。

调试过程中修正了测试侧 DNS 配置和 HTTP/2 Host 读取差异，替换了错误抄写的 HMAC 预期值；最终检查均通过。上述测试使用本地生成的假 CK、测试视频和模拟 HTTPS 服务，没有嵌入生产凭据或放宽 release 的 TLS 验证。
