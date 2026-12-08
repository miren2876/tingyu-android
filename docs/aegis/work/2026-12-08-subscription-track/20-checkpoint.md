# MusicFree 订阅 + 汽水 track_v2

## 授权与目标
用户要求两项一起完成：指定 padao MusicFree 订阅一次批量导入、保存订阅与更新；汽水 track_v2 官方音频和歌词接入，同时保留音源播放与选择。versionName 不超过 0.2.5，版本代码递增，发布源代码和最新 APK。无服务器/系统设置改动，无删除账号、旧插件或歌单。

## TaskStartSnapshot / 基线
- 工作区 D:/A/Deepseekharness/awesome/tingyu-android 不是 git 仓库；发布副本 .build/gh/repo 是 git 仓库且启动时 clean。基线 manifest versionCode=74；最近发布 a26b5a0（需发布前复核）。
- 已读 README、mobile-platforms/20-checkpoint、SourcePlugins、SourceVersions、SourceSandbox、worker.js、PlaybackResolver、PlaybackService、PlaybackCache、PlatformAccounts 签名段、PlatformCatalog 播放/歌词段、MainActivity 桥、前端导入与事件。
- 历史文档有未经验证/过时推断：不能从“有 items / 缺 status_code”推断实际播放成功，也不能从未登录错误断言接口无需签名。本轮按真实媒体与回归测试验收。

## Change Necessity / 边界
Decision: code-change。仅放宽体积不能实现订阅；仅有 track_v2 响应不能播放 CENC。Canonical owner：SourcePlugins 管脚本存储/校验、独立订阅记录管清单队列；Qishui API 客户端统一签名请求，PlaybackResolver/PlaybackCache 接入媒体。不能继续向 Activity/PlatformAccounts 添加下载与加密职责。
PatchShape: 跨模块 producer/consumer + 新持久订阅 + 官方/音源候选。ArchitectureReviewRequired: yes（局部职责与契约审查，不改架构/框架）。TDD Route: off；必须保留可运行自检。Minimality: 复用隔离 Worker、偏好存储、候选回退、缓存与歌词格式，不添加安卓第三方依赖。
Retirement: 只收拢签名实现到统一客户端；原有音源、试听/授权限制、单脚本导入保留。订阅移除只移除订阅关系，不删除已导入插件。更新同 ID，保留启停、域名许可与旧代码（失败不覆盖）。

## 执行计划 / 验收
1. 核对指定 7 插件真实依赖，统一脚本/更新上限，提供批量队列、进度/取消、部分失败汇总、稳定 ID 与订阅更新。
2. track_v2 签名请求；解析可授权档位、加密标识、歌词；只用响应中提供的密钥，未知加密明确失败。偏好“官方优先/音源优先”保留，失败进入已有候选，下载/解密原子缓存。
3. Worker 旧 LX/MusicFree 回归 + 真实 padao inspect；订阅重复/部分失败/更新/取消检查；MP4 CENC 固定向量及真实音频解码验证；真实签名/播放接口；浏览器窄屏导入界面流程。
4. 编译/构建/差异审查/最新发布与远端哈希。真机未测不得声称验收完成。

## 当前
active: 75 版交付候选已构建，准备发布。已执行：七个真实 padao 脚本 Worker inspect 全过（含 crypto-js/he）；旧音源回归全过；订阅 URL/去重/非法协议解析通过；390×844 浏览器 stub 验证读取清单→全部导入→汇总且无水平溢出；合成 CENC AES-CTR 往返/偏移/编码恢复/截断拒绝通过；真实签名 track_v2 音频 8,398,664 字节经 Java 解密，既有 ffmpeg 全程解码/转码 207.21 秒无报错。完整 build.mjs exit=0，APK payload 30 assets，versionCode=75，SHA256 114815cbb37a4fd9cc98ad02541ed81b6d726530af92211d01ea136481a2a453。未验：真实 Android 订阅持久更新/取消及官方播放→音源切换；七插件后端可用性；逐字高亮；openhongguo 对汽水业务签名有效性。保留旧播放/单插件导入，不修改服务器。下次优先真机验收，失败更新不覆盖旧版。调查说明：直接 fetch 指定 github.io 被工具 SSRF FakeIP 防护拒绝，改读 GitHub 仓库对应源码，不绕过该防护。旧本机签名进程 pwsh-94db7c507ed944ec 与预览 pwsh-63d9a4c11c9249ac 在运行；不启动重复服务。Aegis durable-work-guidance 引用在当前安装路径不可读，使用本手写单一续跑载体。
