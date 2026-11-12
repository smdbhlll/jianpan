# 0.6.3 验证记录

日期：2026-11-12。环境：Android 16 / API 36 模拟器。

## 本次验证

- 实际触屏左右滑动可快退、快进；长按倍速、上下调亮度/音量和点击显隐控件的回归通过。
- 后台播放原先关闭或开启时，分别验证仅音频临时启用后台播放、退出仅音频后还原原设置。
- 加载提示使用深色背景、白色文字和浅蓝进度指示；截图检查通过。横屏、竖屏均验证左上角返回按钮及顶部操作单行排列。
- 模拟 HTTPS 缩略图服务检查 Cookie、User-Agent 和 Referer；延迟封面响应时视频仍可先播放。系统通知图像像素与测试缩略图一致；后续视频无缩略图或请求返回 404 时不沿用上一视频封面。
- 返回退出播放清理通知、后台播放、锁定、自动方向和控件隐藏后不重新弹出等既有回归通过。

## 结果

- 完整回归：29 项单元测试、22 项设备测试，0 失败、0 错误、0 跳过。
- `assembleRelease lintRelease` 成功；Lint 为 0 错误、79 警告。
- 正式包签名校验通过，与 0.6.2 一致。
- 已在安装 0.6.2 的模拟器上执行 `adb install -r`，返回 `Success`。升级后为 0.6.3 / versionCode 9，首次安装时间保持 `2026-11-12 06:31:18`。
- 正式包冷启动 `Status: ok`，UI 验证包含首页、传输、设置。
- APK 已写入 `/gdrive/百度网盘客户端/简盘-0.6.3-release.apk`，读回 SHA-256 与构建文件一致；该目录 `SHA256SUMS.txt` 已更新并保留历史版本记录。

APK 大小：31,540,528 字节。

APK SHA-256：`b1f5a687e0429b2f5cb842aa968ba744e842962e8abd060802925743e4a6b4c8`

证书 SHA-256：`e2f23fa339cb0bf960ab61d5800d4e7e57225bcc0b5f63dbd2bd1f3485630fea`

## 重现命令与证据

```bash
./gradlew -I verification/v0.6.3/test.init.gradle testDebugUnitTest connectedDebugAndroidTest --console=plain
./gradlew assembleRelease lintRelease --console=plain
```

初始化脚本只将 debug 包名改为 `dev.jianpan.verification`，避免覆盖正式应用。日志、测试 XML、安装和启动结果、交付校验结果保留在工作目录 `verification/v0.6.3/`。初次水平手势测试因模拟事件与播放器就绪时机失败，改为等待播放就绪后使用实际屏幕滑动，针对性测试和完整回归均已通过。

截图：`loading.png`、`player-landscape.png`、`player-portrait.png`、`notification.png`。通知测试使用纯红色测试封面，Android 系统媒体卡片按系统规则呈现封面及其派生背景色。

播放与网络测试使用本地媒体和模拟服务；未进行真实百度账号或厂商真机端到端验证。
