# 洛雪取流速度对照与修复

## TaskStartSnapshot
- 用户要求：对照本地 mymusic 播放取流实现，优化听屿，重点洛雪。保留音质偏好、同档来源顺序、跨平台开关、严格同录音匹配；不以低音质换速度，不新增 WebView 路径。
- 本地主源码目录无 .git；发布镜像 .build/gh/repo HEAD=f12871c（265）。当前手机最后记录为265；此前用户已允许 adb 调试，但本轮安装需成批确认。
- 参考：.build/mymusic-src/myMusic-main/.../LxSources.kt、LxScriptEngine.kt、SourceResolver.kt；听屿 PlaybackOrder/PlaybackResolver/SourceSandbox/LxQuickEngine/LxHttp。
- README 仍停留旧版本，不作为当前运行时事实。Aegis 调试引用 root-cause-claim-contract.md、advanced-debugging-governance.md 工具返回不存在，未伪称已读。

## 决策与边界
- Change Necessity: code-change。当前两层降档与平台去重违反同档跨源后降档契约，且双线程HTTP队列/累计120请求静默丢弃会放大等待。仅调超时或取消跨平台不能修复。
- PatchShape: 调度责任回归已有 PlaybackOrder；CanonicalOwner: PlaybackOrder 负责档位与来源顺序，LxQuickEngine 负责单请求执行和资源界限，SourceSandbox 负责任务回调生命周期。
- Ripple: 多脚本、跨平台开关、音质偏好、取消切歌与缓存引擎均须回归；保留网络域名/TLS/跨域头隔离边界。
- ArchitectureReviewRequired: yes（已有两层调度契约），不引入新架构；不并发调用同一脚本平台，不抢跑档位。
- TDD Route: off（用户配置）；仍新增可运行自检覆盖质量计划及HTTP界限。
- 先不加入预取、DNS替换、失败缓存、新依赖、来源自动重排，避免影响设置与错误恢复。

## 证据与进度
- mymusic: LxSources 按脚本缓存引擎；不同脚本1500ms hedge，同脚本平台顺序；单次15s/总30s；LxScriptEngine 使用OkHttp.enqueue不经2线程阻塞队列；SourceResolver有URL缓存与下一首预取。
- 听屿: 外层平台去重忽略脚本ID，内层顺序降档；每次至多12s但无整次截止时间；网络池2线程；请求与timer累计到120后静默不回调。SourceSandbox取消后旧线程finally还能清空新任务并重复回调。
- 以上为代码证据，性能改善尚未实测；UnknownHost/SSL失败具体域名仍未知。

## 验证计划与停止点
- 测计划：FLAC遍历所有启用脚本/平台后320，开关关不跨平台，standard不升级，多脚本不丢，脚本无该档不伪造请求。
- 运行全部构建自检；在线歌单冷启动与连续切歌日志分阶段测量，未实测不称速度改善完成。
- 已实现：PlaybackOrder只在声明档位排LX；PlaybackResolver不再按平台丢脚本/档位，单次exact；网络池2→8；请求/timer改为在途计数而非引擎生命周期累计；取消后的旧回调不能清理新任务；单次取流有总截止时间且传播线程中断；共享OkHttpClient、空POST兼容、有界响应读取与域名/耗时日志。
- 运行 node build.mjs：全套自检与新LxHttpCheck通过，签名/ZIP/DEX检查通过。266 SHA256=11B25BFA73AED9C5C921B23B4DDCBD44C1C83358B9E90F9C4E71CB17C7453C7A；stage=.build/apk-4gsVEz。
- 用户本轮明确选择仅构建上传、手动测试，不安装；未进行新的adb测试。性能改善是代码机制预期，不是实测速率承诺；同档多个失效来源仍可能等待。
- 复核历史声明：type标签是请求档位而非真实格式证据；此前把UnknownHost/SSL全归为网络根因没有充分证据。当前不扩大音质真实性声明。
- 发布前逐文件diff已审查；106 SHA256=8D625C7060C1B08BE3D3759F92C6A707F92667709C671394FD8171BC7242891E。无账号、数据、TLS或匹配阈值改动。未加入预取/URL缓存/脚本hedge，避免未经验证改变调度契约。
- 266用户日志证明回归：脚本初始化后各平台立即失败且无HTTP请求。复现 `LxRuntime.qualities(...,true).removeIf(...)` 抛 UnsupportedOperationException（Collections$SingletonList.removeIf）；精确路径不可修改集合与引擎过滤冲突。266原自检没有覆盖该组合，构建通过不能证明端到端可播。
- 267 Decision: code-change；修复边界仅LxRuntime精确路径统一返回可修改ArrayList、SourceSandbox保留异常类型。音质计划/跨平台/网络策略不变；无新增fallback/owner，ArchitectureReviewRequired=no。新增精确及空列表过滤回归，旧代码明确失败，修后通过。
- 267全套构建自检/签名/APK检查通过；SHA256=F3117AA1C72AA14FD209BB7B7736E40FE578FF60EBAED987D372E4C6D8805199，stage=.build/apk-6rWsHs。按用户上轮选择不安装；仍需用户确认真实播放与速度，不能宣称全链修复完成。
