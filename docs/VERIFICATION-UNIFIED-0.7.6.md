# 简盘融合版 0.7.6 验证

日期：2026-11-13。正式包 `dev.jianpan.unified`，versionCode 7，最低 Android 10。功能使用方式见 [更新说明](CHANGELOG-UNIFIED-0.7.6.md)。证据保存在工作目录 `verification/unified-0.7.6/`。

## 构建与审查

- `assembleDebug`、`assembleDebugAndroidTest`、`testDebugUnitTest`、`assembleRelease`、`lintRelease` 成功。系统主题跟随后最终构建以 `system-theme-build.log` 为准，前一轮记录在 `final-build.log`。
- 84 项单元测试通过，0 失败、0 错误、0 跳过；原始 JUnit XML 保存在 `unit-results/`。
- Lint 0 错误、98 警告；比 0.7.5 多出的 3 条都是建议改用 KTX 的 `SharedPreferences.edit` 写法建议。一次构建发现 `BigInteger.longValueExact` 不兼容 Android 10／11，已改为范围检查后转换，最终 Lint 通过。
- 正则使用 RE2/J，输入长度和元数据解析有界限；原始 info 字节计算 SHA-1 并核对磁力，拒绝损坏、不匹配、过大、重复字段或无可下载文件的元数据。保留填充条目的原始索引，避免筛掉填充文件后编号偏移。
- 持久提交后才关闭外部窗口。提交结果不确定时不自动重发；重试需用户核对。后台请求绑定原会话，并在发出前重新检查账号；使用独立网络调度器，避免窗口退出取消后台提交。
- APK 包含 arm64-v8a、armeabi-v7a、x86_64、x86 原生库；arm64 ELF LOAD 对齐已核查为 16 KB。第三方许可证打包在 `assets/third-party-notices.txt`。加入元数据引擎后包体增大。

## 协议依据与单元验证

研究了 p115client 的 `clouddownload_task_add_bt` 与磁力转种子辅助流程，以及 libtorrent4j 的 metadata-only 实现。新版 SSP 接口允许 `info_hash`、`wanted`、`wp_path_id` 直接提交；`wanted` 是从 0 开始的文件索引。`torrent` 查询所用的种子文件 SHA-1 与磁力 info_hash 不同，本实现没有混用。

单元测试覆盖关键词条件组合、排除优先、文件名正则、恶意回溯表达式、单文件大小上下限／单位、自定义扩展名、关闭过滤、规则序列化，以及损坏清单拒绝。协议测试解开实际 RSA 请求，核对 `add_task_bt`、哈希、目录、精确的 `wanted=0,3`；空选择及服务端拒绝不会退回全量磁力提交。原有 HTTP／加密响应／错误处理用例继续通过。

参考源码快照保存在 `research/`。这提供协议实现依据，不等同于真实账号联调结果。

## Android 设备验证

运行 Android 16 模拟器，使用临时测试账号配置、本地 HTTPS 模拟服务与本地 BT 节点，没有真实网盘 Cookie。累计 17 项不同设备用例通过；重复运行及重启的两个阶段不重复计数，列表见 `test-summary.json`。

- 本地 TCP 节点实现 BEP 9 元数据交换，真正加载 libtorrent JNI，获取、校验及解析清单成功；收到元数据请求，正文 piece 请求为 0。见 `device-magnet-recheck.log`。
- 外部确认时刻意延迟服务器响应，窗口先销毁，后台随后提交精确选中文件；接受状态保存到磁盘。取消不发送；拒绝后手动重试成功，登录状态保留。
- 切换账号后，等待中的任务变为「等待原账号」，无提交请求；错误账号无法重试，切回原账号手动重试成功。见 `device-regression.log`。
- 筛选表单的错误提示、无效正则禁用确认、菜单多选、账号默认保存、其他账号隔离、Activity 重建保留草稿均通过。主题切换后等待动画结束再核对稳定截图。见 `device-ui-stable.log`、`filter-stable-LIGHT.png`、`filter-stable-DARK.png`。
- 额外在 320 × 640 dp、字体 1.3 倍下操作：展开的表单可滚动，正则输入、类型菜单、保存及确认／取消可用；排序二级菜单及子目录开关正常显示。见 `device-small-ui-verified.log`、`device-small-ui.log` 中排序用例的成功结果，以及 `filter-small-*.png`、`folder-sort-small/`。测试后恢复原分辨率、密度和字体。
- 根据用户补充要求，外部窗口始终跟随系统深浅色，包含 Compose 表单和原生窗口夜间资源。设备用例特意将主界面设置成与系统相反的主题，窗口打开期间切换系统主题，读取截图像素确认背景为对应的白色／深色，筛选草稿在系统触发的重建后仍保留。见 `device-system-theme.log`、`filter-system-{LIGHT,DARK}.png`。
- 两种网盘的父子目录、邻接目录、最近递归祖先、多层独立覆盖、关闭规则、搜索及不同账号的排序隔离通过。菜单中独立设置关闭时隐藏子文件夹开关，开启时显示。见 `device-first.log`、`device-ui.log`。
- 真正强制停止后用新进程读取，断言 PID 已改变：独立排序、子目录继承、账号过滤规则及未确认提交记录均保留；恢复提交中的记录只能标为待核对，不再发送。见 `sort-restart-{write,read}.log` 与 `cloud-restart-{write,read}.log`。
- 原有 115 HTTPS 流程回归通过：登录、目录、文本预览、实际媒体解码、默认目录、磁力搜索、外部窗口、断点上传、文件下载、加密云下载、拒绝后保留会话；外部浏览器／选中文本／分享文本／冷启动／重建／取消返回调用应用等 6 项路由测试通过。见 `device-regression.log`。

开发阶段保留了失败日志：早期测试夹具账号标识、主线程调用 ActivityScenario 状态等测试问题已修正；表单测试还修正了滚动时的过期控件缓存、手势注入及把文字节点误当按钮状态的断言。小屏实际画面和逐步滚动截图用于区分工具定位与真实界面问题，刷新定位后通过。以各项最后成功日志为准，不将早期失败记为通过。

## 正式安装包与交付

0.7.5 覆盖升级到 0.7.6 成功，首次安装时间保持；主题设置经强制停止后保留，外部磁力取消返回调用应用。系统主题调整后的最终包再次覆盖安装并冷启动成功，在已打开的外部窗口中实际切换系统浅色 → 深色 → 浅色，截图像素与主题匹配，磁力草稿保留，取消后返回系统设置。见 `release-smoke.json` 和最终 `release-final-smoke.json`。

APK v2 签名验证通过，沿用原证书，SHA-256：`e2f23fa339cb0bf960ab61d5800d4e7e57225bcc0b5f63dbd2bd1f3485630fea`。APK 16 KB 原生库对齐检查通过，见 `signature.txt`、`zipalign.txt`、`native-arm64-alignment.txt`。

- 最终 APK：`/gdrive/网盘融合客户端/简盘融合版-0.7.6-release.apk`。
- 大小：96,042,103 字节。
- SHA-256：`4665c739a79231eae56b2400bfbdc7a0ce7cfbe0f83e01e2aec765f58ef9f62f`。
- 写入后读回，大小和哈希均与最终验证的构建一致；详情见 `delivery.json`。源码和文档没有复制到 `/gdrive`。

## 验证边界

没有真实 115／百度账号、厂商真机或用户网络的端到端验证。文件筛选提交协议、后台状态、实际元数据 JNI 网络交换及模拟服务流程已验证，但不能据此承诺真实 115 服务的全部文件编号行为、风控、会员权限或今后接口兼容性。冷门磁力和受限网络可能在超时前无法得到清单，此时不会悄悄下载全部文件。

本轮没有改动 0.7.5 的播放进度同步或百度播放策略；其真实账号限制继续适用，见 [0.7.5 验证](VERIFICATION-UNIFIED-0.7.5.md)。源码、构建脚本、研究与验证材料保留工作目录；`/gdrive` 仅交付最终 APK。
