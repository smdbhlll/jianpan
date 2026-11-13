# 简盘115 0.1.2 验证记录

日期：2026-11-13。包名 `dev.jianpan.cloud115`，versionCode 3，最低 API 29，目标 API 36。只使用 CK 登录。

## 本次功能

- 播放器顶部增加「音轨与字幕」。按 Media3 当前线路提供的实际轨道列出音轨、字幕、语言和格式，标记当前选中项，提供自动选择与关闭字幕，不支持的轨道禁用。切换使用轨道覆盖参数，保留播放位置和仅音频模式。
- 115 底栏改为「首页 / 磁力搜索 / 传输 / 设置」。搜索为 Scaffold 内独立页面，关键词、来源和结果由 ViewModel 持有，切换底栏不会重新搜索。支持页面内添加磁力、复制结果和保存到 115。
- 115 构建单独注册 `magnet:` 的 `ACTION_VIEW` 与文字选择的 `ACTION_PROCESS_TEXT`，继续支持 `ACTION_SEND` 分享文字。冷启动及已打开应用都可带入磁力，支持单条十六进制或 Base32 BTIH 哈希；无效或多条不同链接会报错。外部请求打开云下载表单，登录后选择目录并提交，不自动重复提交。
- 待下载链接在 CK 登录、页面重建时保留；同一链接再次唤起会重新填入新表单。百度构建保持三个底栏入口，并不注册磁力处理器。

## 功能验证

- 55 项 JVM 单元测试通过，0 失败、0 错误、0 跳过，包括新加的分享文字/BTIH 哈希导入、无效链接、多个链接与过长输入的验证。
- Android 16 / API 36 模拟器上 8 项 115 测试全部通过。测试原始结果与日志位于 `verification/115-0.1.2/unit-results/`、`device-results/` 和 `feature-tests.log`。
- 使用合成 Matroska 视频，包含 H.264 视频、两条不同频率的 AAC 音轨，以及英语、中文字幕各一条。实际启动 Media3 解码，切换第二条音轨，核对选择结果；随后切换两条字幕，检查真正解码输出的文字，关闭字幕后确认字幕输出已清空。切换没有重置播放位置，也没有覆盖仅音频设置。截图为 `jianpan-multi-subtitles.png` 和 `jianpan-track-menu.png`。
- HTTPS 模拟站点与模拟 115 接口的界面流程验证了底栏排列、搜索、切换传输页后返回并保留结果与关键词，且没有重复发起搜索；结果可提交到云下载。
- 外部磁力通过 Android 隐式 Intent 解析并冷启动；未登录时从云下载表单打开 CK 登录，登录成功后原链接仍保留。再验证不同链接、同一链接的重复唤起以及表单重新填入，核对提交次数，确认没有因为外部唤起自动重复提交。
- 单独测试了浏览器链接、选中文字中的裸哈希、分享文字中的 magnet、无效磁力、旋转后恢复待下载链接，以及已关闭表单在重建后不被旧 Intent 重新打开。
- 原有 CK 加密保存、媒体请求鉴权、真实 Media3 普通 MP4 解码、WorkManager 下载、模拟上传中断续传、云下载任务查询及 HDR 设置持久化继续通过。
- 8 项百度版回归通过：会话作用域、目录/文本/缩略图缓存、原文件播放及后台下载、转码回退、后台音频与锁定、竖屏解码与播放控件、退出清理，以及不注册磁力处理器。结果位于 `baidu-device-results/` 与 `baidu-regression.log`。
- `assembleRelease lintRelease` 通过，Lint 0 错误、84 警告。APK v2 签名验证通过，与 0.1.1 证书一致。正式包从已安装的 0.1.1 覆盖升级到 0.1.2，并成功冷启动。
- 正式包实际检查了四个底栏入口、独立搜索页，以及系统解析外部 `magnet:` 后带入云下载表单；没有真实 CK，也没有向真实 115 提交测试任务。实际联网在模拟器正式包内搜索“Ubuntu”，BTSOW 返回并显示 30 条结果，记录位于 `release-live-search.json` 与界面截图 `release-search-live.png`。该网络验证来自当前服务器环境。

## 验证边界

视频验证使用模拟器上的合成 AAC / SubRip 多轨文件，真实 115 接口使用本地 HTTPS 模拟响应。没有开发环境中的真实 115 CK，也没有红米 K60 Pro / Android 17 实机验证；不据此承诺全部封装、音频或字幕编码都能解码。轨道选择只能选择当前线路实际提供的内容，转码可能减少音轨或去掉字幕，原文件通常更完整。

本次没有改变此前的 HDR / DV 系统解码与 SDR 映射方式，也没有新增通用软件杜比映射器。实际杜比输出仍依赖设备与片源。中国大陆网络直连能力未实测。

## 重现

```bash
./gradlew -I verification/v0.6.3/test.init.gradle -Pcloud115=true \
  testDebugUnitTest connectedDebugAndroidTest \
  -Pandroid.testInstrumentationRunnerArguments.class=dev.jianpan.TrackSelectionTest,dev.jianpan.ExternalMagnetRoutingTest,dev.jianpan.Cloud115FlowTest

./gradlew -Pcloud115=true assembleRelease lintRelease
```

源码、合成测试视频、测试记录和截图保留在工作目录；`/gdrive` 仅交付最终通过构建与安装检查的 APK。

## 最终交付

- APK：`/gdrive/115网盘客户端/简盘115-0.1.2-验证版.apk`。
- 大小：32,355,354 字节。
- SHA-256：`2ac6526dd1f05597ccd6c72d2318e174529a88577bbca9adf0641b0ad75397aa`。
- 证书 SHA-256：`e2f23fa339cb0bf960ab61d5800d4e7e57225bcc0b5f63dbd2bd1f3485630fea`。

最终 APK 写入 `/gdrive` 后读回大小及 SHA-256，与构建文件完全一致，记录保存在 `verification/115-0.1.2/delivery.json`。没有向 `/gdrive` 写入源码、文档、脚本、测试视频或中间产物。
