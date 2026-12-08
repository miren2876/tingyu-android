# 听屿 0.1.8 · 团队整合验收

## 分工（写范围互不重叠）

- native-player → `src/`（task-1）：播放回退链、沙箱 tag、账号三态、清单 configChanges、脚本自声明域名、搜索补封面。
- web-ui → `web/`（task-2）：搜索四态、详情重试、播放器提示分层、歌单导入目标与改名删除、账号步骤、音源页、歌词配额。
- verify-audit → 只读（task-3）：`docs/aegis/work/2026-12-06-android-019/audit.md`，P0 0 / P1 4 / P2 10。
- 主 agent：契约核对、独立复核、构建验签、界面回归、汇报。

## 用户报错的根因

「GD接口失败: 获取服务器令牌失败，请检查网络后重试」= 星海源请求自己声明的 API 域名（yy1.zddyr.top / music-api.gdstudio.xyz / api.chksz.com 等），而听屿只放行脚本文件所在域名，请求被白名单拦截后脚本包装成这句文案。修法：`SourcePlugins.declaredHosts()` 从脚本提取自声明域名（实测抓到 6 个、不误抓 `index.js` 等文件名），导入时并入 hosts 并展示，上限 12→20。

## 团队修掉的实质问题

1. 切歌会掐死界面搜索：沙箱单例后 `cancelPlayback()` 无差别取消 + `finish(null)` 不回调 → 搜索永久 loading。现按 tag（PLAY/LYRIC/SEARCH/INSPECT）取消，且取消必回结果。
2. 试听提示被 `resume()` 清空：新增 `notice` 字段，`error` 仅在无真错误时镜像。
3. 音频请求头没过滤：原实现把 `JSONObject` 每个 key 都塞进 MediaPlayer header map；现只放 UA/Referer/Origin。
4. 播放无回退：LX 取链失败原先直接 `failedTrack`，现 LX → 平台 → 才失败，并区分"音源失败/平台未授权/仅试听"。
5. 转屏丢登录态 → Activity 加 `configChanges`；断网误判会话失效 → 只有 `Rejected`/`SessionGone` 才 invalidate。
6. 网页登录把"打开登录页"当成功 → 现必须取到含 `MUSIC_U` 的 cookie。
7. 网易云搜索结果无封面 → `wy-songs` 批量补 `/api/song/detail`。
8. 歌词占满 localStorage 导致歌单/喜欢全部保存失败 → lyrics/translations 各 120 首或 200 万字符封顶，配额不足时弹"清理旧歌词"并重写本次修改。

## 主 agent 亲自跑的界面回归（stub 桥，390×844）

`tabs-44-24`（24px 间距 / 44px 高 / 无底色）· `merged-results` · `trial-badge`（汽水显示"试听"）· `neutral-thumb`（无封面用中性块而非同一张风景图）· `keyword-kept-on-tab` · `artist-round-avatar` · `player-trial-noseek-lock`（试听提示可见且进度条未禁用）· `lyrics-menu-only`（匹配歌词/导入 LRC 只在「···」内）· `accounts-steps` · `lx-no-json-form`（无手填曲目 JSON）· `enable-lx-clears-badge`（启用 LX 后试听标消失）· `import-target` · `no-overflow`（360/390/430）· `pageErrors=0`。

追加自证：追加到已有歌单 → 旧歌单 1 首变 2 首（`local-1`,`wy-1`）、未新建歌单（count 仍 1）、跳转 `#playlist/keep-list`。

文件完整性：app.js 1510 行 / 5568 汉字 / U+FFFD=0 / mojibake=0；model.js、android.css 同样干净（队友曾报一次编码事故，已恢复，此处为独立复核结果）。

## 构建

Node 模型、Worker（含 POST + 非凭据头）、JDK 原生自检、aapt2/link、D8、zipalign、签名、APK 载荷全部通过。`app.tingyu.music` 0.1.8 / versionCode 9，3,245,911 字节，SHA-256 `313d75ef2b940ad7894185aaa8033cb51d9565bb19ed77df08fbbaada75010ae`，证书 `8d4adace…f6647`（与 0.1.7 一致）。

## 未验证 / 做不到

- 真机：MediaPlayer 播汽水 m4a、LX 真实取链（依赖第三方服务与用户网络）、网易云扫码或网页登录成功、转屏后账号保活。
- 汽水免登录实测 6/6 全是 VIP 曲，只有 30–60 秒试听；完整播放需要会员会话（未验证）或 LX 音源。
- 汽水没有可用扫码/短信授权；公开歌单导入不需要登录。
- 共享沙箱仍不排队：搜索进行中点歌会走平台回退（有文案，不静默）。
