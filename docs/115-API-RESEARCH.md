# 115 网盘接口与多网盘接入调研

核查日期：2026-11-12。需求基准：当前简盘百度网盘版的 README、PanApi、文件模型、播放器与传输能力。

本轮只收集、核对公开资料，没有编写或修改应用代码，没有登录真实 115 账号，没有调用账号内的文件操作，也没有构建安装包。资料保留在工作目录，没有向 `/gdrive` 写入内容。

## 1. 可行性判断

**技术上具备接入基础：115 官方公开文档覆盖授权、文件管理、上传下载、视频播放等主要能力，可以作为现有简盘增加一个网盘来源的依据。现在还不能承诺与百度版全部功能等同、真实账号可用或长期稳定。**

影响结论的三个条件：

1. **新应用授权存在现实障碍。** 115 官方社区在 2026-04-28 有“暂停开发平台申请的审核”的客服回复；2026-08-09 更新的公告说明第三方 API 平台正在调整优化，部分服务可能波动。本轮未找到明确宣布重新开放新应用审核、全面恢复服务的官方通知。需要区分“已有合作应用还能用”和“我们能申请到自己的应用权限”。
2. **分享创建与分享转存尚不能按官方 OpenAPI 承诺。** 本轮读取的官方文档目录没有列出这些接口；社区客户端有网页登录接口实现参考，但不能据此认定它们属于获准开放的能力。
3. **多网盘聚合在架构上可行，接入资格仍由各平台决定。** 115《开发须知》涉及非公开接口、申请场景与实际用途一致、竞争关系业务等限制。不能从 OpenList 等现有项目反推我们的聚合应用会获批；申请时应如实说明文件管理、播放、多个网盘来源等用途。

若后续继续，建议先验证“自己的授权 → 目录列表 → 原文件下载/拖动播放 → 上传与续传”这条链路，再决定是否进行完整功能开发。正式面向其他用户使用的版本，以自己的获批应用接入为前提。

## 2. 当前平台状态与证据

| 时间/资料 | 核查所得 | 对本项目的影响 |
| --- | --- | --- |
| [官方入驻帮助](https://q.115.com/115115/T853224.html)，2025-03-19 更新 | 历史流程允许个人或企业入驻，实名认证后再创建应用；两次审核均写有“7个工作日” | 是历史申请流程，不能当作当前仍接受审核、能够按期获批的保证 |
| [官方社区审核暂停回复](https://q.115.com/115/T963421.html?uid=326072757)，2026-04-28 16:40 | “你好，因内部调整中，目前暂停开发平台申请的审核。后续有重新开放的消息我们将第一时间受理。” | 新应用资格是前置待确认项；该回复不是恢复通知 |
| [官方系统维护公告](https://q.115.com/115/T976421.html)，2026-08-09 17:56:15 更新 | “API开放平台现正在进行服务调整优化”；“小部分开发者或会受到服务波动影响”；“具体完成时间和后续安排请以官方公告为准” | 当前措辞不能概括成“所有 OpenAPI 永久关闭”，也不能推导为已全面恢复 |
| 同一官方公告 | 官方 App、网页端文件管理、上传、下载、在线预览不受影响 | 只说明官方产品可正常使用，不证明第三方 Cookie 客户端获准或稳定 |
| [AList 115 Open 文档](https://alistgo.com/zh/guide/drivers/115_open.html) | 写有“115 网盘已关闭 Open 接口” | 属于第三方项目说明，不把它扩大成针对所有应用的官方结论 |
| [OpenList 当前文档](https://doc.oplist.org/guide/drivers/115_open)、相关驱动源码 | 仍保留 OpenAPI 接入和实现；驱动目录在 2026-10 仍有修改 | 证明有可研究的实现，不能替代我们的应用、账号实际验证 |

官方公告和审核回复均通过公开网页正文再次读取核对，页面返回 HTTP 200。开放平台首页返回 HTTP 200，只能证明页面可访问。未登录后台核验申请按钮、应用状态或权限。

## 3. 与当前百度版功能逐项对应

下表“有官方文档”仅表示有接口定义，全部账号能力仍待实测。

| 当前简盘需求 | 115 对应依据 | 判断与差异 |
| --- | --- | --- |
| 登录、保存会话、退出 | 官方扫码 OAuth 2.0 + PKCE、授权码模式、刷新令牌 | 有官方文档；优先研究无 AppSecret 的客户端 PKCE；Cookie 属于另一套会话 |
| 用户名、头像、会员、容量 | `/open/user/info` | 有官方文档 |
| 文件夹浏览、分页、排序、类型筛选 | `/open/ufile/files` | 有官方文档；按目录 ID 操作，根目录为 `0` |
| 搜索、搜索历史 | `/open/ufile/search`；历史由应用本地保存 | 有官方文档；搜索有结果窗口上限 |
| 文件详情、缩略图 | `/open/folder/get_info`；列表的缩略图字段 | 有官方文档；缩略图覆盖率和有效期待测 |
| 新建文件夹 | `/open/folder/add` | 有官方文档 |
| 重命名、移动、复制、删除 | `/open/ufile/update`、`move`、`copy`、`delete` | 有官方文档；批量大小、重名行为和完成确认不能照搬百度实现 |
| 下载、暂停、继续、重试、校验 | `/open/ufile/downurl` 获取原文件地址；实际 GET/Range 由下载器处理 | 有官方文档；续传、直链更新、请求头与 SHA1 校验待测 |
| 上传、秒传、分片、续传 | `/open/upload/init`、`get_token`、`resume` + 阿里云 OSS | 有官方文档；传输协议与百度 4 MiB 分片不同，需要独立适配 |
| 原文件视频/音频播放 | 原文件下载地址交给播放器 | 技术路径存在；需验证 Range、封装格式、设备解码与权限 |
| 多画质、转码播放 | `/open/video/play`、`video_push` | 有官方文档；有会员限制，且转码“原画”不能当作原文件相同字节 |
| 视频字幕、音轨、播放进度 | `/open/video/subtitle`、`/open/video/history`；播放响应音轨列表 | 有官方文档，可作为后续增强；不是本轮新增需求 |
| 分享链接创建、改提取码/有效期 | 社区参考 `/share/send`、`/share/updateshare` | 本轮未找到对应的官方 OpenAPI 定义，先列为待确认能力 |
| 分享浏览与转存 | 社区参考 `/share/snap`、`/share/receive` | 同上；官方视频接口已撤去分享播放参数，不能据旧 SDK 承诺 |
| 小文本预览、缓存限制、目录返回位置 | 下载内容 + 本地缓存/界面状态 | 可复用应用思路，需替换网盘相关的身份与下载解析 |
| 手势、倍速、横竖屏、后台音频、画中画 | 当前 Android/Media3 播放器 | 大部分属于客户端能力；能否播放仍取决于取得的媒体源和设备 |

115 另有官方云下载接口，但当前百度版需求并不包含它，本轮只记录为可选扩展，不纳入功能对等承诺。

## 4. 官方授权接口

官方资源接口基础域名为 `https://proapi.115.com`；授权接口按官方文档使用 `https://passportapi.115.com`，二维码状态接口使用 `https://qrcodeapi.115.com`。

### 4.1 适用于手机客户端的扫码 PKCE

官方原文：“此模式适用于无后端服务的第三方客户端，使用 OAuth 2.0 + PKCE 模式授权，无需提供 AppSecret。”但仍需要具备权限的自有 `AppID`。

| 步骤 | 方法与完整地址 | 关键参数/结果 |
| --- | --- | --- |
| 申请设备码 | `POST https://passportapi.115.com/open/authDeviceCode` | 表单 `client_id`、`code_challenge`、`code_challenge_method=sha256`；返回 `uid/time/sign/qrcode` |
| 等待扫码确认 | `GET https://qrcodeapi.115.com/get/status/` | `uid/time/sign`；官方说明为长轮询，状态未变时会等待，不能用高频并发轮询 |
| 设备码换令牌 | `POST https://passportapi.115.com/open/deviceCodeToToken` | 表单 `uid/code_verifier`；返回 `access_token/refresh_token/expires_in` |
| 刷新令牌 | `POST https://passportapi.115.com/open/refreshToken` | 表单 `refresh_token`；返回新的两个令牌与有效期 |

PKCE 每次授权生成独立随机 verifier，challenge 按官方给出的 SHA256 二进制摘要、Base64 和 URL safe 规则计算。文档写的是 `sha256`，不能不看 115 规则就替换成其他平台的参数名。社区库中的固定 verifier 示例不适合作为产品实现。

官方写明 refresh token 有效期为一年；刷新后的 refresh token **有效期不延长、不改变**。Access token 以实际 `expires_in` 为准：授权页和刷新页的 mock 示例分别出现 `7200`、`2592000`，不能把示例当固定期限。社区实现还记录了 refresh token 轮换后的旧值作废行为，因此后续实现应串行刷新，并原子保存新令牌。

依据：[扫码 PKCE](https://www.yuque.com/115yun/open/shtpzfhewv5nag11)、[刷新令牌](https://www.yuque.com/115yun/open/opnx8yezo4at2be6)。

### 4.2 官方网页登录授权码模式

| 用途 | 方法与地址 | 说明 |
| --- | --- | --- |
| 打开官方授权页 | `GET https://passportapi.115.com/open/authorize` | `client_id/redirect_uri/response_type=code/state`；回调域名需在应用后台配置 |
| 授权码换令牌 | `POST https://passportapi.115.com/open/authCodeToToken` | `client_id/client_secret/code/redirect_uri/grant_type=authorization_code` |

官方强烈建议由服务端换令牌，避免 AppSecret 泄露。若将来希望在同一部手机上直接用官方登录页授权，可进一步评估该方式与自有后端；不能把它与“从网页取得 Cookie”混为一谈。

依据：[授权码模式](https://www.yuque.com/115yun/open/okr2cq0wywelscpe)。

## 5. 官方文件接口清单

以下路径统一前缀为 `https://proapi.115.com`，资源调用携带 `Authorization: Bearer <access_token>`。POST 的表单类型以各页文档为准，不统一假设为 JSON。

| 功能 | 方法与路径 | 核心参数 | 官方文档 |
| --- | --- | --- | --- |
| 用户与容量 | `GET /open/user/info` | 无业务必填参数 | [用户信息](https://www.yuque.com/115yun/open/ot1litggzxa1czww) |
| 文件列表 | `GET /open/ufile/files` | `cid/limit/offset`；排序、筛选参数 | [列表](https://www.yuque.com/115yun/open/kz9ft9a7s57ep868) |
| 文件/目录详情 | `GET /open/folder/get_info` | `file_id`，另有路径定位能力 | [详情](https://www.yuque.com/115yun/open/rl8zrhe2nag21dfw) |
| 文件搜索 | `GET /open/ufile/search` | `search_value/limit/offset`，可选 `cid/type/suffix` | [搜索](https://www.yuque.com/115yun/open/ft2yelxzopusus38) |
| 新建目录 | `POST /open/folder/add` | `pid/file_name` | [新建](https://www.yuque.com/115yun/open/qur839kyx9cgxpxi) |
| 修改名称等属性 | `POST /open/ufile/update` | `file_id/file_name` 等 | [更新](https://www.yuque.com/115yun/open/gyrpw5a0zc4sengm) |
| 移动 | `POST /open/ufile/move` | `file_ids/to_cid` | [移动](https://www.yuque.com/115yun/open/vc6fhi2mrkenmav2) |
| 复制 | `POST /open/ufile/copy` | `file_id/pid/nodupli` | [复制](https://www.yuque.com/115yun/open/lvas49ar94n47bbk) |
| 删除 | `POST /open/ufile/delete` | `file_ids` 等 | [删除](https://www.yuque.com/115yun/open/kt04fu8vcchd2fnb) |
| 获取原文件下载地址 | `POST /open/ufile/downurl` | `pick_code` | [下载](https://www.yuque.com/115yun/open/um8whr91bxb5997o) |
| 上传初始化 | `POST /open/upload/init` | `file_name/file_size/target/fileid`，可选 `preid`；二次认证参数 | [上传](https://www.yuque.com/115yun/open/ul4mrauo5i2uza0q) |
| OSS 上传凭证 | `GET /open/upload/get_token` | 无业务必填参数 | [凭证](https://www.yuque.com/115yun/open/kzacvzl0g7aiyyn4) |
| 上传续传调度 | `POST /open/upload/resume` | `file_size/target/fileid/pick_code` | [续传](https://www.yuque.com/115yun/open/tzvi9sbcg59msddz) |

分页按官方上限处理：列表 `limit` 默认 20、最大 1150；搜索 `offset + limit` 最大不超过 10000。社区库中更大的经验值不作为产品保证。现有简盘首批显示、后续分页追加的交互可以保留，但必须明确搜索截断，不能把结果窗口误报为完整搜索结果。

列表、搜索、详情的字段命名并不完全一致，例如列表会出现 `fid/pid/pc/fn`，搜索则有 `file_id/parent_id/pick_code/file_name`。需要分别解析成统一模型，不能按一种响应格式套用全部接口。

### 5.1 上传与校验的关键差异

115 的 `fileid` 是文件 SHA1，`preid` 是前 128K 的 SHA1；目标格式为 `U_1_<目录ID>`。初始化返回 `status=2` 表示秒传完成；非秒传需要使用返回的 `bucket/object/callback` 和短期 OSS 凭证上传。

需要二次认证时，按 `sign_check` 指定的字节区间计算 SHA1；示例区间两端都包含，`sign_val` 要大写。随后按响应进入普通或分片 OSS 上传，并确认回调及网盘落盘结果。官方续传接口只是续传调度的一环，不能把它直接当成应用已经具备跨进程断点续传。

后续需要持久化任务身份、目标、源文件身份、OSS upload ID、已完成分片与 ETag，处理上传凭证过期；续传后校验最终文件。百度上传流程的 MD5 与 4 MiB 分片不能直接沿用。

依据：[官方上传流程](https://www.yuque.com/115yun/open/xb89onhdxsfpwsyc)、上述上传三页，以及 OpenList 的 OSS 实现参考。

## 6. 播放接口与原画需求

| 能力 | 方法与路径（资源域名前缀同上） | 参数/结果 | 官方文档 |
| --- | --- | --- | --- |
| 在线播放 | `GET /open/video/play` | `pick_code`；视频信息、音轨列表、各画质地址 | [播放](https://www.yuque.com/115yun/open/hqglxv3cedi3p9dz) |
| 读取播放进度 | `GET /open/video/history` | `pick_code` | [读取进度](https://www.yuque.com/115yun/open/gssqdrsq6vfqigag) |
| 保存播放进度 | `POST /open/video/history` | `pick_code/time/watch_end` | [保存进度](https://www.yuque.com/115yun/open/bshagbxv1gzqglg4) |
| 字幕列表 | `GET /open/video/subtitle` | `pick_code` | [字幕](https://www.yuque.com/115yun/open/nx076h3glapoyh7u) |
| 提交转码 | `POST /open/video/video_push` | `pick_code/op` | [转码](https://www.yuque.com/115yun/open/nxt8r1qcktmg3oan) |

对于现有“原画优先、手动仅原画”的需求，建议区分：

- **原文件播放**：通过 `/open/ufile/downurl` 取得文件地址，保留必要请求配置后交给 Media3；需要实际验证 seek/Range、URL 失效后的重取和设备解码。
- **服务端播放/转码**：通过 `/open/video/play` 取得可用清晰度。接口中 `definition=100` 的“原画”标签，不足以证明它与上传文件是同一字节流，不能拿来替代原文件下载。

官方播放文档有两个必须保留的限制：

1. 2025-04-17 的更新写明，**年费 VIP 以下用户不支持播放 4K，切换 4K 时会播放引导升级的视频**。HTTP 200、可解码并不一定证明得到的是用户选择的视频。该说明针对在线播放接口，不能擅自扩大为原文件下载也有同样限制；当前账号权益和真实表现待测。
2. 2025-06-16 的更新写明，**移除 `share_id` 参数，暂不支持**。部分社区库仍保留该参数，因此不能仅依据库的函数签名承诺分享内视频直接播放。

原文件地址的 User-Agent、必要 Cookie、Referer、有效期等条件要与媒体源一起传给播放器和下载器。OpenList 与 p115client 对 UA 绑定有实现参考，网页登录 HLS 还存在 web Cookie 限制；具体条件应按实际响应确认，不照抄百度请求头、百度域名白名单或完整账号 Cookie 转发策略。

## 7. 网页/客户端会话接口参考

这一部分来自 p115client、OpenList 等第三方资料，是“发现了实现与接口路径”，**不是官方开放承诺，也没有本项目真实账号验证**。官方《开发须知》明确将调用非公开接口列入不当使用行为，因此不能把这组接口当作官方接入获准后的无条件备用线路。

| 功能 | 方法与完整地址 | 备注 |
| --- | --- | --- |
| 登录二维码 | `GET https://qrcodeapi.115.com/api/1.0/web/1.0/token/` | 这是 Cookie 登录流程，与 OpenAPI 的设备码授权不同 |
| 扫码状态 | `GET https://qrcodeapi.115.com/get/status/` | `uid/time/sign` |
| 交换 Cookie | `POST https://qrcodeapi.115.com/app/1.0/{app}/1.0/login/qrcode/` | p115client 当前参考；旧教程还出现 passportapi 域名，不能直接认定等价 |
| 文件列表 | `GET https://webapi.115.com/files` | `cid/limit/offset` 等；参考文档提示存在风控 |
| 搜索 | `GET https://webapi.115.com/files/search` | `search_value` 等 |
| 文件详情 | `GET https://webapi.115.com/files/get_info` | `file_id` |
| 新建目录 | `POST https://webapi.115.com/files/add` | `pid/cname` |
| 重命名 | `POST https://webapi.115.com/files/batch_rename` | `files_new_name[文件ID]` |
| 移动、复制 | `POST https://webapi.115.com/files/move`、`/files/copy` | 目标 `pid`；重名策略需确认 |
| 删除到回收站 | `POST https://webapi.115.com/rb/delete` | 文件 ID 参数 |
| 网页原文件链接 | `POST https://webapi.115.com/files/download` | `pickcode`；有加密封装和返回 Cookie 等差异 |
| 客户端原文件链接 | `POST https://proapi.115.com/app/chrome/downurl` | 需对应会话及协议封装；不是 OpenAPI 的 `/open/ufile/downurl` |
| 视频信息/播放地址 | `GET https://webapi.115.com/files/video` | `pickcode` 等 |
| 网页 HLS | `GET https://115.com/api/video/m3u8/{pickcode}.m3u8` | 社区说明要求 web Cookie，播放地址可能绑定 UA |
| 创建分享 | `POST https://webapi.115.com/share/send` | `file_ids` |
| 修改分享 | `POST https://webapi.115.com/share/updateshare` | `share_code/receive_code/share_duration` 等 |
| 浏览分享 | `GET https://webapi.115.com/share/snap` | `share_code/receive_code/cid/offset/limit` |
| 分享转存 | `POST https://webapi.115.com/share/receive` | `share_code/receive_code/file_id/cid` |
| 旧上传初始化 | `POST https://uplb.115.com/4.0/initupload.php` | SHA1、签名/封装与 OSS 流程；不能当成普通 JSON 接口 |

Cookie 字段以实际官方会话为准，社区资料出现 `UID/CID/KID/SEID` 等。Cookie 设备类型、官方端登录互斥、过期和验证码均需后续研究；不要把某份教程列出的设备名或 Cookie 有效期当成不变约定。OpenList 当前文档还明确提示旧接口不会主动维护。

本轮没有获取 Cookie、生成用户登录二维码、借用第三方 AppID/Secret，也没有使用公共授权中转服务。第三方文档中“使用内置应用参数”的做法不作为我们的自有应用接入资格。

## 8. 使用限制与仍未知的事项

依据：[官方开发须知](https://www.yuque.com/115yun/open/vq62qwp8ia2efoli)。

- 官方对所有 API 实施频控，并明确表示**策略细则不公开且会动态优化**；不写固定安全 QPS、并发数或“不限速”承诺。刷新令牌页另有“请勿频繁刷新”的说明。
- 官方禁止范围包含未授权处理用户数据、共享开发者账号及会员权益、开展竞争关系业务、调用非公开接口、实际用途与申请信息不符等。聚合应用的具体场景是否被接受，需要结合申请与官方确认；不能自行推导一概禁止或一概允许。
- OpenList 文档关于同一账号同应用的令牌数量，与 p115client 的会话数量描述并不完全一致；本轮不采用统一的“最多几个设备”结论。
- 当前可申请范围、是否需要特定域名/备案、账号等级对应下载权益、接口权限与流量价格，尚无足够当前依据作统一承诺。
- 官方“授权错误码”目录项本轮获取正文返回 404，未据猜测补齐错误码表。可参考第三方 `40140116/no auth`，最终要按实际授权与业务错误响应分类。

## 9. 后续多网盘汇集到同一应用的建议

保留统一文件浏览器、传输页、设置与播放器，各网盘分别提供授权、目录查询、文件操作、上传下载、媒体源解析等能力。当前项目还没有通用网盘适配层：PanApi、Node、ShareLink、默认请求头和部分错误文案都与百度绑定，因此这会涉及适配整理，不能只增加一个登录入口或替换域名。

| 需要统一的概念 | 建议保留的信息 | 原因 |
| --- | --- | --- |
| 文件身份 | `provider/accountId/itemId/parentId`；ID 按不透明字符串保存 | 115 主要按 ID 操作，可能存在同名文件/目录；名字和拼接路径不应成为身份 |
| 定位信息 | 展示路径与网盘原始定位字段分开；115 保留 `pick_code` | 下载/播放所需的提取码不是分享密码，也不是路径 |
| 内容校验 | 哈希算法与哈希值同时保存，例如 MD5、SHA1 | 当前百度模型只有 `md5`，不能用它承载 115 的 SHA1 |
| 文件类型 | 映射为应用内部类型，同时保留原始值 | 百度与 115 的分类数字含义不同，不能直接复用数字判断 |
| 媒体/下载源 | URL、必要请求头、到期信息、来源类型、重新解析所需身份 | 临时链接失效后应由对应网盘重新寻址；请求凭据按目标作用域使用 |
| 账号与缓存 | 按网盘、账号、文件身份隔离 | 防止目录、缩略图、文本、播放记录或任务互相串用 |
| 操作能力 | 按网盘/账号声明是否支持分享、转存、续传等 | 聚合界面可以一致，但不能假定每个网盘都有相同功能 |
| 任务状态 | 通用进度与网盘自己的断点数据分开 | 百度分片任务与 115 OSS 分片状态不同 |

同网盘内的移动/复制可以调用对应服务端接口。**百度与 115 之间互传通常要经由设备或自有服务下载再上传**；没有从这些接口中发现通用的跨网盘服务端移动能力。两家的内容哈希命中不能保证跨平台秒传，也不能据此承诺互传不耗流量。

## 10. 后续验证顺序（尚未执行）

1. **接入资格**：确认能否获得我们自己的 AppID、需要的权限和聚合场景许可；已有应用仍可用不代替这一步。
2. **最小只读验证**：授权、刷新、重新登录、用户信息、大小目录分页与搜索窗口；确认真实返回字段和频控表现。
3. **原文件验证**：小文件和大视频下载、Range 与拖动、URL 过期重取、必要请求头；保留仅原文件模式的准确行为。
4. **播放验证**：不同格式、设备解码、后台/画中画、多画质、4K 权益、是否出现升级引导视频；如需分享播放另行验证。
5. **上传验证**：真实上传、命中/未命中秒传、二次认证、暂停恢复、进程退出、OSS 凭证过期、回调和最终 SHA1。
6. **文件写入与分享验证**：以专用测试目录确认重名、批量操作与完成状态；分享/转存先解决官方权限与接口依据。

这些是继续开发前的验证门槛，不是本轮已完成的测试。现在的结论为“资料层面有条件可行”，不是“已做成可用的 115 客户端”。

## 11. 资料来源与归档

官方文档正文通过公开的 `文档URL/markdown?plain=true` 读取，避免把动态页面的空正文误认为没有文档。本轮保存了 25 篇官方文档快照及公开目录索引，位于工作目录 [research/115/official](../research/115/official/README.md)；该目录沿用仓库已有的 `/research/` 忽略规则。里面是研究资料，没有新增客户端实现或第三方源码副本。

重要官方入口：

- [115 开放平台](https://open.115.com/)
- [官方文档目录](https://www.yuque.com/115yun/open)
- [官方概述](https://www.yuque.com/115yun/open/gv0l5007pczskivz)
- [官方开发须知](https://www.yuque.com/115yun/open/vq62qwp8ia2efoli)
- [官方更新记录](https://www.yuque.com/115yun/open/huv9x8m1opivdokg)

交叉核对的第三方实现，均仅用于理解接口行为：

| 项目 | 本轮核对位置 | 版本记录与许可 |
| --- | --- | --- |
| OpenList | [115 Open 驱动](https://github.com/OpenListTeam/OpenList/tree/2caa4f5d15df71a091b4b539daf1a12f9200ccb5/drivers/115_open)、[Cookie 驱动](https://github.com/OpenListTeam/OpenList/tree/main/drivers/115) | Open 驱动目录最近变更 `2caa4f5d15df71a091b4b539daf1a12f9200ccb5`，2026-10-21；AGPL-3.0 |
| OpenListTeam/115-sdk-go | [授权、文件、上传、视频实现](https://github.com/OpenListTeam/115-sdk-go/tree/788107ec0545cf126ee9b22329678679cc6b3b2a) | `788107ec0545cf126ee9b22329678679cc6b3b2a`，2026-07-22；Apache-2.0 |
| ChenyangGao/p115client | [客户端源码与接口说明](https://github.com/ChenyangGao/p115client/blob/20c202e95b8cd697597295be158f77935cf73d82/p115client/client.py)、[在线参考文档](https://p115client.readthedocs.io/en/latest/reference/module/client.html) | client.py 最近变更 `20c202e95b8cd697597295be158f77935cf73d82`，2026-09-29；MIT |

旧 SDK 与官方正文不一致时，以官方正文作为产品接口约定：本轮已确认的例子包括授权域名、列表分页上限、PKCE 参数、`share_id` 已移除以及 4K 播放权益说明。开源许可只说明代码使用条件，不代表网盘接口授权。

## 2026-11-13 实现补充

用户随后授权开发，并指定 115 **只使用 CK 登录**。已据此增加独立 115 构建与 Cookie 会话适配，不使用本报告中的 OAuth 接入方案。使用说明见 [README-115.md](README-115.md)，验证结果见 [VERIFICATION-115-0.1.0.md](VERIFICATION-115-0.1.0.md)。上面的调研结论保留其原始核查日期；实现与模拟测试不代表获得官方 OpenAPI 资格，也不代表真实 115 账号联调已通过。

## 0.1.1 播放与普通磁力搜索补充

用户报告红米 K60 Pro / Android 17 的原文件 HTTP 403、转码 `ERROR_CODE_DECODING_FAILED`。对照 `/codex/nap511` 中 `FileRepository.getDownloadUrl` 和 `VideoSourceResolver`，修正原文件接口时间戳、完整浏览器 UA，以及媒体 CDN 请求缺失的 Cookie 授权。授权只作用于当前会话和指定受信 HTTPS 媒体主机，预检、播放器与下载复用；不向 OSS 或其他重定向主机发送 CK。

参考项目的 README 和 `VideoExoMediaPlayer` 明确采用 Media3 原生杜比解码，当前版本已移除 MPV 和自定义杜比映射。新版采用 SurfaceView、系统解码器回退，并添加 Android 12+ 系统 SDR 映射请求及输出状态诊断。依据为 Android `MediaFormat.KEY_COLOR_TRANSFER_REQUEST` 与 [Media3 色调映射说明](https://developer.android.com/media/media3/transformer/tone-mapping)。请求该功能不等于设备已执行映射，不是通用软件 DV / RPU 映射。

用户后续确认按普通站点搜索接入。依据用户上传的《磁力搜索站点清单》和参考项目的接口格式，接入 BTSOW JSON 搜索、Nyaa HTML 搜索、磁力猫 Base64URL 关键词搜索及详情磁力读取；磁力猫提供主备域名。使用独立无 Cookie 客户端、取消请求、每页去重及最多 100 条的界面限制。2026-11-13 当前服务器以“Ubuntu”实测，应用数据层分别解析 BTSOW 30 条、Nyaa 1 条、磁力猫 12 条。磁力猫主站当时证书不匹配，备用站通过正常 TLS 验证。未使用跳过证书校验、登录、验证码规避或代理功能。

搜索站点访问实测不涉及真实 115 账号，也不代表中国大陆直连能力。完整新版验证边界见 [VERIFICATION-115-0.1.1.md](VERIFICATION-115-0.1.1.md)。
