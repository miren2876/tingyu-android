# 平台 Cookie 登录与 QQ 音乐扫码方式

依据：用户要求对照 myMusic 增加对应平台 Cookie 登录、QQ／微信两种扫码（QQ 音乐账号），并将实为 Cookie 输入的旧「粘贴已有会话」改名。基线为已发布同签名 92。myMusic `e6e6f02` 的 `QQLoginPage`、`QQProvider` 文件已核验同一提交。

- `PlatformAccounts` 继续唯一持有本地加密会话、校验及换号。三个当前已有的平台复用 `importLocal` 原生私密输入；明确 Cookie、不过日志或音源。错误、取消、超时不切换或清理旧账号。QQ 新成功方法可成为所选账号，同时保留旧的网页／手机客户端两个加密记录；未新增记录时保留原选择优先级。
- `QqLogin` 用官方网页完成 QQ 扫码轮询，在本次扫码完成后向固定官方授权端点交换一次受状态保护的 code。微信扫码按参考的官方二维码/确认/QQ 音乐兑换流程；只认本次二维码主题、HTTPS 官方目标、返回码、真实 QQ 音乐凭据和本人资料。复用 `QqMusic` 的账号及业务请求；不能凭空建立 QQ 数字编号。保留旧 QQ 音乐 App 扫码为备选和恢复已有登录。
- 改 `MainActivity` 本地桥与 `web/app.js` 选项、账号设计稿文案。登录功能不调整三平台播放上报默认值或给脚本凭据。没有实际扫码账号，离线验证登录会话规则、一次性 OAuth 回调/失效/取消、只发送到指定平台和现有歌单及报告回归，用实际页面检查方法选择和两尺寸。沿用 0.2.5、原签名与 APK-only `main` 发布，不代装或操作真实账号。

TDD mode=off、内联。先完成可复用 Cookie 入口和账号身份边界，再接 QQ 与微信扫码验收，最后构建回执。反例：格式无效、被拒凭据、非本次扫码、账号不符、不是 QQ 音乐令牌、只含微信标识不用于 QQ 数字账号上报。

## 93 离线交付核对

阶段 `.build/apk-LZjpLO`，SHA-256 `6a8cfd432d00caa0e085328022a2a642e363daa3d56ed934e0380a2688938ae5`，原证书与权限不变。`PlatformCookieLoginCheck` 对 Cookie 过滤、OAuth state 与端点、合成 QQ/微信兑换与本人核验、旧记录选择及数字账号边界均通过。390×844 与 375×667 的浏览器模拟选项验证分别触发三平台 Cookie、QQ、微信和旧扫码备用桥，无输入真实秘密。原安卓构建、播放上报、音源变量、汽水读回也通过；没有实际平台扫码或账号登录的结论。仅新增 APK 至 GitHub `main` 根目录，提交 `369c9c243cb80a1c0e6a107cebed6c78a190183d`、blob `a23e4f6cf8aebd0cc53455156ff28780b95ac3b6`，无 Release。

## 95：扫码修复与 Miuix 授权窗口

用户反馈网易云重复显示未收到扫码状态、QQ 扫码码面太小且不能截图。基线 94。以现有 `NeteaseLogin` 比较 myMusic 的创建／轮询协议，并核对匿名等待阶段，保留真实 803 后的本人核验和网页备用。`QqLogin` 只显示当前官方 WebView 同一张二维码原图，QR 等待期间允许截图，不重新申请另一个二维码；未显示码、核验、Cookie 和签名器令牌窗口仍保护。其他平台的授权流程不改。

共用一套原生 `MiuixSheet` 外壳、表单和按钮；保留官方网页登录内页，签名器测试仅按操作者明确点选的表单测试，不代填、不代保存。洛雪取源测试用已有 Miuix 的可选行替换系统 `select`，保留查询词和唯一选中平台；MusicFree 不加不需要的选择。TDD mode=off，内联。以匿名扫码状态、受控登录响应、两尺寸真实浏览器选择行为、原有播放/变量测试和同签名验证验收，再仅将 95 APK 上传 `main`。不代装、不给账号授权、不访问真实签名器。

95 验收：匿名 HTTPS 对照显示旧 94 的创建／未扫码轮询为 200／801，参考的 interface 客户端 type 3 也为 200／801，故真实设备的失败原因仍待可见状态码。`LoginQrPresentationCheck` 验证同一 type 3 生成和轮询、801/802/803/800、HTTP 403 与限次暂时错误区分、确认后只提取允许的 Cookie、QQ 原图 PNG 校验。浏览器在 390×844/375×667 使用洛雪测试 Miuix 单选，保留输入且模拟请求正确，没有真实音源调用。构建阶段 `.build/apk-wDEIX6`，SHA-256 `1b5e367863e63239adda82c65884577ab9b0aa28a19f40c831b577d41cdce767`，原签名与权限不变，未装机或验证真实账号成功。GitHub `main` 根目录仅增加 95 APK，提交 `bdefc483c8683e3964780242e76313a611e1d970`，blob `fd5895485687d0d7ed9cc0b0d4686b0ae59a9f4a`，无 Release。

## 96：QQ 回执及二维码截屏边界

95 真机反馈已扫描 QQ 仍在等待。旧实现只在 Graph 跳转到固定页面并结束加载才读 Cookie；参考 myMusic 从官网 WebView 官方 Cookie 范围独立观察授权。96 用本次展示新二维码后的新 `p_skey` 和同一来源的编号确认，拒收旧键，不清理账号、不拼不同域的编号与密钥。保留 OAuth state、同一二维码图片、平台本人校验及取消保护；早于整个页面加载结束即可显示，原图未更新不重新编码，窗口前台但官网页被不透明的二维码面板覆盖。真实手机上的完整授权是否解决仍需要用户核对。

网易云与 QQ 的微信码仅在有效二维码已可见时开放本窗口截图，结束或失效立即恢复保护，其他窗口不改，不绕过扫码平台本身的限制。TDD mode=off，回归旧令牌、未出码、错配编号、新有效成对授权及截屏阶段。原证书仅上传 96 APK；按用户新指令，同一提交移除 GitHub `main` 根目录旧听屿 APK，不动其他文件、本机产物和 Git 历史。

96 验收：构建阶段 `.build/apk-5tBAwB`，SHA-256 `438c83d08247dd179eb6a334e01b9235601be33555145566c20cd6d370059d83`，原证书、相同权限。`LoginQrPresentationCheck` 验证仍用官方码原图和 `p_skey` 同头身份、拒绝旧钥或无账号证明；原生图脚本离线执行确认同图不重绘、重新显示时可绘制、刷新未完成不显示旧码；真实响应、登录、截屏和耗时仍未在用户手机上验证。三平台会话、上报、推荐、变量全通过离线回归，没有操作手机。正常提交 `e8cdbda9f6e38a9f2c97ab6853cb7af5ffccb5b7` 将 GitHub `main` 根目录的 9 个旧听屿 APK 替换为 96，96 blob `7e1ae0ea2785227d1d8bc107800677b8a4efd9c6`；旧提交及本机产物保留，无 Release。

## 97：修复 QQ 官方确认回跳

用户确认网易云已能登录；QQ 失效的是手机 QQ 扫完码点「登录」之后，不是听屿登录入口。对照 QQ Music 的公开鉴权实现，包含与本程序相同的 Graph `login_jump` 和应用标识的流程，先到 `https://ssl.ptlogin2.graph.qq.com/check_sig`。96 白名单仅允许最终 Graph 跳转，漏掉官方中间主机，无法在这一步建立本次会话。只在 `QqLogin` 安全匹配处补精确 HTTPS 地址并观察同一来源的 Cookie；保留原有账号校验、拒绝旧键和其他权限。物理设备是否还存在别的卡点未知。TDD mode=off：在冻结 96 类复现放行最终回跳但拦中间一跳，验收新旧域名范围和其他登录回归，始终不操作手机或账号。按用户规则 `main` 仅保留最新签名 APK，无 Release。

验证：冻结 96 `.build/apk-5tBAwB/classes` 运行 `QqQrRedirectCheck baseline`，复现 Graph 最终地址放行而官方 `/check_sig` 被拒。97 采用构建内置的 `QqQrRedirectCheck`，仅所需精确 HTTPS 回跳通过，非 HTTPS／错端口／不同路径／外站仍拒绝，读取会话只补同源。既有网易云、QQ 账户校验及上报 fixture 也通过；阶段 `.build/apk-znWCJI`，APK SHA-256 `737d99992174e4cf1bd5dc1e3d5e14201e1de7b60697a4a80e00531d12d20402`，原证书、权限不变。没有手机端授权成功的证明。正常提交 `a2870e7485456b4c9a56de0e2040182b7e4fa755` 推送至 `main`；根目录 96 已移除、只留 97（blob `703d679c6bc080c68accf3b3459b9e7e5f49c468`），本机旧包和旧 Git 提交保留，无 Release。

## 98：QQ 授权第二段和会话兑换

用户真机提示变成「QQ 未完成授权」，已经进入交换流程，97 把 Graph 与 QQ 音乐失败折在同一句。比对 myMusic 后，用冻结 97 的 HTTPS fixture 复现对带本次回跳的 HTTP 200 页面，以及成功签发 QQ 音乐 key、未重复提供编号的返回的两处拒绝。98 不扩域也不增权限：Graph 只接固定 HTTPS 回跳和当前 state，不转发正文中的链接；成员 ID 只取本次 QQ 已确认身份且只在 QQ 音乐确实签发有效会话时补缺，官方响应自带的账号优先，照旧走本人核验；不把 Passport 转给 QQ 音乐。两处失败可区分，不暴露码或 Cookie。两种真机分支仍未知。TDD mode=off，内联；执行正反例与既有登录回归，原签名测试包、GitHub 根目录只留 98。

98 验证：`QqAuthorizationExchangeCheck` 运行冻结 97 复现两个兼容缺口；对 98 通过合法 302/200、本次 state、拒绝错域/明文/裸码/重复不同回跳和错 state、仅成功签发 key 可补本次 QQ ID（官方资料优先、微信不借用、不发出 QQ Connect Cookie）。QQ 回跳、网易云响应、三平台账户与上报离线回归通过；阶段 `.build/apk-S11xFV`、原证书、权限不变，SHA-256 `896757e6f23bcb51c49c5a5728eaed065e767cf134ab570d4dcc608aea0176da`。GitHub `main` 提交 `c9e47b1ce15e72f4b662b715b324d9bc645912ee` 只替换 97 为 98（blob `6d703124a44c7ae89006e3749bb3126f758eddfb`），未装机或验证真实扫码成功。

## 99：QQ 互联官方页面拥有授权过程

98 真机提示「QQ 授权回调未通过」，排除后续 QQ 音乐兑换。匿名对照原 POST 与有 openapi 的 POST 都返回 Graph `/oauth2.0/show`，按正常方式 GET 跳转可读到 QQ 音乐的官方确认页面，只含基础资料，不据此推断真机 HTTP 状态。旧端在中间 Cookie 就绪后关闭原 WebView，另起只认最终回跳的原生 POST。以同一 WebView 持有同一 Graph 新会话为唯一授权路径，接受经过证实的官方确认页，移除旧 POST 与 HTML 解析器。确切 HTTPS 顶层、当前 state 和当前已确认账号三重检查后才换取 QQ 音乐会话；不增加社交权限、不传 QQ Connect Cookie、不改其它登录。TDD mode=off，内联；验证允许／拒绝页面、取消匹配、实际公开路径、原签名与 APK 权限，不在用户设备上安装或代登录。

99 验收：匿名 GET 跟到官方 Graph `show` 返回 HTTP 200 和 QQ 音乐授权页；原 POST 只返回 302 `show`。`QqAuthorizationExchangeCheck` 对 99 编译类验证官方授权页允许、必须同一次同账号回跳、已移除原生 Graph POST 和页面解析、兑换仅发到 QQ 音乐且不带 QQ Connect Cookie；登录、网易云、三平台上报回归通过。阶段 `.build/apk-zbHwGc`，APK SHA-256 `e2843dc78031795efeac9677d3d8f561fc33fe7646c515e44ee2e612181b05c2`、原证书及 APK 权限不变。GitHub `main` 提交 `282449bbdca2197a83eeae73e2d2cd456df77307` 仅用 99（blob `b12189fce41ccb49806af2e0b9134774e515fde2`）替换 98；本机旧包与历史保留，无 Release。未验证已登录手机上的成功回跳。