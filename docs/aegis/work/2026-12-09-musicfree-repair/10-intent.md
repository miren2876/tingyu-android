# MusicFree 宿主修复

## TaskStartSnapshot / Intent
- 用户要求：以官方 MusicFree 为参照修正宿主；指定 padao 清单插件在官方可用，听屿无法播放。附带修汽水搜索、详情封面、详情曲目点播未登记。
- 源码目录不是 git 仓库；发布镜像 `.build/gh/repo` HEAD=d75467b1738b282687f00e27587cff0efb79a5ea，仅 APK 版本记录。
- 保持版本名 0.2.5 和原签名；按构建约定将版本代码从 78 递增，不覆盖同名发布包。不改用户音源顺序、匹配阈值，不强制登录，不改第三方插件，不自动发布未验证 APK。
- 本机已有 ffmpeg；ADB 本轮为空，不能声称真机播放成功。

## BaselineReadSet / Usage
- README.md 的音源排序/跨源设置约束保留；旧网络安全说明与已改实现不符，完成后同步准确说明。
- 官方快照 `.build/musicfree-src/MusicFree-master/src/core/plugin/{sandbox,methods,normalizer,legacyCompat}.ts`、`src/core/player/sourceResolver.ts`。
- `.build/hebi-src/musicfree-plugins-master/sub/padao/main.json` 及其中七插件，版本与用户历史一致。
- 当前 `worker.js`、`SourceSandbox.java`、`SourcePlugins.java`、`PlaybackResolver.java`、`MainActivity.java`、`Library.java`、`ArtworkCache.java`、`app.js`。

## Scope / Verification
1. 正确的 axios 数据/状态/头/二进制/超时契约；不将网络取流降为 HEAD 或 UTF-8。
2. 搜索和详情保留原始 DTO、封面及条目身份；详情曲目登记并可通过既有播放入口解析。
3. 实际插件匿名搜索/详情/取流后下载并 ffmpeg 解码；不能仅 URL/HTTP200 算播放通过。
4. 完整构建及回归；无设备时明确保留真机验收缺口。

## Triage
- PatchShape: 修正现有 adapter 与 DTO 登记边界，不加备用源。
- CanonicalOwner: worker/native HTTP bridge；SourcePlugins 曲目描述与注册；MainActivity 原生查询入口。
- UpwardDrillSignal: 官方可用而宿主失败，历史测试绕过真实 bundle/二进制链路，不能由 rows=0 归因插件。
- Change Necessity: code-change。配置调整无法修正数据丢失；最小边界是现有桥、现有注册路径和回归测试。
- ArchitectureReviewRequired: yes（共享网络桥）；仅修契约，不重构引擎，不引入依赖。
- TDD Route: off；以可重复 fixture 和真实插件对照验证，不宣称现有绿测试覆盖真实宿主。
- 已确认机制：旧 HTTP 桥丢弃 Range/二进制且将非 200（实测插件 POST 返回 201）当失败；汽水搜索正常响应 456757 字节超过旧 384 KiB 上限。真实列表返回逐曲封面，旧详情通路不登记原始条目导致播放/封面 lookup 失败。汽水另有携带 CEK 的加密 MP4：对照同一高音质样本，加密原件解码失败，使用项目现有解密器后播放推进。Android 最终验收未执行。
