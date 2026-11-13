# 简盘115 0.1.1 验证记录

日期：2026-11-13。包名 `dev.jianpan.cloud115`，versionCode 2，最低 Android 10 / API 29，目标 API 36；只使用 CK 登录。

## 本次变更

- 针对用户报告的原画 HTTP 403：原文件接口补齐时间戳，接口与媒体请求统一使用参考项目的完整 115 浏览器 UA。原文件 CDN 获得绑定当前会话、指定受信 HTTPS 主机的临时 Cookie 授权，预检、Media3 与下载复用该授权。跨主机重定向及 OSS 不继承 CK；退出或会话改变后旧授权失效。系统媒体会话仅携带不透明授权 ID。
- 针对转码解码失败：115 播放关闭异步 MediaCodec 队列并启用解码器初始化回退，保留原生 DV 信息与 SurfaceView。加入自动、原生 HDR / 杜比视界、系统 SDR 映射设置。视频信息展示实际解码器、片源、首帧、映射请求及解码器报告的输出传递函数；错误弹窗增加系统 codec 诊断码。
- 按用户后续确认的普通站点搜索范围，接入清单中的 BTSOW、磁力猫、Nyaa。支持来源切换、分页、最多 100 条、哈希去重、复制磁力和选择结果后提交到 115 云下载。磁力猫支持主备切换及最多四路详情请求。取消或关闭搜索会取消实际网络请求；搜索使用独立无 Cookie 客户端。

## 通过的检查

- 53 项 JVM 单元测试，0 失败、0 错误、0 跳过。包括媒体授权作用域与会话撤销、HDR 策略、搜索 JSON/HTML 解析、分页、去重、磁力猫编码和故障切换、验证页识别、跨域重定向拒绝，以及慢请求取消。
- Android 16 / API 36 模拟器上 3 项 115 测试通过。HTTPS 模拟媒体服务会对缺少 CK 的旧请求配置返回 403，再验证修复后的文本预览、Media3 实际解码和 WorkManager 下载；同时验证 OSS 和无关重定向不收到 CK。也覆盖上传中断续传、CK 加密保存、设置中的 SDR 模式持久化。
- 同一设备流程实际操作搜索界面，输入“Ubuntu Linux”、解析模拟站点结果、选择“保存到 115”、提交云下载，并核对服务端收到了任务。这是模拟站点与模拟 115 服务的界面联调。
- 4 项百度版 Android 回归通过：会话作用域、目录/文本/缩略图缓存、原文件播放与后台下载请求头、原文件失败后 HLS 回退。
- 搜索使用“Ubuntu”在当前服务器上实际联网验证：应用数据层解析 BTSOW 30 条、Nyaa 1 条、磁力猫 12 条；磁力猫包含详情页提取。主站 `clm10.xyz` 当时证书不匹配，备用站通过正常 TLS 验证；没有关闭证书校验。
- 最终 `testDebugUnitTest connectedDebugAndroidTest assembleRelease lintRelease` 通过。Lint 0 错误、82 警告。
- APK v2 签名验证通过，与 0.1.0 的个人签名证书一致。模拟器安装旧版交付包后，以 `adb install -r` 覆盖升级到 0.1.1，成功冷启动，并检查 CK 登录入口、设置和 HDR 模式弹窗。

## 验证边界

开发环境没有使用真实 115 CK，也没有红米 K60 Pro / Android 17 实机。用户反馈确认了旧版可以登录，以及原文件 403 和转码解码失败；上述模拟测试可以验证修复的授权链路，不能证明这两项实机故障已经解决。真实网盘原画、转码、会员权限、风控、上传、分享和云下载仍需实际账号联调。

HDR / DV 仅验证设置、策略与普通 SDR 视频解码，没有在 HDR / DV 屏幕上验证色彩、亮度或动态元数据。系统 SDR 映射需要 Android 12+ 与设备解码器支持；“已请求”不等于成功映射，解码器报告 SDR 输出也不是人工色彩校准。没有提供通用软件 DV / RPU 映射或承诺所有 Profile、封装。参考项目当前版本已明确移除自定义映射和 MPV。

搜索联网来自当前服务器，未测试中国大陆运营商直连；域名、证书、站点结构和搜索内容都可能变化。公网站点搜索成功不代表真实 115 已接收或完成某个下载；云下载提交仍通过已有确认界面，完成情况需查看任务列表与目标目录。

## 证据与重现

源码、原始资料和测试证据保留在工作目录。日志位于 `verification/115-0.1.1/`，包括 `final-checks.log`、`baidu-regression.log`、`live-app-search.log`、单元/设备 XML 结果、签名、升级安装与启动记录，以及 release 界面截图。公网查询快照位于 `research/115/magnet/`。测试与快照均没有生产凭据。

```bash
./gradlew -I verification/v0.6.3/test.init.gradle -Pcloud115=true \
  testDebugUnitTest connectedDebugAndroidTest assembleRelease lintRelease \
  -Pandroid.testInstrumentationRunnerArguments.class=dev.jianpan.Cloud115FlowTest

./gradlew -I verification/v0.6.3/test.init.gradle connectedDebugAndroidTest \
  -Pandroid.testInstrumentationRunnerArguments.class=dev.jianpan.SessionProfileTest,dev.jianpan.BrowserCacheTest,dev.jianpan.RemotePlaybackTest
```

## 最终交付

- APK：`/gdrive/115网盘客户端/简盘115-0.1.1-验证版.apk`。
- 大小：32,338,202 字节。
- SHA-256：`8b007017d61cb4bcd4bb7903d96516238f39cb82cb11acd1b5f8ab076dd6f5d3`。
- 证书 SHA-256：`e2f23fa339cb0bf960ab61d5800d4e7e57225bcc0b5f63dbd2bd1f3485630fea`。

只有通过构建、签名、升级安装和启动检查的 APK 写入 `/gdrive`；写入后读回大小及 SHA-256 与构建文件一致，记录保存在 `verification/115-0.1.1/delivery.json`。
