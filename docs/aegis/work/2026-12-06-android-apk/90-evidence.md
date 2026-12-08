# 验收证据

- 最终 APK：`dist/Tingyu-0.1.0.apk`，SHA-256 `e5f2960634ddcc07c992a53343a31d5e0260c7a5bc31415310691a3e5f574d0b`。已有工具链编译与 DEX 转换成功，APK v3 签名及 zipalign 通过。`aapt2 dump badging` 确认 `app.tingyu.music`、版本 `0.1.0`、最低 API 28、目标 API 35、启动 Activity `app.tingyu.music.MainActivity`。
- 包内容：15 项 assets 与暂存内容逐字节一致、路径为正斜杠、三段 PCM WAV 保持不压缩以支持 Android 文件描述符；包含 DEX、清单、资源表与图标。此前 Windows AAPT2 用 `-A` 写出反斜杠的产物未交付；现在由 `jar` 加入原始 assets，构建最后才发布验过的文件。
- `scripts/verify.cjs` 已通过：排序、搜索、去重、删除范围、歌单往返、HTTPS 验证、歌词时间轴和三段非静音音频的结构检查。
- 390×844 浏览器以模拟原生桥回归：顶栏搜索、筛选全选、取消搜索保留勾选、喜欢与新建歌单、取消移除/隐藏/恢复、播放暂停调用、备份导出；另核对九个路由无横向溢出。首页与原设计的该尺寸像素比对差异 2.6%。浏览器测试不证明 Android 系统服务实际输出声音。
- 尚未真机装包、播放或验证通知栏；只做本地构建，没有安装依赖或更改服务器。网易云/汽水的授权与实时同步、LX/MusicFree 脚本执行未接入。
