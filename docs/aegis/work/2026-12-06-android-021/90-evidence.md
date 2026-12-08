# 听屿 0.1.9 · 对照 VutronMusic 的修正

## 读到的架构（VutronMusic 67bd1f4，只读克隆 `.build/reference-021/vutron`）

- 网易云：`src/main/appServer/netease.ts` 用 `@neteasecloudmusicapienhanced/api` 在主进程注册 `/netease/<name>` 全部路由，cookie 从请求头或 query 透传，每调用一次就是一次带 cookie 的 NCM API 请求。
- 音源：同文件 `/netease/unblock/song/url?id=` 调 `@unblockneteasemusic/server` 的 `match(id, sourceList)`，用 bodian/kuwo/kugou/qq/bilibili/pymusic/migu 等源**按网易云 id 换播放地址**。
- 播放地址：`utils/streamUrl.ts` 约定 `vutron://get-online-music/<real-url>` 代理（绕 CORS/混合内容），缓存 worker 前再还原真实地址。

## 实测（只读 GET）

| 请求 | 结果 |
|---|---|
| `/api/v3/discovery/recommend/songs` 无头 | 200 / code 200 / **30 首** |
| 同上 + Referer + 桌面 UA | 200 / 完全一致的 40235 字节 |
| `/api/user/playlist?uid=…` | 200 / 有数据 |
| `/api/v3/discovery/recommend/resource` | 404（该端点不存在，v1 才是 301 未登录） |

结论：Referer/UA 不是问题，接口调用方式本身没错；**匿名本来就给 30 首通用推荐**，个人化只取决于 cookie。

## 本轮修掉的（均有回归）

1. **每日推荐改为账号口径**：`PlatformCatalog.dailySongs(session)` 调 v3 推荐；有会话=个人化，无会话=通用，并把 `personal`/`note` 一并发给 UI，页面明确写「按你的网易云账号推荐」或「未登录网易云 · 通用推荐」。
2. **登录后不刷新的 bug**（"登录了却毫无变化"的直接原因）：`account-state` 事件里比较连接状态，变化就清空推荐缓存并立即重拉，同时触发平台歌单同步。回归：未登录文案 → 登录 → 文案变个人化 + 歌单同步被调用。
3. **平台歌单并发丢数据**：两个平台几乎同时返回，`platformSync` 原本只记一个请求，网易云被汽水挤掉。改为按 request 的 Map。回归：两平台歌单同时出现在「我的」。
4. **音质真选项**：自动/高/标准，写入 native 偏好；网易云走 `br=128000/320000`，汽水按 `video_meta.bitrate` 选最低/最高档。
5. **下载**：新增 `Library.cacheResolved`，平台曲目先解析出真实地址再落盘（网易云/汽水/audius），不再只支持本机和直链；仍不做 DRM 破解。
6. **歌单封面取第一首**：头部、首页卡片、搜索结果统一 `tracks[0].cover` 优先，取不到才回退平台封面/占位。
7. **播放不了的根因**：清单 `usesCleartextTraffic="false"`，而网易云官方给的是 `http://m701.music.126.net/...`；Android 9 起明文媒体被系统拦死。已允许明文（仅媒体，API 仍强制 HTTPS），并去掉把 http 硬改 https 的写法。
8. **不再永久「正在打开音频」**：prepare 加 20 秒超时，播放状态新增 `stage`（取地址/连平台/缓冲），界面按阶段显示。

## 回归证据

Playwright（stub 桥，390×844）：登录前后推荐口径切换、平台歌单两平台并存、平台歌单可点进完整列表、平台曲目有「离线保存」且真的调到原生、音质「高」写入成功、歌单头部用第一首封面、首页卡片用第一首封面、360/390/430 无横向溢出、0 个 JS 异常。

Node/JDK：`verify.cjs`、`source-worker-check.cjs`（含 POST + 凭据头丢弃）、`PlaybackModeCheck`（含明文 CDN 接受、非网易域拒绝、API 仍 HTTPS-only）全通过。

## 我的失误

中途用 PowerShell 的 `Get-Content/Set-Content` 改带中文的 UTF-8 文件，把 `app.js` 和清单标题写坏。已从构建快照 `.build/apk-dKU31i/assets/web/app.js` 恢复并逐条重做，清单标题用 Node 修回；现复核 `U+FFFD=0`、`mojibake=0`、`label=听屿`。之后所有中文文件改动只用 Node/edit。

## 包

`app.tingyu.music` 0.1.9 / versionCode 10，3,254,101 字节，SHA-256 `0f5b12ade9a4764385d0b9c7e1066feba77b89f19fd8cf64fa108a8b5bdc0b72`，与 0.1.8 同签名（`8d4adace…f6647`）。

## 未验证 / 做不到

- 真机出声、LX 真实取链、扫码登通仍未在本机验证。
- 无法直接引入 `@neteasecloudmusicapienhanced/api` 与 `@unblockneteasemusic/server`（它们是 Node 包，听屿是无依赖的纯 Java Android）。等价物是：本机 HTTPS + 账号 cookie 调同一批网易云接口（已做），音源替换由 LX 脚本承担（等价于 unblock 的换源）。
- 汽水的个人每日推荐端点在参考项目里已下线（上游退回公开歌单），所以选汽水时只能给公开精选，界面已如实标注。
