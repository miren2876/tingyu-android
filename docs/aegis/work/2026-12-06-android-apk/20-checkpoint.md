# 检查点

- 当前范围：已定 390×844 听屿界面、原生音频内核和本地音乐库，产出可签名 APK。授权音频自选文件与 HTTPS 直链；平台私有账号授权和 JS 插件运行未具备接入依据。
- 现有环境已通过 `javac -version`、`aapt2 version`、`D8 --version`、`apksigner version`。复用工作区 android-apk 下的 SDK 37.0 / Build Tools 37.0.0 / JDK 21；不安装依赖。
- 参考资料：YinDong v6.4.4 发布说明和自定义 API 配置文档，已确认不是内置授权音源；听屿设计交接位于原设计 handoff 子目录。
- 已产出 `dist/Tingyu-0.1.0.apk`；Node 构建入口已替换不适用的 PowerShell 入口，包内资源路径验收会在导出之前运行。歌单、本地音乐、原生播放与构建均已实现；签名、元数据、资源、自检和浏览器模拟原生接口回归见 `90-evidence.md`。
- 未在 Android 设备安装；在取得用户批量确认前不做真机写入。私有平台授权/同步和 JS 插件不是本次内测包能力。
