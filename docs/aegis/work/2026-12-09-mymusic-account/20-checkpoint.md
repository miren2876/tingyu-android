# myMusic 账号功能移植

## 当前用户授权
移植 mytv-android/myMusic 的播放上报、正常会员福利领取、平台登录/歌单读取与修改、个性化；保留听屿现有音源。用户询问能否像 myMusic 一样无需自己的电脑部署签名器。未授权实际对真实账号修改歌单或领取权益，开发与模拟测试不等于执行这些业务操作。不可伪造播放记录/时长。

## 已核对证据
上游固定 commit 24d06a8b5e6f34bd149a3ea84ddc4028110bffff。参考文件下载在 .build/mymusic-account-reference，只读使用。已读 SodaProvider.kt 1380–1529、4047–4090，SodaPlayReport.kt 45–164，SodaWelfare.kt 20–129；已取 PlaylistEdit/Collection/NativeProvider/PlayReportHub/许可，尚未全文审查。
- myMusic 的整曲签名仍为外部 HTTP POST /sign，不是 Android 内置原生签名；默认 SodaM 公共实例，THIRD_PARTY_NOTICES 说已获作者许可。Token 不记录、不复制到听屿。源码许可不等于第三方服务使用许可。
- /sign 参数 url/method/body/ts_ms/headers；响应 headers + device_id + 可选 ms_token/a_bogus。myMusic 对齐返回设备号、附加查询参数；429/503有限重试。听屿需审查并补齐，不能只拷默认地址。
- 默认公共实例为明文 HTTP；现有 payload 带 Cookie，直接接入会暴露凭据。不静默改到公共实例，不主动发送真实 Cookie 到新服务。电脑免部署可采用获准远程实例，优先HTTPS/私有加密网络；不声称当前可用性已测。
- 播放上报三通道：MCS applog（无 Cookie，无应用签名）、签名 action(play)、最近播放；个性化推荐 played_media 回传真实已播时长。底层 BasePlayReporter 尚待读取。QQ/网易云/酷我/千千另有上报模块，需按平台能力核对，不全部泛化为汽水协议。
- 福利 commerce_info includes treasure/play_entitlements/activity_free_vip/membership；apply_free_vip 空JSON，按 apply_status 判断；源码声称两者无需应用签名，这只是源码事实，真实账号尚未测试。会员活动资格和任务由服务端决定。

## 实施计划与边界
Decision: code-change，跨模块高风险，ArchitectureReviewRequired=yes，TDD模式off但保留小型可执行状态机/请求体回归。先统一签名与设备身份，再实现真实播放时间状态机→推荐反馈→会员只读/手动领取→平台歌单写入与确认→补齐平台能力。
1. 签名统一所有请求方法/返回URL及设备身份；审查现有QishuiPlayback读取的偏好名和登录保存名是否一致（未核验，不得断言已正确）。
2. 真实播放仅prepared且playing时累计单调时钟；暂停/seek/切曲/失败/退出不同事件；关闭开关默认不发送，明确隐私说明，账号切换不串记录。音源匹配到的不同版本不得谎报原平台曲目。
3. 福利状态只读，用户点领取才写；不保证有资格，不自动刷任务。
4. 平台歌单新建/改名/公开性/增删曲/排序/删除，校验本人所有权，写前确认，失败保留列表，写后服务端读回。平台不支持的行为明确禁用。
5. 原账号加密槽/扫码/WebView二验复用，不替换成第三方脚本登录；QQ/网易云等逐项核对上游真实能力。
6. 本地协议及状态回归、浏览器模拟交互、可授权真实接口读验；不因build通过宣称真机成功；完成后versionCode递增、versionName<=0.2.5，GitHub只保留最新APK。

## 执行状态
仅调研、计划与参考下载，没有改产品源码、APK或服务器。当前基线75/8518de2，需改前重新read。Todo调研in_progress，其余pending。原goal已complete；修改objective后仍complete，resume被工具拒绝，未建立可自动续跑的有效goal；不得谎称后台自动运行。无子agent授权，因此未启动子agent。
