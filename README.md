# Flyme 弹幕扩展（FlymeDanmaku）

一个面向魅族 Flyme 的 LSPosed 模块：把 **游戏模式的原生弹幕通知** 开放给任意应用（默认支持企业微信），并提供应用白名单界面和可导出的诊断日志。

> 不是独立悬浮窗、不是读屏、不修改系统 APK。弹幕的样式、动画、轨道与点击行为全部由 Flyme 原生游戏助手绘制。

## 功能

- **自定义应用白名单**：在模块自带的“Flyme 弹幕扩展”界面搜索并勾选应用，保存后其通知进入 Flyme 原生弹幕通道。默认勾选企业微信；微信、QQ、TIM、来电由 Flyme 原生支持，始终可用。
- **原生渲染**：不重复造弹幕轮子，直接复用 Flyme 的 `GMPanelBarrageLayout` / `GameNotificationView`。
- **重复通知处理**：跳过企业微信的 `ONGOING_EVENT` 占位通知；对额外放行的应用跳过 `FLAG_GROUP_SUMMARY` 汇总通知，并保留 300ms 的同内容兜底去重。
- **诊断日志**：记录 `FILTER`（白名单判定）、`BARRAGE`（入队/跳过原因）、`RENDER`（标题/正文长度与哈希）；不记录明文消息内容。支持在界面中查看、导出到 `Download/FlymeDanmaku/`、清空。
- **无网络权限**：模块不联网、不上传任何数据，日志只保存在本机应用私有目录，由用户手动导出。

## 测试环境

- 设备：MEIZU 20
- 系统：Flyme 12.6.0.0A（Android 16 / API 36）
- 框架：LSPosed（需要已 root 的设备；本模块不提供 root）
- 作用域：`com.flyme.systemuitools`（系统界面工具）

## 安装

1. 从本仓库的 **Releases** 下载最新 APK（或自行构建）。
2. `adb install -r FlymeDanmaku-v2.0.apk`，或在手机上直接安装。
3. 打开 LSPosed 管理器 → 模块 → **Flyme 弹幕扩展** → 启用模块。
4. 作用域勾选 **系统界面工具（com.flyme.systemuitools）**。
5. 重启手机，或让该进程重新启动；之后启动游戏即可。

安装后桌面会出现“Flyme 弹幕扩展”图标，可从中配置白名单和日志。

## 使用

1. 打开“Flyme 弹幕扩展”，在搜索框按应用名或包名查找应用。
2. 勾选需要弹幕的应用（默认已勾选企业微信），点击 **保存并应用**。配置约 1.5 秒内生效，新通知按新配置处理。
3. 进入游戏；支持的应用发来新通知时，会以 Flyme 原生样式在游戏画面上方飘过。
4. 若某应用不弹幕，点击 **查看日志**，看它停在 `FILTER`、`BARRAGE` 还是 `RENDER` 阶段；`导出日志` 会保存到手机 `Download/FlymeDanmaku/`。

> 首次使用某个应用的通知弹幕前，先在设置页把它加入白名单并保存；部分应用会把消息合并成汇总通知，模块会跳过汇总通知，只展示实际消息通知。

## 快速排查

| 现象 | 日志线索 | 说明 |
| --- | --- | --- |
| 完全不弹幕 | 没有 `FILTER allow pkg=...` | 应用未加入白名单、配置未保存，或未在游戏场景中 |
| 已放行但没有弹幕 | 无 `RENDER setup`；`titleLen/textLen=-1` | 通知没有标题或正文，Flyme 原生渲染器无法显示 |
| 被跳过 | `BARRAGE skip ongoing_placeholder` | 企业微信的占位通知，属预期行为 |
| 被跳过 | `BARRAGE skip group_summary` | 汇总/折叠通知，属预期行为 |
| 被跳过 | `BARRAGE skip duplicate` | 300ms 内标题+正文相同的兜底去重 |
| 连发多条只显示首尾 | 系统通知本身只发布了两轮 | 企业微信会把短时间内的多条消息合并成少量通知，详见下文 |

### 为什么企业微信连发消息只看到首尾？

企业微信对每条消息会先发一条带 `ONGOING_EVENT` 的占位通知，几毫秒后再更新为最终通知；如果短时间连续发多条消息，它还可能只发布首尾两轮系统通知。模块只能处理实际发布到 Android 的通知，未发布的中间消息无法凭空展示。若希望每条都显示，请让消息之间间隔约 2~3 秒，给企业微信重新发布通知的时间。若要覆盖被合并掉的中间消息，需要进一步 Hook 企业微信自身的消息处理，属于更重的侵入式改动，不在本模块范围内。

## 工作原理

1. Flyme 的原生弹幕白名单位于 `com.flyme.systemuitools` 的 `A0.b#b(String)`，硬编码了微信、QQ、TIM、来电。模块 Hook 该方法：属于 Flyme 原生支持的包名保持原逻辑；配置界面勾选的包名返回 `true`。
2. 原生渲染器 `GameNotificationView#setupView` 对未知包名会自动通过 `PackageManager` 读取应用图标，并通用读取 `EXTRA_TITLE` / `EXTRA_TEXT`，因此其他应用无需改动即可复用原生弹幕。
3. 自定义应用会额外经过 `GMPanelBarrageLayout#i(StatusBarNotification)` 入口过滤：汇总通知跳过；企业微信的 `ONGOING_EVENT` 占位通知跳过；300ms 内相同标题+正文重复通知跳过。
4. 白名单通过模块内的 `ConfigProvider` 从设置界面共享给目标进程，目标进程缓存约 1.5 秒。
5. 诊断日志由目标进程异步批量写入 `ConfigProvider`，保存在模块私有目录，界面支持查看、导出、清空。

更多关于 Flyme 12.6.0.0A 的逆向定位记录见 [docs/flyme-12.6-notes.md](docs/flyme-12.6-notes.md)。

## 构建

构建不依赖 Android Studio 或 Gradle，只需命令行工具链：

- JDK 17
- Android SDK：Platform 36（`platforms/android-36/android.jar`）与 Build-Tools 36.0.0
- Python 3（用于把 `classes.dex` 写入 APK）

```powershell
$env:JAVA_HOME = 'C:\path\to\jdk-17'
$env:ANDROID_HOME = 'C:\path\to\android-sdk'
powershell -ExecutionPolicy Bypass -File .\build.ps1
```

输出：`dist/FlymeDanmaku-v2.0.apk`。未提供 keystore 时脚本会生成 `debug.keystore` 并用调试签名签名（不会提交到仓库）。正式分发请使用你自己的 release keystore，并保持签名一致以便覆盖升级。

> 注：`stubs/` 仅用于编译期提供 Xposed API 签名，不会进入 APK 的 dex；LSPosed 在运行期提供真正的 API 实现。

## 项目结构

```
AndroidManifest.xml
assets/                  xposed_init、xposed_scope
res/values/             字符串与作用域资源
src/com/gzsl/flymewework/
  HookEntry.java         白名单、去重与诊断 Hook
  AppConfig.java         目标进程白名单缓存
  LogSink.java           异步日志队列
  ConfigProvider.java    跨进程配置与日志存储
  MainActivity.java      白名单与日志界面
scripts/add_dex.py       APK 打包辅助脚本
stubs/                   编译期 Xposed API 桩
build.ps1                命令行构建脚本
docs/                    逆向与验证笔记
```

## 兼容性与风险

- 仅针对 **Flyme 12.6.0.0A（MEIZU 20）** 验证。Flyme 更新可能改变类名、方法名或通知逻辑；此时日志里会出现 `HOOK ... failed`，模块会安全失效，不影响系统运行，但需要按新版本重新定位 Hook 点。
- 需要 LSPosed（及相应的 root 方案）。解锁 Bootloader / root 有清数据、保修和部分应用检测风险，请自行评估并备份。
- 仅用于个人设备上的通知增强；请遵守所在地法律法规及应用条款。模块不读取聊天数据库，只处理 Android 系统通知。
- 首次启用或更新模块后若未生效，请重启设备，或按 LSPosed 提示重启作用域应用。

## 许可证

[MIT](LICENSE)
