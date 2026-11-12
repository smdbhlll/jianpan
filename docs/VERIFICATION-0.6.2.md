# 0.6.2 验证记录

日期：2026-11-12。环境：Android 16 / API 36 模拟器。

## 问题与修复

轻点视频时，自定义手势先切换控件，再调用 `PlayerView.performClick()`，后者在 Media3 1.10.1 中也会切换控件，造成隐藏动画中重新显示。删除手势中的重复显隐操作，保留原生点击处理及无障碍事件。

新增的实际触屏测试在修复前失败：`再次轻点应隐藏控件，paused=false`。修复后播放中和暂停时各连续三轮唤出、隐藏成功，并在每次隐藏后等待 800 ms，确认动画结束后没有重新弹出。

## 结果

- 7 项针对性设备回归通过。
- 完整回归：29 项单元测试、19 项设备测试全部通过，0 个跳过；包含长按倍速、亮度手势、原生播放按钮、后台播放、锁定、退出通知及横竖屏播放。
- `assembleRelease lintRelease` 成功；Lint 为 0 错误、79 警告。
- 正式包签名校验通过，与 0.6.1 一致。
- 在已安装 0.6.1 的模拟器上执行 `adb install -r` 成功；安装版本为 0.6.2 / versionCode 8，首次安装时间不变。
- 正式包冷启动 `Status: ok`，界面包含首页、传输、设置。
- 已写入 `/gdrive/百度网盘客户端/简盘-0.6.2-release.apk` 并读回核验 SHA-256 与构建文件一致；已更新该目录的 `SHA256SUMS.txt`。

APK SHA-256：`0821d16b1ad1436761beb38fd0345940a603663fff1d073bfbc566fe2be075d4`

证书 SHA-256：`e2f23fa339cb0bf960ab61d5800d4e7e57225bcc0b5f63dbd2bd1f3485630fea`

## 重现命令

```bash
./gradlew -I verification/v0.6.2/test.init.gradle connectedDebugAndroidTest -Pandroid.testInstrumentationRunnerArguments.class=dev.jianpan.PlaybackTest,dev.jianpan.PlaybackRegressionTest --console=plain
./gradlew -I verification/v0.6.2/test.init.gradle testDebugUnitTest connectedDebugAndroidTest --console=plain
./gradlew assembleRelease lintRelease --console=plain
```

初始化脚本仅将 debug 包名设为 `dev.jianpan.verification`，避免覆盖正式应用。日志和复现结果保留在工作目录 `verification/v0.6.2/`。

播放与网络测试使用本地媒体及模拟服务；未进行真实百度账号或厂商真机端到端验证。
