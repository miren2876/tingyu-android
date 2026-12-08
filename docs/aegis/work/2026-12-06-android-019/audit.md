# 只读审查 · 点了会失败的真实断点

审计快照：2026-12-06T23:13（`web/app.js` 130 720 B/FDD3F14CAD、`PlaybackService.java` 21 176 B、`PlatformAccounts.java` 17 285 B、`SourcePlugins.java` 20 677 B、`SourceSandbox.java` 7 891 B、`PlatformCatalog.java` 22 268 B、`MainActivity.java` 35 137 B、`Library.java` 24 157 B）。

> task-1 / task-2 正在同时改这些文件（我审查期间 app.js 从 1 326 行涨到 1 470 行、PlaybackService 被改两轮），**行号会漂移**；每条都附了可 grep 的代码片段，定位以片段为准。

**结论：本次未发现 P0。** 4 条 P1、10 条 P2。

---

## P1

**P1 · 共享沙箱被打断时不回调，MusicFree 搜索页会永久停在「正在查询来源…」** · `SourcePlugins.java:46` `cancelPlayback(){sandbox.cancel();}`、`SourceSandbox.java:42` + `:117`、`PlaybackService.java:165` 与 `:364` · 根因：`cancel()` 用 `finish(null)`，而 `finish` 只在 `result!=null` 时 `done.accept`，被取消的调用方永远收不到回调；沙箱改成进程级单例后，`open()` 每次切歌（含播完自动下一首）和 service 销毁都会 `cancelPlayback()`，把**界面侧**正在跑的脚本搜索/取链一起掐掉，`send("source-results")` 不再发出，JS 的 `pending.busy` 永远为 true（`web/app.js:542-544` + `488`），只能靠重新提交才恢复 · 建议：`cancel()` 改为 `finish(error("已取消"))`（或在 JS 侧给 `scriptSearch` 加超时兜底），并让 `cancelPlayback()` 只取消播放取链那一类 job。

**P1 · 转屏/配置变更后「已验证」退回「已保存会话 · 待验证」，读取我的歌单入口消失** · `AndroidManifest.xml:13`（没有 `android:configChanges`）、`PlatformAccounts.java:47` `private final Map<String,JSONObject> verified` 与 `:108` `connected = active!=null` · 根因：`connected` 只活在内存 `verified` 里，Activity 一重建（旋转、深色模式、字号）就清空，而会话其实还在 prefs 里 · 建议：把核验结果（nickname/id + 核验时间）落到 prefs 并在 `state()` 里读，或给 Activity 加 `configChanges="orientation|screenSize|uiMode"`。

**P1 · 断网也会把账号打成「待验证」** · `PlatformAccounts.java:228`（`playlists` 的 `catch(Exception e){invalidate(platform); …"未能读取个人歌单，请验证账号后重试。"}`）、`:128`（`refresh` 同款） · 根因：网络/HTTP 异常与会话失效共用一个 catch，且都 `invalidate()`，真实异常对象被丢弃 · 建议：只有 `validate()` 明确「平台未确认登录」时才 invalidate，网络类异常保留已验证状态并用 `PublicHttps.message(e,…)` 显示原因。

**P1 · 歌词/译文无总量上限，写满 localStorage 后所有保存都失败** · `web/app.js:67-70` `store()`、`:1440` `store({...data,lyrics:{...data.lyrics,[row.id]:row.text.slice(0,90000)},translations:{…}})`、`web/model.js:37-39`（只限单条 90 000，不限条数） · 根因：每首最多 180 000 字符且按曲目无限累积（自动匹配还会主动填），配额一满 `setItem` 恒抛，之后歌单、喜欢、搜索历史全部存不进去，只弹一句「保存失败，原数据未改动。」 · 建议：给 `lyrics+translations` 设总字节预算（如 1.5 MB，按最近使用淘汰），或把歌词交给原生侧存储，localStorage 只存 id。

---

## P2

**P2 · `playable()` 是空壳，`该曲尚无播放音源` 这句提示永远不会出现** · `web/app.js:663` `const playable=track=>!!track;`、`:109`、`:110`、`:1197-1199`（`play-list` 的过滤） · 根因：谓词只判真值，第二个参数 `addon` 完全没用，`play`/播放全部都等于没过滤 · 建议：要么实现 `usesScript(track,addon)` 判断并真的给出这句提示，要么删掉这条死分支和误导文案（现在失败说明统一由 `playIssue()` 分层显示）。

**P2 · 网易云搜索结果全都没有封面（同一首歌在歌单里却有）** · `PlatformCatalog.java:280` `art=album.optString("picUrl","")`、`Library.java:66` `coverPath()`（`kind=netease` 且 artwork 空时返回本地风景图） · 根因：实测 `/api/search/get/web` 的 `album` 对象只有 `picId`，没有 `picUrl`，而 `/api/song/detail`、`/api/v6/playlist/detail` 的 album 有 `picUrl`，于是搜索结果的封面统一落到随机风景占位图 · 建议：搜索结果按 `album.picId` 拼封面域名，或对搜索命中的曲目走一次 `/api/song/detail` 补图。

**P2 · `platform-detail` 请求只有一个槽，被覆盖的那次详情页永久停在「正在读取详情…」且没有重试** · `web/app.js:71-86` `requestPublic`/`receivePublic`（按 type 单槽，后发覆盖先发）、`:582` `loadBrowse`、`:766` `readPlatformPlaylist` · 根因：搜索实体详情与「我的歌单 → 预览」共用同一个 type，先发请求的回调被丢，`view.busy` 不再被清；`browse-retry` 只在 `list.error` 有值时才渲染（`:397`），被丢的那次永远不满足 · 建议：`publicRequests` 改成 `Map<requestId,…>`（按 id 而不是 type 匹配），或给每个 type 一个生成序号让超期请求以「已过期，请重试」回调。

**P2 · 粘贴会话失败：输入被清空，原因被吞** · `PlatformAccounts.java:142-146`（`catch` 里只发「未能确认平台登录。可在账号页重新验证。」）、`:172`（`field.setText("")` 在校验之前） · 根因：`filterSession`（`:66`「没有找到此平台的已登录会话」）与 `validate`（`:120`「平台未确认登录，会话可能已失效」）的中文文案都在 catch 里被丢掉 · 建议：catch 里把 `PublicHttps.message(e,…)` 透出到 toast/弹窗，并区分「没拿到会话」与「网络失败」两种下一步。

**P2 · 长歌单读取无进度、无取消，200 首要 6 次串行请求** · `PlatformCatalog.java:101-105`（`n=1` 只回 1 首摘要，其余按 40 条一批补详情）、`web/app.js:764`（只有一句「正在读取曲目…」） · 根因：实测 `/api/v6/playlist/detail?id=…&n=1&s=0` 的 `tracks` 只有 1 条、`trackIds` 200 条，所以要补 5 批；单批 6.5 s/8.5 s 超时，弱网下整页 10 s 以上且没有任何反馈 · 建议：分批回报进度（或先展示摘要条目再补全），并给「预览歌单」加取消/超时文案。

**P2 · `导入本地 LRC` / `导出听屿备份` 在选择器占用时点了没有任何反应** · `MainActivity.java:382` `case "lyrics": if (!pickerBusy && library.find(id) != null) {…}`、`:389` `if (!pickerBusy) { … }` · 根因：`pickerBusy` 时直接 `break`/跳过，不回任何事件；JS 侧 `op==='lyrics'` 还会先 `dialog.close()`，用户看到面板关掉却什么都没发生 · 建议：这两处改成 `send("lyrics-error","请先完成正在进行的文件选择。")` / `toast("正在选择文件，请稍候。")`。

**P2 · `catalog()` 在读库时对每首歌做两次文件系统检查，且在 WebView 的 JS 桥线程同步执行** · `Library.java:105-113` `listJson()` 里逐条 `hasOffline(t)`、`:302`（`offline(track).isFile()` + `documents.saved(id)`） · 根因：`native.catalog()` 是同步 `@JavascriptInterface`，每次 `library` 事件/页面渲染都会跑一遍；库里 2000 首时单次数千次 stat + prefs 读 · 建议：把离线标记缓存在内存（写入时更新），或把 `catalog()` 改成后台线程 + 事件推送。

**P2 · 备份恢复会静默丢掉同名同歌手的重复曲目** · `web/model.js:57-60`（`matches.set(key, matches.has(key) ? null : t.id)`） · 根因：一个 title+artist 命中两次就把映射置空，恢复时这些条目全部算「未匹配」，用户只看到「有 N 条未能在本机匹配」 · 建议：同名同歌手保留首个 id 并允许重复引用，或在报告里明确「重复条目已合并」而不是算作未匹配。

**P2 · 新建/导入歌单依赖 `crypto.randomUUID()`，minSdk 28 允许的旧 WebView 上没有这个 API** · `web/app.js:936`、`:986`、`:1001`、`AndroidManifest.xml:3`（`minSdkVersion="28"`） · 根因：`randomUUID` 需要较新的 WebView（约 92+）；缺失时抛英文 TypeError，新建歌单/导入歌单直接失败并在 toast 里显示英文 · 建议：加一个 `uuid()` 兜底（`crypto.getRandomValues` 拼 32 位 hex）。

---

## 已核验、不必再改（避免重复劳动）

- **事件名全部对齐**：native 侧 24 个 `send("…")` 名称（含动态的 `sources`/`collection`）与 `web/app.js` 里 `window.tingyuEvent` 的每个分支逐一对照，**无拼写差、无漏监听**。
- **SourcePlugins 双实例**：已改为进程级单例（`SourcePlugins.java:39` `get()` + `:44` `listen()`），且 `active-lx` 状态本来就在 `SharedPreferences`（`:47`）——原先"两套状态"的判断不成立，现在共享沙箱与结果缓存；注意由此产生上面第 1 条 P1。
- **汽水试听提示**：已改为独立 `notice` 字段（`PlaybackService.java:199`），`resume()` 只清 `error` 不清 `notice`（`:264`），提示能留住。
- **网易云网页登录**：已加 MUSIC_U 判定与「网页里还没完成登录。请先在登录页扫码或输入账号登录…」（`PlatformAccounts.java:192-200`）。
- **802/801/803/800 文案**：已带状态码且分四态（`NeteaseLogin.java:79-90`），可读。
- **播放失败分层**：`web/app.js:594-603` `playIssue()` 按「试听/授权/音源/其他」给不同语气，并给「去音源设置 / 去账号页」入口。
- **搜索三态**：加载中 / 部分失败（「查询没有全部完成」+ 重试）/ 空结果 + 来源不支持的说明（`web/app.js:461-490`）都已具备；`全部来源` 不含汽水是刻意的，汽水没有全站搜索，且选择器文案已说明（`:429`）。

## 未能离线核实的两个单点假设（建议真机/真实会话验一次）

1. `PlatformAccounts.java:119`：网易云 `/api/nuser/account/get` 的 `profile.userId`（备用 `id`）。没有会话无法实测；若实际字段是 `account.id`/`uid`，扫码成功后会在 `validate()` 报「平台未确认登录，会话可能已失效。」——这是路径 2 唯一的单点假设。
2. 汽水 LX 取链的 `item` 只传 `id/songmid/name/title/singer/artist/duration`（`SourcePlugins.java:84-85`）；多数汽水 LX 源读的是 `musicId`，没有真实脚本无法验证，存在"启用了汽水 LX 却取不到链接"的风险（失败后会回退到平台地址，见 `PlaybackService.java:178-183`）。

## 实际核验过的公开接口（全部匿名 GET，未带任何账号 Cookie）

| 接口 | 结果 |
| --- | --- |
| `music.163.com/api/v6/playlist/detail?id=3778678&n=1&s=0` | 200；`playlist.name=热歌榜`、`trackCount=200`、`tracks` 仅 1 条、`trackIds` 200 条 → 证明"摘要+批量补详情"的设计成立 |
| `music.163.com/api/song/detail?ids=[1973665667,2741144144]` | 200；`songs[].artists`、`album.picUrl` 均存在 |
| `music.163.com/api/search/get/web?s=周杰伦&type=1&limit=3` | 200；`result.songs[].duration` 有、`artists` 有、**`album` 无 `picUrl`**（对应上面 P2 封面问题） |
| `music.163.com/api/song/lyric?id=1973665667&lv=1&kv=1&tv=-1` | 200；`lrc.lyric` 为 LRC、`tlyric` 为空（`lyrics()` 的取法正确） |
| `music.163.com/api/artist/6452` | 200；`artist` + `hotSongs[].artists/album.picUrl` 正常（`wy-artist-tracks` 可用） |
| `music.163.com/api/song/enhance/player/url?ids=[1973665667]&br=128000` | 200；返回 `http://m801.music.126.net/…`、`freeTrialInfo=null`、`code=200` → 免费曲目免登录可播，且代码的 `http→https` 改写与 `*.music.126.net` 白名单路径是必要的 |
| `api.qishui.com/luna/pc/playlist/detail?playlist_id=7205556248284053541&count=3&session_id=…` | 200；`media_resources[].entity.track_wrapper.track` 层级与代码一致、`count_tracks=72`、`next_cursor="3"` 分页可用 |
| `api.qishui.com/luna/h5/track_v2?track_id=6777682970883917826&device_platform=web` | 200；`track_player.video_model` 是字符串、`video_duration=30.001`、`video_list[].main_url`/`video_meta.bitrate` 与 `qishuiMedia()` 一致；`lyric.content` 为 KRC `[start,dur]<…>` 格式，`lyric.translations.cn` 已是 LRC → `timeLyrics()` 两条分支都被实测命中 |

未做的事：没有登录任何账号、没有提交任何凭据、没有安装/运行 APK、没有 adb、没有改 `src/`、`web/`、`dist/`、`.signing`。
