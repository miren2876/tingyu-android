# 听屿 Android 审核对齐与发布 · 检查点

目标 `goal-d19573c0-4871-4f2d-9767-ecc99a2024af`；父计划 `docs/aegis/plans/2026-12-21-app-parity-release.md`。用户明确授权完善、构建和上传到当前已核实仓库；不装机、不动真实账号/服务器。TDD off，本地 inline。

- 出发点：非 Git 的 `tingyu-android` 本地 v77 正在使用；镜像 `.build/gh/repo` 干净，`main/origin/main` 与 GitHub 远端 `50833c2` 相同。旧包 `Tingyu-0.2.5-76.apk` 在仓库根，无 Release 候选，不动旧包或旧标签。
- 已完成：读设计验收、生成自建列表/日推/播放器交接；看现有 App 播放、列表、引擎，证实无需迁入原型 Mock。基线 `node scripts/verify.cjs` 通过。APK 77 现存且 SHA-256 与审核记录一致。
- 77 已有差异路径（需作为已审核原生底座复核后发布）：`AndroidManifest.xml`、`README.md`、`build.mjs`；`scripts/{PlaybackModeCheck.java,verify.cjs,PlaybackOrderCheck.java}`；`src/app/tingyu/music/{MainActivity.java,PlaybackResolver.java,SourcePlugins.java,PlaybackOrder.java}`；`web/{app.js,icons.svg,index.html,source-manager.js,source-manager.css,sandbox/worker.js}`。这是本轮开始前快照，后续用准确白名单对比镜像。绝不拷贝 `.signing`、`.build` 或私有记录。
- 已完成首批 Android 前端：`web/app.js`、`web/android.css`、`web/icons.svg` 与 `scripts/AppParityCheck.js`。390×844 Playwright 模拟桥测到自建歌单两行/72 高/48 封面、编辑按钮与目标，日推贴右上（240 宽）、外部关闭、实际 `recommend-daily` 桥调用/原页呈现/不动播放与发现，设置仍用普通弹层，翻译线性图标可切换。模型自检和 JS 语法通过。工具的 Playwright 文件加载只准 profile 根，实际通过内联函数验证本项目仅回环预览，不访问生产平台；可复用脚本的缺译文在下一批加测。
- 已完成第二切片：390×844 Playwright 模拟桥验证清空确认/取消/换曲保护/关闭不误开、搜索仅重试失败来源的原页码且成功结果不闪退、换关键词拒收旧响应、续播只发 toggle 不重建队列。原有 20→509 首平台下拉刷新、失败保留、只导入勾选扫描项也运行通过。WebView 不是手机真机。
- 已构建并验收 `dist/Tingyu-0.2.5-78.apk`；全构建、模型、Worker、订阅、QQ 状态、JVM 播放/源顺序/缓存/音质和 APK 检查通过；包名 `app.tingyu.music`、versionName 0.2.5/versionCode 78、min 28/target 35、不添加权限。4,389,723 字节，SHA-256 `f3351c523a077e4db985430228a798e484c993811c813a415480f3bdd5757661`，与 77 同一 v3 证书 `8d4adacefe5cdd2c7bab57bab23bf04ec347f06b6656c4b1c6f8388b55af6647`。实际打包资源与源码逐字节一致，未含 Mock、测试 fixture 或签名文件。
- 发布已完成：18 个经审查的源码文件快进 `miren2876/tingyu-android` `main` 至 `aa9d8c895e273266d515361341752fcc3cc52990`；三个保留的扫描命中为旧提交中未改且只使用保留测试域名的假数据。不含凭据、内测包、草稿或者发布脚本。旧包保持原链接。GitHub Release `v0.2.5-78` 已发布为 prerelease，已对最终标签和新附件重新下载核验。证据见 `90-evidence.md`。测试回环端口已停止，未安装、联网试播或改服务器。