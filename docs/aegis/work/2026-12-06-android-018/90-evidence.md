# 听屿 0.1.8 验收记录

## 根因（音源播放几乎不可用）

1. 沙箱 `worker.js` 的 `http()` 只放行 GET，且 `audio()` 遇到任何 `headers` 直接抛错。用户导入的 LX 源（星海 v3.2.22）用 `request(url,{method:'POST', headers:{'User-Agent','X-Client'}})` 取链，因此必失败。这是"导入了却用不了"的owner级原因，不是 UI 问题。
2. `SourceSandbox` 的请求白名单同样没有 POST 与自定义头。
3. 汽水被误判为"无可播源"：`/luna/h5/track_v2` 真实返回 `track_player.video_model.video_list[]`，含 medium/higher/highest 三档 `main_url`。
4. `publicMedia` 对 CDN 域名做 DNS 解析；用户手机 sing-box fake-ip 会把域名解析成保留地址，导致合法 CDN 被判不可播（自检直接复现失败）。

## 修复

- `worker.js`：GET/POST，`axios.post`；头白名单 = UA/Referer/Origin/Accept/Accept-Language/Content-Type + `x-*`（排除含 key/token/auth/secret/cookie/session）；Cookie/Authorization 永不外发；body ≤ 64KB。
- `PublicHttps.post` + `SourceSandbox` 同步白名单；音频 `headers` 经 `MediaPlayer.setDataSource(context,uri,headers)` 透传（仅 UA/Referer/Origin）。
- `PlatformCatalog.media()` 统一解析：网易云走授权播放地址，汽水走 track_v2 选最高码率；VIP 曲返回 30 秒试听并显式提示"完整版需要会员"；`publicMedia` 只拦 IP 字面量内网，域名交给播放器（避开 fake-ip 误判）。
- 汽水歌词：`lyric.content` + `lyric.translations.cn`（官方中文翻译），KRC 转标准行字幕。
- 搜索栏按用户选中的 `search.html`：`source-link` 44px/12px 灰字 + `result-tabs` 44px、gap 24px、无背景、选中加粗；移除带底色的分段控件和 select。
- 登录：网易云 WebView 放开 `*.163.com|*.126.net|*.127.net` 主框架、启用第三方 cookie（登录 iframe 需要）；两平台都加"从剪贴板粘贴"。

## 证据

- 真实接口：汽水 `track_v2` → `highest` 档 CDN `HTTP 206 audio/mp4`；`track.duration=240560`、`video_duration=30001` → partial=true；`translations.cn` 存在。
- Node：`source-worker-check` 新增 POST 断言——发出 `method=POST`、body 正确、`user-agent` 保留、`Cookie`/`Authorization` 被丢弃、媒体 headers 不含凭据。
- JDK：`PlaybackModeCheck` 通过，含 CDN 域名接受（不做 DNS）、回环拒绝、明文 HTTP 拒绝。
- 浏览器（模拟原生桥）：`result-tabs` computed `gap=24px`、`height=44`、`background=transparent`；旧分段控件与 select 已不存在；来源切换反映到 44px 来源行；汽水曲目点击进入原生播放并带原曲目 ID；360/390/430 无横向溢出、无 JS 异常。
- APK：`app.tingyu.music` 0.1.8 / versionCode 9，3,217,236 字节，SHA-256 `a81f5de1f00d2683aa3fb8e5d7caf66850ad2968b3fe49715fdbb48a623d1f28`，与 0.1.7 同签名。

## 未验证

- 真机 `MediaPlayer` 播放汽水 m4a、LX 真实取链（依赖该第三方服务与用户网络）、网易云扫码/网页登录成功。
- 汽水仍无可用扫码或短信授权；账号页已写明只能核验用户自己的会话。
