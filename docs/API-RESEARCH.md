# 百度网盘接口核查（2026-11-11）

## 结论

百度网盘开放平台目前提供官方 OAuth 2.0 接入，权限 scope 为 `basic,netdisk`。官方接口覆盖文件列表、文件信息、搜索、上传（预上传/分片/创建）、下载、分享文件信息、视频/音频场景等能力。账号密码不能直接由第三方客户端代收，简盘使用百度官方 HTTPS 登录页完成密码、验证码、短信和设备验证，登录后只保存百度 Cookie；这是首选登录方式。设置页的 CK 方式用于自用备用会话。

官方开放平台的文件分享查询接口在文档中标注为付费能力，需要购买文件分享服务并开通权限。未配置第三方 AppKey/Secret 时，简盘默认使用个人网盘网页会话接口，遇到需要开放平台授权或安全验证的分享会提示跳转百度官方页面。

## 已核对的官方文档

- 开放平台简介：<https://pan.baidu.com/union/doc/>
- 授权介绍：<https://pan.baidu.com/union/doc/使用入门/接入授权/授权介绍/>
- 授权码模式：<https://pan.baidu.com/union/doc/使用入门/接入授权/授权码模式/>
- 获取文件列表：<https://pan.baidu.com/union/doc/基础网盘服务/获取文件信息/获取文件列表/>
- 关键词搜索：<https://pan.baidu.com/union/doc/基础网盘服务/获取文件信息/搜索文件关键词搜索/>
- 预上传和分片上传：<https://pan.baidu.com/union/doc/基础网盘服务/上传/预上传/>
- 下载：<https://pan.baidu.com/union/doc/基础网盘服务/下载/>
- 分享文件信息：<https://pan.baidu.com/union/doc/基础网盘服务/文件分享服务新/查询分享文件信息/>

## 实现的接口层

`app/src/main/java/dev/jianpan/core/PanApi.kt` 保留 `fs_id`、`path`、MD5、缩略图和任务 ID，所有响应都检查 `errno`，HTML 登录页不会被当成成功响应。网页会话接口包括：

- `/api/list`、`/api/search`、`/api/quota`、`/api/gettemplatevariable`
- `/api/create`、`/api/filemanager`、`/api/taskquery`
- `/api/precreate`、`https://d.pcs.baidu.com/rest/2.0/pcs/superfile2`、`/api/download`、`/api/filemetas`
- `/share/set`、`/share/verify`、`/share/list`、`/share/transfer`

上传使用预上传、4 MiB 分片、每片 MD5、创建确认和后台任务轮询；下载验证 HTTP Range、ETag、文件大小和 MD5。所有下载链接只接受百度域名并强制 HTTPS。

## 第三方资料

`research/BaiduPCS-Go` 是 GPL 项目，提供了网页会话接口路径、BDUSS/STOKEN/完整 Cookie 登录说明、上传下载和分享转存实现参考。简盘没有复制其源代码或把该项目打包进应用；仅把接口行为作为兼容性参考。账号密码交互在该项目 README 中被标注为长期未维护，因此客户端采用百度官方登录页。

## 已知限制

百度可以随时调整网页接口、风控或要求 CAPTCHA；正式开放平台调用需要用户自己的 AppKey、AppSecret、OAuth 回调配置，当前版本没有硬编码任何凭据。若要发布给其他用户，应把 `PanApi` 的网页会话实现切换为自有 OAuth 应用，并按百度开放平台规范申请权限。

## 2026-11-12 在线播放补充

复查 [OpenList 的百度网盘驱动](https://github.com/OpenListTeam/OpenList/tree/main/drivers/baidu_netdisk) 与 BaiduPCS-Go 的 PrepareLocatePanAPIDownload：filemetas 的 DLNA 参数为 `web=5&origin=dlna`；另有 `/api/mediainfo?type=VideoURL&path=...&fs_id=...&nom3u8=1`；网页 `/api/download` 以 POST 表单提交 `sign/timestamp/fidlist`。简盘据这些接口行为独立实现解析与媒体预检查，不嵌入第三方项目的代码、代理服务器或共享授权凭据。

## 0.4.0 原文件与下载请求（2026-11-12）

OpenList 的 `CustomCrackUA` 默认为 `netdisk`；开放平台直链使用 `pan.baidu.com`。BaiduPCS-Go 的 Android 客户端配置与旧版 `netdisk;P2SP;3.0.0.126` 不同。此次独立实现按接口选用 User-Agent，遇到401/403时进行有限的请求配置探测，成功配置完整传给 Media3 与下载器，包括 Referer。下载器此前仅接收 URL，因而覆盖了接口选定的请求头；此问题已修正。下载在实际 GET 遇到401/403后重新寻址一次，并保留可验证断点。

原文件接口顺序为 filemetas、视频 mediainfo（视频文件）、签名网页 download、PCS locatedownload。PCS 使用当前用户会话查询 `https://d.pcs.baidu.com/rest/2.0/pcs/file?method=locatedownload&app_id=250528&ver=2.0&path=...`，跳过标记为加密的地址。2.0没有地址或失败时，尝试通过百度只读用户信息取得数字 UID，再以会话签名请求4.0；不将网盘 UK 当作百度 UID，不添加代理或共享凭据。签名根据协议描述独立实现，已有固定向量回归；只读身份接口与4.0组合尚无真实账号实测，不能视作可靠保证。

原文件下载不会取 HLS 转码作为视频文件。显式选择“仅原画”时仅遍历原文件接口；某条线路手动选定后也不会静默跳到其他画质。默认自动模式仍允许原画失败后转码。百度端权限、会员、频率、IP及安全验证仍由服务端决定。

## 0.5.0 列表与缓存

浏览器使用原有list接口，每页200项，首批返回后即呈现，后续继续加载并合并去重。完整目录才写入缓存；缓存按账号隔离，60秒内直接复用，文件操作使相关父目录缓存失效。保留原有完整列表接口用于递归下载和目录选择，避免丢失条目。没有引入外部缓存代理。

缩略图使用稳定文件身份（账号、文件ID、路径、修改时间、大小与MD5）作为键；临时链接签名变化不造成重复缓存。目录快照与1MB以内文本共用用户设置的磁盘限额，采用LRU淘汰。会话Cookie继续使用Keystore加密；账号显示快照位于应用私有偏好，不包含密码或Cookie。
