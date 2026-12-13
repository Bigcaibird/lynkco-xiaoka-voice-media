# Lynk & Co 820A — 小咔语音接管第三方音乐 App

让领克 820A（AAOS API 28）原车小咔语音对自带音乐（爱趣听 / WeCarFlow）所能执行的**全量操作**，均可无缝作用于第三方音乐 App（**QQ 音乐车机版**、**网易云音乐车机版**、**汽水音乐车机版**及任意标准 `MediaSession` 音乐 App）。

![AVD 5572 验证截图](docs/images/avd-5572-qq-verify.png)

## 架构链路

```text
小咔语音 (MediaCenterProcess → IMediaCenterInternalApiSvc)
  └─ ecarx.xsf.mediacenter（补丁版 v1f，哨兵 4399 门禁，未命中回落原车）
       ├─ 点播 / 搜索 / 打开音乐（txn18 / txn15 / txn21）
       │    └─ IMusicIntentObserver → VoiceMediaBridge
       ├─ 播控 / 模式 / 重播 / 快进 / 快退 / 停止 / 状态查询（txn1/3/4~13）
       │    └─ 直通 AIDL IMusicClient (26 事务) + IMusicPlaybackInfo (29 事务) → OfficialMediaBridge
       └─ MusicSessionTracker / MusicController / MediaActionsDispatcher
            ├─ QQ 音乐 (`com.tencent.qqmusiccar`)     → 会话传输 + QqBroadcast（URI / 后台定向广播）
            ├─ 网易云 (`com.netease.cloudmusic.iot`)  → 会话传输 + NeteaseMediaActions (`star_action` / `play_mode_action`)
            └─ 汽水等 (`com.luna.music.car` / 其它)    → 拉起 App + 标准 MediaSession / StandardMediaActions 兜底
```

### 为什么需要两处配合？
1. **`mediacenter` 补丁 (`v1f`)**：原厂 `VRControlMusicManager` 把 `sourceType ∈ {-2, 6}` 的语音点播/搜索/打开硬编码转发给爱趣听（WeCarFlow），不查第三方声明表。`v1f` 补丁优先派发给携带哨兵 `4399`（`0x112f`）的观察者，无观察者时原样回落爱趣听，零回归。
2. **桌面桥直通 AIDL Binder**：原厂 SDK 的 legacy `MusicClientWrapper(IMusicClient)` 与 `PlaybackInfoWrapper(IMusicPlaybackInfo)` 会把 `onReplay` / `onExit`（停止） / `onCollect` / `onMediaCenterFocusChanged` / `isSupportCollect` / `isCollected` 全部拦成 `"old interface not support"` 返回 `false`。本项目改用纯 `Binder` 直通实现完整 26 项 `IMusicClient` + 29 项 `IMusicPlaybackInfo` 事务，使小咔所有播控与状态查询全部直达第三方播放器。

## 全量语音操作支持矩阵（AVD 5572 实测，`FATAL=0`）

| 语音指令 | `IMediaCenterInternalApiSvc` | QQ 音乐 | 网易云音乐 | 汽水 / 其它三方 |
|---|---|---|---|---|
| 播放具体歌 / 歌手 | `handlePlayMusic` (txn18) | ✅ 搜歌直播 | ✅ 拉起+播（无公开搜索协议） | ✅ 拉起+播（无公开搜索协议） |
| 播放音乐（泛指令） | `handlePlayMusic(rawText="播放音乐")` | ✅ 不搜字面量，直接续播 | ✅ 拉起+播 | ✅ 拉起+播 |
| 播放我喜欢 / 推荐 | `handlePlayMusic(w=1/2)` | ✅ 进我喜欢 / 音乐馆直播 | ✅ 拉起+播 | ✅ 拉起+播 |
| 搜索 | `handleSearchMusic` (txn15) | ✅ 搜索页（不直播） | ✅ 拉起 App | ✅ 拉起 App |
| 打开 / 关闭音乐 | `handleCtrlApp(6, 0/3)` (txn21) | ✅ 进桥 / 经 `d.Q` 暂停 | ✅ 同左 | ✅ 同左 |
| 播放 / 暂停 | `playCtrlPlay/Pause` (txn4/5) | ✅ 实测生效 | ✅ 实测生效 | ✅ 标准会话 |
| 停止播放 / 退出 | `playCtrlStop` (txn6 → `onExit`) | ✅ 实测生效 | ✅ 实测生效 | ✅ 标准会话 |
| 上一首 / 下一首 | `playCtrlPrevious/Next` (txn10/9) | ✅ 真实切歌 | ✅ 真实切歌 | ✅ 标准会话 |
| 重播 / 再听一遍 | `playCtrlReplay` (txn12 → `onReplay`) | ✅ 归零重播 | ✅ `seekTo(0)+play` | ✅ 标准会话 |
| 快进 / 快退 | `playCtrlFastForward/Rewind` (txn7/8) | ✅ `±15s` | ✅ `±15s` | ✅ 标准会话 |
| 切换播放模式 (0/1/2) | `playCtrlPlayType` (txn11 → `onLoopModeChange`) | ✅ 列表/单曲/随机 | ✅ 列表/单曲/随机 | 能力边界（汽水无模式接口） |
| 收藏 / 取消收藏 | `playCtrlCollect` (txn13 → `onCollect`) | ✅ 目标态防 toggle 误取消 | ✅ 真收藏 & 真取消实测 | ✅ 标准 `setRating` 兜底 |
| 查询播放状态/歌名/模式/收藏 | `hasPlayingMedia` + `getAllPlaybackInfo` | ✅ 完整实时回报 | ✅ 完整实时回报 | ✅ 实时回报 |

## 仓库目录结构

```text
.
├── bridge/                                   # 桌面侧语音媒体桥核心 Kotlin 源码
│   ├── src/com/cardesk/launcher/core/media/
│   │   ├── VoiceMediaBridge.kt               # IMusicIntentObserver (哨兵 4399) + 收藏中继
│   │   ├── OfficialMediaBridge.kt            # 直通 AIDL IMusicClient (26) + IMusicPlaybackInfo (29)
│   │   ├── QqBroadcast.kt                    # QQ 车机版 URI / 后台定向广播协议（播控/搜索/收藏/模式/快进快退/重播）
│   │   ├── NeteaseMediaActions.kt            # 网易云车机版 MediaSession 自定义动作（收藏/模式）
│   │   ├── MediaActionsDispatcher.kt         # 统一分发层（QQ / 网易云 / 标准兜底）
│   │   └── StandardMediaActions.kt           # 标准 MediaSession 兜底通道
│   └── launcher-integration.patch            # 对 lynkco-oem-enhancer MusicController / MusicSessionTracker 的接入 diff
├── mediacenter-patch/                        # 原车 ecarx.xsf.mediacenter 补丁 (v1f)
│   ├── patches/VRControlMusicManager-v1f.patch
│   └── build-patch.sh                        # 从原厂 base APK 重建并签名补丁 APK
├── probe/                                    # AVD / 实车测试探针 (com.cardesk.mediaprobe)
│   ├── AndroidManifest.xml
│   ├── src/com/cardesk/mediaprobe/MainActivity.java
│   └── build-probe.sh
└── docs/
    ├── VOICE-MEDIA-PROGRESS.md               # 详细研发与验证记录
    └── images/avd-5572-qq-verify.png         # AVD 5572 实测截图
```

## 快速安装（Releases 预编译包）

从本仓库 **Releases** 下载已签名的两个 APK（均使用 AOSP 平台签名）：

```bash
# 1. 安装增强桌面（含语音媒体桥）
adb install -r -d ecarx.launcher3-oem-enhanced.apk

# 2. 安装 mediacenter 补丁 v1f
adb install -r -d mediacenter_v1f.apk

# 3. 重启桌面使桥生效
adb shell "am force-stop ecarx.launcher3 && am start -a android.intent.action.MAIN -c android.intent.category.HOME"
```

### 回滚 mediacenter 补丁
```bash
adb shell pm uninstall -k --user 0 ecarx.xsf.mediacenter
```

## 从源码自行构建补丁与探针

> 本仓库不包含原厂 APK 与签名私钥，请自行准备原厂 `ecarx.xsf.mediacenter` APK 与平台签名密钥（`platform.pk8` + `platform.x509.pem`）。

```bash
# 重建 mediacenter v1f 补丁 APK
bash mediacenter-patch/build-patch.sh /path/to/base_mediacenter.apk platform.pk8 platform.x509.pem mediacenter_v1f.apk

# 构建测试探针 APK
ANDROID_SDK_ROOT=/path/to/android-sdk bash probe/build-probe.sh platform.pk8 platform.x509.pem mediaprobe.apk
```

### 使用探针验证全部小咔事务
```bash
adb shell am force-stop com.cardesk.mediaprobe
adb shell am start -n com.cardesk.mediaprobe/.MainActivity \
  --es op {play|pause|stop|forward|rewind|next|prev|mode|replay|collect|info|playmusic|ctrl|song|artist|fav|rec|search} \
  [--ei cmd N] [--ei mode 0|1|2] [--ez z bool] --ez noDeclare true
```

## 关联项目
- 增强桌面主工程：[Bigcaibird/lynkco-oem-enhancer](https://github.com/Bigcaibird/lynkco-oem-enhancer)
- 详细验证记录：[docs/VOICE-MEDIA-PROGRESS.md](docs/VOICE-MEDIA-PROGRESS.md)
