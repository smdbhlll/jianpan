# 简盘融合版 0.7.1 云下载修复验证

日期：2026-11-13。包名 `dev.jianpan.unified`，versionCode 2，沿用 0.7.0 签名，可覆盖升级。

## 问题和修复

用户报告从外部导入磁力后提示“115 返回登录或验证页面，请检查 CK”，但视频可以播放。源码核对发现云下载把网页签名流程与 App SSP 提交接口混用：先访问 `115.com/?ct=clouddownload&ac=space`，再向 `/lixianssp/` 发送明文 `url/wp_path_id/sign/time`。网页会话返回 HTML 会在任务真正发出前失败；SSP 则要求 RSA 加密的 `data` 封装。这与播放使用不同接口，是能够确定的实现问题，不能仅凭用户描述认定整份 CK 失效。

本次移除网页签名预请求，提交和任务查询均使用 SSP 协议、对应 App UA 与加密请求体。解析外层和解密后的内层状态；错误响应保留 `error_msg` 信息。任务提交禁用重试、重定向并标记一次发送，避免网络中断及 `Retry-After` 触发无意重复提交。

云下载错误不清除当前账号；待提交磁力保留。只对提交结果不能确认的情形显示先刷新任务的提示，不再无差别追加“若请求超时”。

协议比对依据为工作目录已有的 p115client 参考文件 `/tmp/115-api-research/p115-client.py` 中 `_clouddownload_lixianssp_request` 和 `clouddownload_task_add_url`；`research/115/protocol/` 用于比对公开协议常量。另核对本地 nap511 的网页离线接口实现，确认网页签名与 App 加密提交不可混用。没有使用参考项目的账号或私有密钥。

## 验证

- 68 项 JVM 测试全部通过，无失败、错误或跳过。
- 新增模拟服务使用独立生成的测试 RSA 密钥，真正解开请求并核对动作、磁力、目录和版本；响应也按协议加密，客户端实际解密并读取分页和错误，不以“密文非空”代替协议验证。
- 覆盖缺失确认、HTML、损坏 JSON／密文、登录拒绝、安全验证、内层拒绝、分页、307 跳转、响应丢失及 503 `Retry-After: 0`。任务创建均核对请求次数，禁止自动重发。
- Android 16 / API 36 模拟器上 9 项 115／外部磁力测试全部通过。模拟网页接口返回 HTML 时，外部磁力与搜索保存仍可通过加密云下载接口提交到指定目录；核对当前 CK 在 HTTPS 云下载请求中的作用域。
- 模拟云下载提交返回验证页，验证仅发送一次、保留当前账号与磁力、重建不自动重交、任务刷新单独可用；保留上传续传、下载校验、原文件播放、HDR 设置和外部返回来源应用的回归。
- 第一轮 HDR 设置测试因列表滚动超过目标失败；调整等待及滚动步长后本轮 9 项完整复测全部通过。原始记录保留在 `initial-device-results/`，最终记录在 `device-results/`。
- `assembleRelease lintRelease` 成功，Lint 0 错误、91 警告。APK v2 签名验证通过，证书与 0.7.0 一致。

测试、构建与签名记录在 `verification/unified-0.7.1/`，主要为 `test-summary.json`、`final-tests.log`、`unit-results/`、`device-results/`、`release-build.log` 和 `signature.txt`。

## 验证边界

没有使用真实 115 CK，也没有复现用户手机收到的原始服务响应。以上确认的是协议修复、模拟服务端到端链路与模拟器运行情况，不能保证真实账号的云下载权限、当前风控、全部 CK 类型或厂商真机均正常。若修复后仍提示安全验证，应在 115 官方端确认云下载功能，按实际提示处理；不将可播放推定为云下载权限已经通过。

## 升级与最终交付

- 正式签名包从 0.7.0 使用 `adb install -r` 覆盖升级成功；首次安装时间保持，账号列表与暗色主题保留，冷启动正常。旧百度版及旧 115 版继续共存。
- 外部磁力窗口正常接收链接、独立显示，并在关闭后返回来源系统设置。证据见 `release-upgrade-smoke.json`、`release-upgraded-settings.png`、`release-external-window.png`。
- APK 大小 32,503,242 字节；SHA-256：`0ecd2622304cc25844906d5545a01dfceeb0fe6fecfdbeacfd3f6b3d503631d4`。
- 最终 APK：`/gdrive/网盘融合客户端/简盘融合版-0.7.1-release.apk`。写入后读回大小与 SHA-256 一致；详见 `delivery.json`。本次 `/gdrive` 仅新增此 APK。
