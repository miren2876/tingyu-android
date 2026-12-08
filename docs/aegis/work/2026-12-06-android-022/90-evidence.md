# 音源适配层：按洛雪音乐（lx-music-desktop）对齐

## 依据

只读克隆 `lyswhut/lx-music-desktop` 到 `.build/reference-022/lx`，以 `src/main/modules/userApi/renderer/preload.js`（377 行）为权威定义，逐项对照听屿的 `web/sandbox/worker.js`。

## 洛雪的事实（读代码确认，非推测）

- `lx.request(url, {method,timeout,headers,body,form,formData}, callback)`：回调是 `(err, resp, body)`，`resp` 含 `statusCode/statusMessage/headers/bytes/raw/body`；`resp.body` 会尝试 `JSON.parse`；`response_timeout` 上限 60 秒。
- `musicUrl` 的返回值校验是 `/^https?:/` —— **洛雪允许 http 媒体地址**（与听屿这轮放开明文一致）。
- `lx.env` 是字符串 `'desktop'`；`lx.version` 是 `'2.0.0'`；另有 `currentScriptInfo`（含 rawScript）。
- `lx.utils` 提供 `crypto`（aesEncrypt/rsaEncrypt/randomBytes/md5）、`buffer`（from/bufToString）、`zlib`（inflate/deflate）。
- `init` 时 sources 要与内置 `supportActions`/`supportQualitys` 取交集；`musicUrl` 的 `info.type` 取自用户所选音质档。

## 听屿原来的偏差（已修）

1. **`lx.utils` 是空的 `Object.freeze({})`** —— 脚本只要算一次签名（`lx.utils.crypto.md5`）就抛 `TypeError`，表现正是"取不到播放地址"。现补齐 md5/randomBytes/buffer；aes/rsa/zlib 抛明确错误而不是静默 undefined。
2. **md5 自身两个坑**：K 表用 `Math.sin` 现算有 ±1 浮点误差；长度字段用 `bitLen >>> (8*i)`，JS 移位量按 32 取模导致第 5 字节重复。现 K 表写死、长度改除法。三个标准向量（`abc` / 空串 / 那句 fox）全部通过。
3. **`env` 是对象 `{platform:'mobile'}`** —— 脚本按桌面版写，改成 `'desktop'`。
4. **`request` 回调缺 `statusMessage`/`bytes`，且不支持 `form`/`formData`** —— 已补，并把 `timeout` 透传。
5. **没有 `currentScriptInfo`** —— 已补。
6. **音质 `type` 固定取脚本声明的第一档** —— 改为按用户偏好（自动/高/标准）在 `qualitys` 里挑：`flac24bit > flac > 320k > 128k`，标准档优先 `128k`。

## 验证

- `md5` 三个标准向量 + 中文，均正确（脚本化校验，非手抄）。
- `source-worker-check.cjs` PASS：LX 事件注册、POST 带非凭据头、凭据形头被丢弃、拒绝依赖。
- 全量构建通过，`PlaybackModeCheck` PASS，签名与 0.1.8 一致。

## 仍然不能保证的

- 星海源是否真的调用 `lx.utils.crypto`，我无法在拿到你的登录态前实证；这轮消除的是"脚本一碰 utils 就崩"这一整类失败。
- 它的 GD 通道（`music-api.gdstudio.xyz`）我实测返回 503，属第三方服务状态，不是客户端能修的。
- 真机出声、扫码登通仍未验证。

## 包

`app.tingyu.music` 0.1.9 / versionCode 10，3,258,197 字节，SHA-256 `f048967e6eb46d537f5859fa0ef46bf5ac57eee4da62fdd19b580b7170e9bebc`。
