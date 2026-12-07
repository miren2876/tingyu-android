# 听屿（Tingyu）

Android 本地音乐播放器，miuix 风格界面。无第三方依赖（Java + 本地 WebView SPA），自建构建流程。

## 下载

最新构建：**Tingyu-0.2.0.apk**（versionCode 11，3.30 MB，minSdk 28 / targetSdk 35）

> 仓库里如果还是 `Tingyu-0.1.0.apk`，那是旧版，缺少下面这些修复。

## 0.2.0 包含的修复

音源（LX Music 自定义源协议）：

- 取链请求的 `form` 按 urlencoded 发送（原来被当成 JSON，eapi 类接口直接判非法）
- GET 请求带上脚本自己的 UA / Referer / 鉴权头（原来只有默认 UA，服务端按爬虫拒）
- `utils.crypto` 补齐 `aesEncrypt`（AES-ECB/CBC + PKCS7）与 `rsaEncrypt`（PKCS#1，NoPadding），用 NIST 向量验证
- `send` / `on` 返回 Promise；`buffer.from` 支持编码参数；`bufToString` 支持 base64；`resp` 带 `bytes`
- 音质从最低档往上试（原来只试最高档，无 VIP 时必然空）
- `musicInfo` 补齐 `interval`（mm:ss）、`musicrid`、`mediaMid`、`albumName`、`meta.qq.*`、`meta.qs.id`
- 混淆过的 LX 脚本不再被误判为 MusicFree
- 脚本网络不再按域名白名单限制（与洛雪桌面版一致），仍拒绝内网地址
- 脚本自己的 `console` 输出写进诊断日志

播放与歌单：

- 平台歌单的曲目缓存命中时也会补填原生可播放候选（原来重启后点歌报“找不到这首歌”）
- 当前曲不在候选里时从第一首能播的开始，不再整队中止
- 跨平台换源默认开启（所属平台取不到时自动换源出声，设置里可关）
- 封面下载失败重试一次，冷启动不再一直占位图

其它：

- 设置新增「关于」页
- 设置 → 播放与下载 → **诊断日志**：可复制，记录每次请求（去掉查询串与凭据）和脚本输出

## 权限

`READ_MEDIA_AUDIO`、`INTERNET`、`ACCESS_NETWORK_STATE`、`FOREGROUND_SERVICE(_MEDIA_PLAYBACK)`、`WAKE_LOCK`

曲库、歌单、歌词都只存在本机。
