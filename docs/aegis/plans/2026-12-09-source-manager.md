# 音乐源管理 · 本地审核版

**目标与范围**：按用户给的 myMusic 三图，在既有听屿设计（390×844，Miuix 色板）做「音乐源 → 自定义音源 → 底部详情」可点稿；同步将同一结构接入本地 Android。保留原稿储存页、歌曲目录、曲库、现有脚本、订阅、认证和播放器。本轮只交审核，未获审核前不推送，不对用户设备安装。

**TaskStartSnapshot / 基线**：产品基线 0.2.5 / 76，发布镜像 `50833c2` clean；工作目录不是 Git checkout。已读设计工作台 `storage.html`、`plugins.html`、`settings.html`、设备设置与 tokens；已核对 `SourcePlugins`、`PlaybackResolver`、`PlaybackService`、`StreamQuality`、`MainActivity`、`web/app.js`。参考 myMusic `452edb80` 的 `LxSourcesSettings.kt` / `LxSources.kt` / `SourceResolver.kt` 仅用于 UI 和分组语义，不移植代码、账号或服务配置。

**Change Necessity**：code-change。76 版只存一个 `active-lx`，排序弹层只调候选平台列表，换 UI 不能改变实际顺序。Canonical owner：`SourcePlugins` 保存启用、脚本和顺序；纯 Java 候选表让 UI 排序和 `PlaybackResolver` 使用同一个主顺序。架构审查：需要审查设置→候选→错误继续的契约，保持现有 Worker、匹配、音质、授权和缓存所有权。TDD Route：off/skipped，增量使用可运行回归。

**行为 / 兼容**：同一档先按主顺序（网易云、QQ、汽水、洛雪、MusicFree），洛雪内按启用脚本顺序，再按原平台/既有跨平台偏好找候选；关闭跨平台不查异平台。酷狗/酷我/咪咕继续是目录与脚本目标，不提供假原生取流开关。保留旧 `active-lx` 为未设置新状态时的迁移种子，保留旧平台排序作为匹配偏好；汽水官方优先旧值导入主顺序，退出旧设置承载。关闭组不修改脚本开关，停用/移动不删除脚本。未知档位与试听继续降级，不得静默替换歌单 ID；缓存兼容严格区分来源，离线副本不迁移。详细页检查读取权限、精确脚本测试（不开始队列）、更新/本地替换预览、移动和二次确认删除。保留未更改的数据和订阅关系。

**顺序及验收**
1. `tingyu-miuix-design/plugins.html`、`custom-sources.html`、`source-review.js`、`source-manager.css` 与 `mock.json`：使用工作台模拟数据演示开关、页内排名、详情与状态；对两页和详情态量/看，沿用组件与设计变量。
2. Android `SourcePlugins`/`PlaybackOrder`/`PlaybackResolver`/`MainActivity`：独立 LX/MF 标志、多脚本选择、主顺序与同档 fallback、迁移、精确测试和安全替换；排序与禁用/恢复加 JVM 自检。
3. `web/app.js` 和共享 CSS：替换旧音源排序弹层与聚合测试，接桥保留导入、订阅及 MF 搜索；用模拟原生桥检验开关、顺序、面板、导入/替换确认与失败。
4. `node build.mjs` 构建同签名的本地审核版；比对真实前端与原型，说明媒体实测边界并停在用户审核。
