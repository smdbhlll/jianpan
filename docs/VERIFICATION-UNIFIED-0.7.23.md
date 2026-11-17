# 简盘 0.7.23 验证

日期：2026-11-17。正式包名 `dev.jianpan.unified`，versionCode 24。证据位于 `verification/unified-0.7.23/`。

## 构建与检查

最终源码执行 `testDebugUnitTest assembleDebug assembleDebugAndroidTest assembleRelease lintRelease` 全部成功，见 `build-final.log`。148 项单元测试通过，0 失败、0 错误、0 跳过；Lint 为 0 错误、102 警告，与上一版相同。`git diff --check` 通过，汇总见 `checks.json`。

APK v2 签名和 16 KB 对齐检查通过，证书 SHA-256 保持 `e2f23fa339cb0bf960ab61d5800d4e7e57225bcc0b5f63dbd2bd1f3485630fea`，见 `signature.txt`、`alignment.txt`。

## 窗口高度与取消耗时

增加两项设备回归测试。使用原版本实际复现提交时窗口由 `880 × 1480` 增高至 `880 × 1491`，见 `device-baseline.log`、`bounds-baseline.json`。测试在后台暂时占用任务存储锁，保证可以观察到等待保存的状态，不修改正式包逻辑。

修复后同一条件下，排队前后窗口均为 `880 × 1480`，正文不增加提交进度条，确认按钮原位置显示圆形进度。测试释放存储锁后继续核对任务持久保存、窗口关闭及模拟服务只接收一次提交，见 `bounds-final.json` 和 `submitting-final.png`。已查看该截图，确认没有正文进度条及窗口增高。

取消测试使用原始触摸事件注入，不把 UIAutomator 的等待空闲时间计入结果；从点击到观察到弹窗视图移除，最终三个样本为 **63、111、73 毫秒**，均低于测试上限 250 毫秒。每次取消后返回系统设置来源应用，提交记录数量保持。见 `cancel-final.json`。原版本在该模拟器的样本为 157、232、145 毫秒，未在模拟器复现用户设备约 1 秒的关闭延迟。修复让 Compose 先实际销毁弹窗，再请求系统结束外部任务，并取消该窗口的退出动画，避免把可见弹窗保留到任务退出阶段。

## 交互与正式包回归

Android 16 / API 36 模拟器完整执行 `ExternalMagnetRoutingTest` 和 `PostFilterFlowTest`，最终 `OK (22 tests)`，见 `device-final.log`、`device-results.json`。

覆盖 magnet / ed2k 外部注册、分享与选中文字、未登录链接保留、窗口重建、重复唤起及切换链接、错误提示、取消返回来源应用，以及后台提交、持久化、目录与账号隔离、原磁力完成后整理和分享转存流程。保存完成后仍先确认任务已进入后台队列，再关闭窗口；没有改为提前关闭或自动重复提交。

正式包从 0.7.22 覆盖升级到 0.7.23 成功，首次安装时间保持；实际检查首页、系统隐式 ed2k 路由、文字分享、选中文字、主页转发、非法链接、magnet 表单及取消返回来源窗口，见 `release-smoke.json`、`release-smoke.log` 和正式包截图。

## 交付与验证边界

- 安装包：`/gdrive/网盘融合客户端/简盘-0.7.23-release.apk`。
- 大小：96468311 字节。
- SHA-256：`c08e70dd63e9bf164fd4d03b39ee86767cb724abf92df9d263526a9c035e36d5`。
- 云端上传、哈希及挂载路径读回核对记录为 `remote-upload.log`、`remote-delivery.json`、`delivery.json`。

源码、文档、测试脚本和中间文件保留在工作目录，`/gdrive` 仅交付上述构建及运行验证后的最终 APK。

已按要求停止模拟器、ADB 服务及 Gradle / Kotlin 编译进程；核对无相关进程残留，见 `gradle-stop.log`、`process-stop.json`。

耗时和窗口尺寸来自当前 API 36 模拟器，未在用户手机或其他 Android 版本实测；不能将这些毫秒数视为所有设备的性能保证。Android 10 至 13 的关闭动画兼容分支已通过编译及静态检查，未执行对应系统的运行测试。后台提交采用本机 HTTPS 模拟服务和合成会话，未使用真实 115 账号验证离线下载完成。
