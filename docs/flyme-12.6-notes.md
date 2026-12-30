# Flyme 12.6.0.0A 逆向与验证笔记

> 测试设备：MEIZU 20，Flyme 12.6.0.0A，Android 16（API 36）。以下类名/方法名来自对系统 APK 的反编译，仅代表该版本。

## 1. 原生游戏弹幕链路

- 入口类：`com.flyme.systemuitools.gameassiant.gamemode.NotificationsSetting`（设置页只提供三选一，没有可添加应用的列表 UI）。
- 通知监听：`com.flyme.systemuitools.SystemUIToolsNotificationListenerService#onNotificationPosted` 将通知分发给已注册观察者；`MzGameModeController` 的内部类 `d` 实现 `p094o0.d`。
- `MzGameModeController.d#b(StatusBarNotification)` 在游戏场景下调用：
  - `CommonUtils#a(Context, StatusBarNotification)` 做应用白名单、标题/正文和黑名单检查；
  - 通过后回调 `GMService` → `r#Y(StatusBarNotification)` → `GMPanelBarrageLayout#i(StatusBarNotification)` 入队。
- 应用白名单位于 `A0.b`：

```java
// A0.b 构造器
this.f550b.add("com.tencent.mm");
this.f550b.add("com.tencent.mobileqq");
this.f550b.add("com.tencent.tim");
this.f550b.add("com.android.server.telecom");

public boolean b(String str) {
    return this.f550b.contains(str);
}
```

  `CommonUtils#a` 调用 `A0.b.a(context).b(pkg)`，因此 Hook `A0.b#b(String)` 即可让任意包名通过白名单。
- 渲染：`GameNotificationView#setupView(StatusBarNotification)` 对微信/QQ/TIM/钉钉等使用内置图标，其他包名自动调用 `PackageManager#getApplicationIcon(pkg)`；标题和正文从 `EXTRA_TITLE`、`EXTRA_TEXT` 读取，标题/正文任一为空时显示空白并结束。弹幕为原生白字描边、右侧进入向左漂移，约两秒池 + 动画结束后回收。
- 轨道池只有两个 `GameNotificationView`，超过两条会排队，等视图动画结束依次播放。

## 2. Hook 点选择

- `A0.b#a(Context)`：在每次判定前调用，用于捕获目标进程的 `Context`，供读取配置与写日志使用。
- `A0.b#b(String)`：核心白名单放行点。只对配置界面勾选的非原生应用返回 `true`；原生包名不干预。
- `GMPanelBarrageLayout#i(StatusBarNotification)`：入队入口，用于自定义应用的过滤与诊断。
- `GameNotificationView#setupView(StatusBarNotification)`：只读观察，用于确认标题/正文是否为空，不改变渲染。

## 3. 企业微信通知行为（实测）

企业微信单条消息会连续发布两次通知（同一 key，例如 `0|com.tencent.wework|-1762872998|null|10273`）：

1. 第一次：`flags=SHOW_LIGHTS|ONGOING_EVENT|AUTO_CANCEL`（`0x13`）——占位通知；
2. 约 3~5ms 后：`flags=SHOW_LIGHTS|AUTO_CANCEL`（`0x11`）——最终通知。

若模块只放行白名单，两次都会进入原生弹幕队列，表现为两条相同弹幕。因此 v2 的处理是：**企业微信带 `FLAG_ONGOING_EVENT` 的通知直接跳过**，只放行最终通知；其他额外放行的应用保留 300ms 的“标题+正文相同”兜底去重，并统一跳过 `FLAG_GROUP_SUMMARY`。

另外，短时间内连续发多条企业微信消息时，企业微信可能只发布首尾两轮系统通知（Android 事件日志 `notification_enqueue` 可验证）。这是应用自身的通知合并行为，模块无法展示从未发布到系统的中间消息。

## 4. 诊断事件

| 事件 | 位置 | 含义 |
| --- | --- | --- |
| `HOOK installed ...` | 进程注入 | 各 Hook 安装成功 |
| `HOOK ... failed: ...` | 进程注入 | Hook 失败（通常为 Flyme 更新后类/方法变化） |
| `FILTER allow pkg=...` | `A0.b#b` | 模块额外放行该应用 |
| `BARRAGE native_pass ...` | 弹幕入队入口 | Flyme 原生白名单应用（微信/QQ 等） |
| `BARRAGE skip ongoing_placeholder` | 弹幕入队入口 | 跳过企业微信占位通知 |
| `BARRAGE skip group_summary` | 弹幕入队入口 | 跳过汇总通知 |
| `BARRAGE skip duplicate` | 弹幕入队入口 | 300ms 内同内容兜底去重 |
| `BARRAGE queue` | 弹幕入队入口 | 进入原生弹幕队列 |
| `RENDER setup` | 原生渲染器 | 原生渲染器拿到的标题/正文长度与哈希；`-1` 表示缺失 |

日志不记录明文标题/正文，只记录包名、通知 key、flags、标题/正文长度与内容哈希，保存在模块私有目录，用户可在界面查看并导出。

## 5. 配置与日志跨进程

- 模块 APK 内含一个导出的 `ConfigProvider`（authority：`com.gzsl.flymewework.config`），只允许模块自身、`com.flyme.systemuitools`、shell、android 调用。
- 方法：`get_config` / `save_config`（白名单列表）、`append_log_batch` / `get_logs` / `clear_logs`（诊断日志）。
- 目标进程每 1.5 秒最多读取一次白名单；日志通过后台线程每 400ms 批量写入，避免阻塞通知回调与界面线程。
- 日志文件超过约 200KB 时自动裁剪到最近约 100KB。
