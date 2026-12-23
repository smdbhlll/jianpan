# 简盘

[![Release](https://img.shields.io/badge/release-v1.0.0-1D4ED8)](https://github.com/smdbhlll/jianpan/releases/latest)
![Android 10+](https://img.shields.io/badge/Android-10%2B-3DDC84?logo=android&logoColor=white)
![targetSdk 36](https://img.shields.io/badge/targetSdk-36-4285F4)
![Kotlin 2.5](https://img.shields.io/badge/Kotlin-2.5-7F52FF?logo=kotlin&logoColor=white)
[![License](https://img.shields.io/badge/license-MITNC--1.0-6B7280)](LICENSE)

将百度网盘与 115 网盘整合在同一个 Android 应用中的非官方客户端（原名“简盘融合版”）。

> 简盘与百度网盘、115 网盘无隶属或合作关系。应用使用你自己的账号，不会把 Cookie 上传到第三方服务器；请遵守对应网盘的服务条款。

[功能概览](#功能概览) · [下载与安装](#下载与安装) · [使用说明](#使用说明) · [从源码构建](#从源码构建) · [隐私与安全](#隐私与安全) · [文档与更新日志](#文档与更新日志) · [许可证](#许可证)

## 功能概览

| 模块 | 主要能力 |
| --- | --- |
| **双网盘统一界面** | 首页展示百度与 115 容量及最近访问，支持双盘混排、聚合搜索、多账号切换与本机收藏 |
| **文件管理** | 浏览、分页、搜索、排序（支持单目录独立排序与文件夹靠前开关）、类型筛选、新建、重命名、移动、复制、删除、回收站、分享转存、缩略图与小文本预览 |
| **后台传输** | 基于 WorkManager，支持暂停、续传、直链刷新、原文件校验、百度大文件分段下载（最多 3 段）和系统目录直接写入 |
| **视频播放** | Media3 / MediaCodec 内核，支持原画/转码线路、音轨与字幕、外挂字幕、倍速、后台播放、画中画、手势控制、睡眠定时、播放标记与本机续播 |
| **音乐播放** | 独立音乐页与全局悬浮迷你播放条，支持封面、播放列表、顺序/列表循环/单曲循环/随机播放、后台播放及定时关闭 |
| **资源搜索与云下载** | 百度与 115 分享聚合搜索、磁力搜索，以及 115 云下载（`magnet` / `ed2k`）与文件过滤 |
| **外观与适配** | 基于 Miuix 组件，支持浅色 / 深色 / 跟随系统主题，手机与平板自适应布局 |

## 下载与安装

前往 [GitHub Releases](https://github.com/smdbhlll/jianpan/releases/latest) 下载一个安装包即可，两个版本功能完全一致：

| 安装包 | 适用设备 |
| --- | --- |
| `app-arm64-v8a-release.apk` | 64 位 ARM 手机（体积更小，推荐） |
| `app-release.apk` | 通用版，兼容 `arm64-v8a`、`armeabi-v7a`、`x86_64` 与 `x86` |

- **包名与系统要求**：正式包名 `dev.jianpan.unified`，最低 Android 10（API 29），目标 API 36。
- **升级与共存**：支持从融合版（如 `0.9.13`）直接覆盖升级并保留登录与设置；与旧独立版 `dev.jianpan`、`dev.jianpan.cloud115` 互不冲突、可同时安装，但从旧独立版迁移需重新登录。

## 使用说明

### 账号与网盘切换

- 在「设置」顶部点击用户信息卡片或账号切换入口，管理百度网盘与 115 网盘账号；支持添加同一网盘的多个账号。
- 百度网盘支持官方网页登录或含 `BDUSS` 的完整 Cookie；115 网盘使用含 `UID`、`CID`、`SEID` 的完整 Cookie。
- 每个账号独立加密保存会话、空间资料、搜索历史、排序、收藏与默认下载目录；退出登录仅清除当前账号会话。
- 切换账号会停止当前播放、暂停传输并取消旧账号请求；普通传输任务需切回创建账号后继续，融合列表提交的另一盘下载会校验对应账号登录状态。
- 在「设置 → 账号管理」中可移除本机保存的账号（不删除网盘文件或已下载文件），也可使用「登录信息备份」通过密码加密导入或导出多账号会话。

### 外观与主题

- 在「设置 → 外观与交互 → 主题模式」切换 **浅色 / 深色 / 跟随系统**（默认跟随系统），设置立即生效并在重启后保留。
- 主题同步应用于主界面、弹窗、账号切换、资源搜索与外部云下载窗口；视频画面及播放器控制层保持深色。

### 文件、分享与传输

- 导航分为「首页、文件、传输、设置」，宽屏自动切换为侧栏导航。
- 「全部」视图合并当前账号与另一网盘最近使用的已登录账号；进入子目录后锁定来源，返回根目录恢复筛选。
- 长按文件或文件夹进入多选模式；双盘混选支持下载与删除，移动、复制和分享需选定同一网盘。
- 「打开分享」自动识别百度和 115 分享链接及提取码，支持先预览目录与勾选文件，确认后才提交转存；Android 12 及以上直开网页链接需在「设置 → 外观与交互 → 外部分享链接跳转」中允许相应域名。
- 传输页分为下载中、上传中、离线任务、已完成，支持暂停、续传与原文件校验。

### 资源搜索与 115 云下载

- 从首页「资源搜索」进入，支持百度/115 分享聚合搜索与磁力搜索；手机直接请求公开搜索站点，不依赖 NAS 或自建后端，也不会发送网盘 Cookie。
- 在「设置 → 外观与交互 → 默认资源搜索」可设置默认打开的分类。
- 两个网盘账号均可搜索磁力，云下载由 115 账号执行，支持 `magnet` 和 `ed2k` 链接（手动粘贴或外部链接/文字分享导入），确认后才提交。
- `ed2k` 按完整单文件下载，不进入磁力文件过滤；提交成功仅代表 115 已接收请求，完成状态请在离线任务列表中刷新查看。
- 在「设置 → 网盘与云下载」中管理回收站、离线任务列表、默认云下载目录、磁力文件过滤与提交记录。

### 音视频播放

- 视频采用 Media3 / MediaCodec，优先原文件并提供转码备用；支持音轨、内嵌与外挂字幕、倍速、后台播放、画中画、自动方向、画面双指缩放、左右滑动快进退、长按临时倍速以及点按侧边跟手锁定。
- 音频支持后台与锁屏继续播放、系统媒体通知返回音乐页及定时关闭，独立于视频后台播放设置；全局悬浮迷你播放条可在各主页面快速切回或控播。

## 从源码构建

### 环境要求

- JDK 17
- Android SDK Platform 37.2、Build-Tools 37.0.0
- NDK `27.1.12297006`（用于移除原生库的调试符号）
- 在 `local.properties` 中设置 `sdk.dir`，或配置环境变量 `ANDROID_HOME`

### 常用命令

```bash
# 单元测试与调试包
./gradlew testDebugUnitTest
./gradlew assembleDebug
```

调试包输出至 `app/build/outputs/apk/debug/app-debug.apk`，包名带 `.verification` 后缀，可与正式包共存。

发布构建需自备签名配置 `signing/release.properties`：

```bash
# 默认通用发布包（arm64-v8a、armeabi-v7a、x86_64、x86）
./gradlew assembleRelease

# 同时生成按架构拆分的独立安装包与通用包
./gradlew assembleRelease -PsplitByAbi=true
```

- 默认发布包位于 `app/build/outputs/apk/release/app-release.apk`；拆分构建会额外在同一目录输出各架构包（如 `app-arm64-v8a-release.apk`）及 `app-universal-release.apk`，每个 APK 均可独立安装。
- 发布版启用 R8、资源裁剪及 DEX 和原生库压缩；排查发布版崩溃时请使用同次构建的 `app/build/outputs/mapping/release/mapping.txt`。
- 签名文件、`local.properties`、构建缓存与验证日志均已加入 `.gitignore`。

## 隐私与安全

- 登录 Cookie 仅保存在本机，使用 Android Keystore 派生的密钥加密；应用不接入自建中转服务器。
- 资源搜索仅将关键词发送给公开搜索站点，不会发送网盘 Cookie。
- 导出的登录备份使用用户设置的密码加密，应用不保存该密码。
- 请勿在 Issue、日志或截图中粘贴 Cookie、密码或分享提取码。
- 发现安全问题请参阅 [SECURITY.md](SECURITY.md)。

## 验证范围

开发环境使用本地单元测试与 Android 模拟器验证。真实百度 / 115 账号、厂商手机和中国大陆运营商网络未完成端到端验证；模拟服务通过不代表服务端风控、会员权限、全部 HDR / 杜比视界格式或全部设备均可用。

## 文档与更新日志

| 文档 | 说明 |
| --- | --- |
| [CHANGELOG.md](CHANGELOG.md) | 完整版本更新日志（`0.7.0` – `1.0.0`） |
| [docs/UI-REFRESH-0.8.0.md](docs/UI-REFRESH-0.8.0.md) | 界面设计说明 |
| [docs/API-RESEARCH.md](docs/API-RESEARCH.md) | 百度网盘接口研究 |
| [docs/115-API-RESEARCH.md](docs/115-API-RESEARCH.md) | 115 网盘接口研究 |
| [docs/README-115.md](docs/README-115.md) | 115 接口与功能边界历史说明（构建命令仅适用于旧版） |
| [docs/](docs/) | 各版本验证记录与早期更新说明 |

## 参考与致谢

- [Miuix](https://github.com/compose-miuix-ui/miuix)：界面组件与动效（Apache 2.0）
- [Only Player](https://github.com/Kindness-Kismet/only_player/tree/0a42cffb5857b3c475fa37f2b4514b37975545b0)：视频播放器界面设计参考
- [fn-seekbox](https://github.com/kidoneself/fn-seekbox/tree/2ef7995c84cfb2ed5f73077a435fd8418cf4e2ad)：公开资源搜索来源参考（APK 不包含其 NAS 服务或 Web 前端）

## 许可证

本项目采用 MITNC-1.0（MIT + NO CLAUDE）许可证，属于源码可见协议，不是 OSI 定义的开源许可证。除协议明确排除的 Anthropic 相关主体外，其他主体享有 MIT 风格的使用权限，详见 [LICENSE](LICENSE)。

第三方组件、字体、图标与网盘品牌资源遵循各自许可，详见 [第三方声明](app/src/main/assets/third-party-notices.txt)。
