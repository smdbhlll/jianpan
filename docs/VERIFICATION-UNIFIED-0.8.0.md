# 简盘 0.8.0 验证记录

日期：2026-11-17。分支：`refactor/ui-refresh`。正式包名 `dev.jianpan.unified`，versionCode 25，versionName `0.8.0`。证据保留在 `verification/ui-refresh/`。

## 构建与静态检查

最终应用源码执行 `testDebugUnitTest assembleDebug assembleDebugAndroidTest assembleRelease lintRelease`，构建成功，见 `build-verified.log`。测试步骤最后调整后单独重建测试 APK，见 `build-final-tests.log`。

- 单元测试 148 项通过，0 失败、0 错误、0 跳过。
- Lint 为 0 错误、102 警告，与 0.7.23 相同。
- APK v2 签名验证通过。证书 SHA-256 保持 `e2f23fa339cb0bf960ab61d5800d4e7e57225bcc0b5f63dbd2bd1f3485630fea`，见 `signature.txt`。
- APK 的 16 KB 对齐检查通过，见 `alignment.txt`；`git diff --check` 通过。

## 设备与界面回归

在本轮单独创建的 Android 16 / API 36 模拟器 `jianpan_ui_refresh` 上验证；未使用其他项目的模拟器。默认分辨率 720 × 1560、280 dpi，并覆盖 360dp 窄屏、1.5 倍字体及 1600 × 1200 / 160 dpi 平板窗口。

本轮相关的 **19 个不同设备用例均通过**。`device-verified.log` 记录其中 18 项通过；目录恢复用例按系统提示和播放器控件的实际返回流程调整测试步骤后，单独执行通过，见 `device-playback-return.log`。逐项最终结果合并在 `checks.json`，并非将首次执行的失败记录删除或记作通过。

覆盖范围包括：

- 文件与文件夹浏览、两行长文件名、下拉刷新及刷新失败后保留内容。
- 长按多选、取消多选、底栏操作、批量删除及服务端未实际删除时的错误处理。
- 搜索历史管理、文件类型筛选、目录排序与子目录继承、排序重建和持久化。
- 传输暂停、继续、错误、完成、导出入口，未知大小的不定进度和已知大小百分比，移除确认及分类页签重建恢复。
- 百度与 115 多账号切换、加密会话保留、主题白 / 暗 / 跟随系统及重启保留。
- 大字体和窄屏上的主要操作可见，平板内容宽度受限且居中。
- 播放时主页被销毁后，返回恢复原来的子目录、文件列表、滚动索引和偏移。

早期目录恢复测试在本版和重构前 `d4f157c` 都遇到模拟器首次全屏教程，见 `device-baseline.log`、`return-after-destroy-failure.png`。测试现在关闭系统教程，并在 Media3 先消费返回键隐藏控件时继续返回；没有修改播放器生产逻辑。筛选测试等待菜单关闭后的工具栏出现，避免直接访问尚未出现的节点。

已查看文件列表、设置、传输、深色、多选、大字体和平板的实际截图。`ui-preview.png` 为其中四张截图的拼图；截图内的“林间的云”、文件和任务均由测试 APK 提供，不是真实网盘资料。截图位于 `screenshots/ui-refresh/`。

主要文字配色的静态对比度结果见 `contrast.json`，检查范围见 [UI 设计约定](UI-REFRESH-0.8.0.md)。

## 验证边界

UI、目录操作和账号切换使用测试 APK 的合成会话及本机模拟服务；正式包运行检查不使用真实登录信息。未验证真实百度 / 115 账号的登录、远程上传下载、云下载权限或服务端风控。本轮未修改网盘协议、播放内核及任务持久化逻辑。Android 10 至 15 和实体手机未在本轮执行运行测试。

## 正式包安装与升级

签名正式包在同一独立模拟器上从 0.7.23 覆盖升级至 0.8.0 成功，versionCode 从 24 增至 25，首次安装时间保持；升级前选择的深色主题保留。实际检查首次连接页、设置、账号菜单、传输空状态与搜索开关，切换为浅色后结束进程并重启，浅色设置仍保留。见 `release-smoke.json`、`release-upgrade.json`、`release-smoke-final.log` 和 `release-*.png`。这些检查使用正式 APK，没有向正式包注入测试账号或模拟文件。

## 最终成果

- APK：`/gdrive/网盘融合客户端/简盘-0.8.0-release.apk`。
- 大小：96501075 字节。
- SHA-256：`d37d13a722a11acb197674f0dc2bbea57baa69aec412993867968d4cff47e941`。
- 云端文件大小、MD5、SHA-256 已核对，见 `artifact.json`、`remote-delivery.json`、`remote-upload.log`。

`/gdrive` 仅交付完成构建与运行验证的 APK；源码、设计约定、截图、测试脚本、日志与中间文件均保留在工作目录。
