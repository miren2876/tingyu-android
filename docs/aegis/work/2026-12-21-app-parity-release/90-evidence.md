# 听屿 Android 0.2.5（78）发布验收

- GitHub 源码：`main` 从 `50833c2` 快进到 [`aa9d8c895e273266d515361341752fcc3cc52990`](https://github.com/miren2876/tingyu-android/commit/aa9d8c895e273266d515361341752fcc3cc52990)。18 条公开路径通过暂存字节、凭据模式与 `git diff --check` 审查。没有把内部测试包、密钥、内测日志和工作台 Mock 同步到源码。
- [Release v0.2.5-78](https://github.com/miren2876/tingyu-android/releases/tag/v0.2.5-78) 已发布，GitHub 标为预发行，标签与上述提交相同。[下载 APK](https://github.com/miren2876/tingyu-android/releases/download/v0.2.5-78/Tingyu-0.2.5-78.apk) 已在发布后重新下载核验：4,389,723 字节，SHA-256 `f3351c523a077e4db985430228a798e484c993811c813a415480f3bdd5757661`。本地 `dist/Tingyu-0.2.5-78.apk` 相同。原仓库 76 历史文件保留。
- 同签名：78 与审核包 77 均通过 `apksigner verify --verbose --print-certs`，同一个 V3 证书 `8d4adacefe5cdd2c7bab57bab23bf04ec347f06b6656c4b1c6f8388b55af6647`。包名 `app.tingyu.music`，versionName 0.2.5，versionCode 78，minSdk 28/target 35。32 项资源和 DEX 检查通过，实际 APK 的更改页面与源码逐字节一致。
- 本机启动 `build.mjs` 成功。模型（含导入/备份与 LRC）、PCM 验收、Worker 沙箱和兼容、订阅、QQ 状态、JVM 播放/缓存/音质/源顺序/版本及数据样例测试均通过。
- Playwright 本机 390×844 汇总：真实 App HTML 配合模拟 Android 桥验证自建歌单紧凑行、编辑目标、日推菜单锚定/取消/按实际来源请求、不改播放与发现、翻译图标开关；续播不重建队列，清空确认取消/换歌保护/关闭后不误开，搜索按失败来源与原页码重试且拒收过时回调。原有平台刷新 20→509，失败保留旧数据；本机扫描模拟的进度、禁止自动加入及只加入勾选项也运行通过。`scripts/AppParityCheck.js` 保留回归脚本。
- 范围：没有操作手机、真实账号、真实曲库服务或用户服务器；Playwright 不是真机联调。QA 回环服务已停止。