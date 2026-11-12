# 简盘 0.6.0 验证

- Android 16 / API 36 模拟器完整 instrumentation suite：14 项通过。包括手机和平板文件浏览、工具菜单收纳、目录冷启动缓存、搜索历史、播放控制、远程 HTTPS 播放/下载及会话测试。日志 `verification/v0.6.0/full-suite-rerun.log`。
- 新增方向测试检查视频元数据已读取、播放仍处于首帧缓冲且尺寸未解码时，横屏和竖屏 Activity 均已请求并显示正确方向；随后两种视频都实际解码。另在 2560×1600 平板尺寸下重复通过。日志 `tablet-orientation.log`。
- SAF 下载端到端测试在 Android 16 系统目录选择器授权目录，下载 1 MiB 文件；验证暂停后目标文档保留部分内容、恢复请求使用 Range、完整字节与 MD5 一致、同名旧文件内容不变、文件夹层级及空文件夹保留。日志 `download-test4.log`。
- 排序/搜索/UI 测试覆盖名称/时间/大小各自的升降序、文件夹置顶、长按操作面板、搜索结果多选、搜索关闭后恢复原目录索引和像素偏移。完整结果位于 `full-suite-results/`。
- 单元测试 28 项通过，包含新增排序方向断言。`assembleRelease` 与 `lintDebug` 均成功；Lint 无错误，保留既有警告。日志 `build-final.log`、`lint.log`。
- 最终 release APK 已在 Android 16 模拟器安装并冷启动进入首页；系统报告 versionCode=6、versionName=0.6.0，发布证书 SHA-256 为 `e2f23fa339cb0bf960ab61d5800d4e7e57225bcc0b5f63dbd2bd1f3485630fea`，与既有 release 相同。
- 大屏可由系统选择以兼容窗口展示竖屏 Activity；测试断言的是 Activity 的方向和轨道，不能保证所有厂商系统都旋转整个物理屏幕。Android 16 的方向兼容属性参见 https://developer.android.com/about/versions/16/behavior-changes-16#large-screens 。
- 设备验证使用本地 HTTPS 模拟服务及 Android 16 AVD，不使用真实百度账号、厂商手机或真实网盘数据；各百度账号的线路权限和 CDN 行为仍需在实际账户中确认。
