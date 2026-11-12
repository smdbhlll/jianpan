# 0.6.1 验证记录

验证日期：2026-11-12。设备：Android 16 / API 36 模拟器。

## 已执行

- 29 项单元测试全部通过，包括取消后的旧下载响应不得截断新下载文件的回归。
- 18 项设备测试全部通过，覆盖以下场景：
  - 返回按钮、停止按钮、系统返回后，媒体通知消失且媒体控制器断开；停止和系统返回包含开启后台播放的情况。
  - 播放线路尚未返回时，播放器已按横屏打开；横屏及竖屏视频均实际解码并调整方向，未增加尺寸预取请求。
  - 无效 Cookie 失败后恢复状态结束；图片请求保留验证通过的请求头；更换账号后同路径的新文件替换旧视频。
  - HTTPS 原画播放、播放时 403 后降级至 HLS、实际下载 Worker、系统目录选择及授权、直接写入文档、暂停续传和同名文件保护。
  - 播放手势、仅音频、后台播放、锁定，以及目录、缓存、搜索和传输界面回归。
- `assembleRelease lintRelease` 成功。Lint 为 0 个错误、79 个警告。
- `apksigner verify --print-certs` 成功；与 0.6.0 使用相同签名。
- 对模拟器已安装的 0.6.0 执行 `adb install -r`，返回 `Success`；安装后版本为 0.6.1 / versionCode 7，首次安装时间保持不变。
- 正式包冷启动返回 `Status: ok`；UI 层级包含登录入口、首页、传输、设置。
- 最终 APK 已复制至 `/gdrive/百度网盘客户端/简盘-0.6.1-release.apk`，读回 SHA-256 与构建产物一致。

## 测试隔离与重现

设备测试通过工作目录中的初始化脚本将 debug 包名设为 `dev.jianpan.verification`，避免与发布签名的已安装应用冲突：

```bash
./gradlew -I verification/v0.6.1/test.init.gradle testDebugUnitTest connectedDebugAndroidTest --console=plain
./gradlew assembleRelease lintRelease --console=plain
```

该初始化脚本只为 debug 构建设置 `applicationIdSuffix = '.verification'`。

首次全集运行发现旧 UI 测试硬编码发布包名、未等待 Compose 更新。修正资源查询为实际包名、等待异步更新后重跑全部 18 项通过；未跳过测试。日志、测试结果、截图和上版 APK 均保留在工作目录 `verification/v0.6.1/`。

## 校验

- APK SHA-256：`d6c20aa071f39b15bedc6135fbb7fd3c7301e50df67d28f5d5579e99a95a4727`
- 签名证书 SHA-256：`e2f23fa339cb0bf960ab61d5800d4e7e57225bcc0b5f63dbd2bd1f3485630fea`

## 验证范围

播放及网络回归使用本地媒体、模拟 HTTPS 服务和测试账号数据。已验证模拟器上的真实解码、服务/通知生命周期、文件写入、安装及启动；未使用真实百度账号完成线上端到端测试，也未覆盖厂商真机系统。
