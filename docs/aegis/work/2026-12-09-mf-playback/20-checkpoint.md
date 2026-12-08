# MF 多插件统一播放

用户明确要求：直接点原歌单、汽水推荐让MF自动匹配播放；MF多个独立启停、搜索来源选择、播放候选顺序；LX仍单选不抢占。myMusic账号移植本轮暂缓不丢范围。
TaskStartSnapshot: 产品基线75；工作目录非git，.build/gh/repo为发布镜像。已读SourcePlugins/PlaybackResolver/TrackMatcher/worker及app来源搜索/启用相关段。
Decision: code-change。ArchitectureReviewRequired=yes：跨存储/bridge/worker/播放候选契约局部审查。TDD off，非平凡逻辑需可运行用例。复用TrackMatcher.score及现有inspectResult/offer/失败next候选；MF搜索必须保留raw曲目后传getMediaSource。新增MF私有状态键，不改active-lx，不删除旧插件/账号/曲库。
顺序：保留音质外层和LX原候选，MF按独立可调顺序参与每档候选，同一平台不依赖cross；跨平台MF需用户打开既有跨平台换源。不伪造ID、不隐式启用、失败不中断其他候选。不把加载检查当取流验收。
验收：MF匹配分数与不同版本拒绝、完整raw对象传递、音质参数、空结果/禁用/失败下一源、LX回归、UI启停排序搜索、全构建。手机实测与真实后端可用性单列未验。当前：实现完成，76构建exit=0，待同步发布。新增MusicFreeMatch（平台别名、音质映射、保留raw、按既有score匹配且拒绝同分不同ID）；SourcePlugins新增独立mf-enabled键与mf-order；PlaybackResolver每档加入MF队列，使用每曲resolver的独立沙箱并串行search→play→媒体检查，失败advance；MainActivity新增两个桥方法；app卡片独立开关/上移下移，禁用不再出现在全局搜索来源；worker按low/standard/high/super转发音质。保留LX、原平台、缓存和订阅。没有重构现有平台排序成全新统一排序，MF只维护自己的顺序。无数据删除。
已执行证据：七个真实插件inspect通过；Node Worker回归（旧LX/搜索/取链/歌词/凭据头过滤）通过；新增四档音质与保留自定义raw字段用例通过；JVM MusicFreeMatchCheck：不同版本/歌手/歧义/空结果拒绝及字段身份通过；390×844浏览器模拟桥验证两个MF+一个LX同启用、下移调用、停用MF后LX保持启用且无水平溢出。完整build.mjs通过APK签名/30资源/DEX校验，76 SHA256 002e678b199eec59541382515fb49b2ec936e373d840e7bca2f3a1a9915370c8。
未验：真机原歌单通过MF匹配实际搜索→媒体播放、原生取消/失败跨插件切换、重启启停排序持久化、七插件真实后端。不能把fixture/编译成功当端到端成功。下一步优先用真机的原歌单汽水曲+跨平台MF验证。myMusic账号/会员/上报尚未实施，另checkpoint保留。
