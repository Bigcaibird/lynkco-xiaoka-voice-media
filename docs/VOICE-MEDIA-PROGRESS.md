# 小咔语音 → 第三方媒体 App 接管 — 进度记录

> 更新：2026-12-13 · 验证环境：`Lynkco_820A_car15_arm64`（emulator-5572，唯一）
> 关联方案记忆：`xiaoka-voice-thirdparty-plan`（可行性结论与整体方案）

## 0. 目标回顾

让小咔语音对原车自带音乐所能做的**全部操作**，均支持第三方音乐 App（优先级：QQ 车机版 `com.tencent.qqmusiccar`、网易云 `com.netease.cloudmusic.iot`、汽水音乐 `com.luna.music.car` 及任意标准 MediaSession 音乐 App）。

全量语音操作清单（反编译小咔 `XKMediaLogic` / `XKSystemLogic` / `MediaCenterProcess` + `ecarx.xsf.mediacenter` `IMediaCenterInternalApiSvc` 22 项事务穷举）：
- **点播 / 搜索**：播放具体歌 / 歌手 / 专辑 / 播放音乐 / 播放我喜欢 / 播放推荐 / 搜索
- **播控**：播放 / 暂停 / 停止（退出） / 上一首 / 下一首 / 重播 / 快进 / 快退
- **模式与收藏**：切换播放模式（列表循环 0 / 单曲循环 1 / 随机播放 2）、收藏 / 取消收藏
- **状态查询**：「这首歌叫什么 / 谁唱的 / 是否正在播放 / 当前播放模式 / 是否已收藏」（`hasPlayingMedia` + `getAllPlaybackInfo`）
- **应用开关**：打开音乐 / 关闭音乐（`handleCtrlApp` cmd=0 / cmd=3）

导航侧（v3g 插件 → yh 高德）已另行完成，不在本文档范围。

## 1. 链路结构（已落地）

```
小咔语音 (MediaCenterProcess → IMediaCenterInternalApiSvc)
  └─ ecarx.xsf.mediacenter（补丁版 v1f）
       ├─ 点播/搜索/开关：txn18 handlePlayMusic / txn15 handleSearchMusic / txn21 handleCtrlApp
       │    └─ IMusicIntentObserver (哨兵 4399) → VoiceMediaBridge
       ├─ 播控/模式/重播/快进/快退/停止/查询：txn1/3/4/5/6/7/8/9/10/11/12/13
       │    └─ 直通 AIDL IMusicClient (26 事务) + IMusicPlaybackInfo (29 事务) → OfficialMediaBridge
       └─ MusicSessionTracker / MusicController / MediaActionsDispatcher
            ├─ QQ 音乐  → 会话传输 + QqBroadcast（URI 协议 & 后台定向广播）
            ├─ 网易云   → 会话传输 + NeteaseMediaActions（star_action / play_mode_action）
            └─ 汽水等   → 拉起 App + 标准 MediaSession 传输 / StandardMediaActions 兜底
```

### 1.1 语音目标选择
- 由 prefs 键 `design_music_source_v1`（`Prefs.musicSource`，默认 `generic`）决定。
- `voiceDefaultTarget()`：`MediaSources.PRIMARY_PACKAGES[id]`（`qq`/`netease`/`kugou`/`kuwo`/`soda`）；
  未安装或空 → 回退 `QqBroadcast.PACKAGE`（QQ）。

### 1.2 mediacenter 补丁（关键）
- 位置：`.work/xiaoka/mediacenter_patch/dec_base/`（apktool 解包 v154 base）。
- 核心文件：`smali/ecarx/xsf/mediacenter/r/h/c.smali`（VRControlMusicManager）。
- 补丁点 `h2/i2/j2`：只把意图派发给**声明里含哨兵 4399（0x112f）**的观察者；
  无声明观察者时回落原车 WeCarFlow，行为不回归。
- 桌面侧 `VoiceMediaBridge` 声明音源 `{-2, 6, 4399}`（哨兵用于门禁匹配）。

## 2. 已验证（AVD 5572 全量实测，均以日志 + 截图为准，FATAL=0）

### 2.1 全操作验证矩阵（小咔 `IMediaCenterInternalApiSvc` → 桌面桥 → 第三方 App）

| 语音操作 | `IMediaCenterInternalApiSvc` | QQ 音乐 (`com.tencent.qqmusiccar`) | 网易云 (`com.netease.cloudmusic.iot`) | 汽水 (`com.luna.music.car`) |
|---|---|---|---|---|
| 播放具体歌 / 歌手 | `handlePlayMusic` (txn18) | ✅ 搜歌直播（晴天 / 周杰伦） | ✅ 拉起+播（无公开搜索协议） | ✅ 拉起+播（无公开搜索协议） |
| 播放音乐（泛指令） | `handlePlayMusic(rawText="播放音乐")` | ✅ 不搜字面量，直接续播 `发如雪` | ✅ 拉起+播 | ✅ 拉起+播 (`kw=""`) |
| 播放我喜欢 / 推荐 | `handlePlayMusic(w=1/2)` | ✅ 进我喜欢/音乐馆直播 | ✅ 拉起+播 | ✅ 拉起+播 |
| 搜索 | `handleSearchMusic` (txn15) | ✅ 搜索页（不直播） | ✅ 拉起 App | ✅ 拉起 App |
| 打开 / 关闭音乐 | `handleCtrlApp(6, 0/3)` (txn21) | ✅ cmd=0 进桥；cmd=3 经 `d.Q` 暂停 | ✅ 同左 | ✅ 同左 |
| 播放 / 暂停 | `playCtrlPlay/Pause` (txn4/5) | ✅ `playing` true↔false 实测 | ✅ `playing` true↔false 实测 | ✅ 会话通道一致 |
| 停止播放 / 退出 | `playCtrlStop` (txn6 → `onExit`) | ✅ `result=1`，`playing=true→false` | ✅ `result=1`，`playing=true→false` | ✅ 会话通道一致 |
| 上一首 / 下一首 | `playCtrlPrevious/Next` (txn10/9) | ✅ `发如雪`↔`自然醒`↔`大海` 真实切歌 | ✅ `He's Mine`↔`一首想不通的古风` 真实切歌 | ✅ 会话通道一致 |
| 重播 / 再听一遍 | `playCtrlReplay` (txn12 → `onReplay`) | ✅ `result=1`（会话 `seekTo(0)` / QQ `m0=8&m1=36000`） | ✅ `result=1`（`seekTo(0)+play`） | ✅ 会话通道一致 |
| 快进 / 快退 | `playCtrlFastForward/Rewind` (txn7/8) | ✅ `result=1`（`±15s` / QQ `m0=7/8&m1=15`） | ✅ `result=1`（`±15s`） | ✅ 会话通道一致 |
| 切换播放模式 (0/1/2) | `playCtrlPlayType(mode)` (txn11 → `onLoopModeChange`) | ✅ `mode=1/2` 走 `m0=101/105`，`ok=true` | ✅ `mode=1/2/0` 走 `play_mode_action`，`ok=true` | 能力边界（汽水无对外模式通道） |
| 收藏 / 取消收藏 | `playCtrlCollect(0, z)` (txn13 → `onCollect`) | ✅ 目标态防 toggle 误取消，红心点亮 | ✅ `z=true` (`collected=0→1`) 与 **`z=false` 真取消 (`collected=1→0`)** 均已实测 | 标准 `setRating` 兜底 |
| 查询当前播放信息 | `hasPlayingMedia` (txn1) + `getAllPlaybackInfo` (txn3) | ✅ `title=发如雪 artist=周杰伦 status=1 supCollect=1 collected=1 supLoop=1` | ✅ `title=一首想不通的古风 status=1 supCollect=1 collected=0↔1 supLoop=1` | ✅ 按当前会话实时回报 |

> 截图证据：`.work/xiaoka/mediacenter_patch/shots/full_verify/Screenshot_1797103198.png`（QQ 音乐播放「发如雪 / 周杰伦」，桌面卡片与悬浮歌词正常）。
> 网易云/汽水无对外搜索/点播 AIDL，下载/音质控制第三方车机 App 无公开协议（`isSupportDownload` 如实回报 `false`），属于三方 App 能力边界。

## 3. 代码改动（含 2026-12-13 全量补齐）

### 3.1 `OfficialMediaBridge` 升级为直通 AIDL Binder（关键突破）
- **根因**：旧版通过 `MusicClientWrapper(IMusicClient)` / `PlaybackInfoWrapper(IMusicPlaybackInfo)` 包装 legacy 接口，包装类把 `onReplay` / `onExit`（`playCtrlStop`） / `onCollect` / `onMediaCenterFocusChanged` / `isSupportCollect` / `isCollected` 全部拦成 `"old interface not support"` 返回 `false`。
- **修复**：改为直接以 `Binder` 实现完整 `ecarx.xsf.mediacenter.IMusicClient`（26 项事务）与 `ecarx.xsf.mediacenter.IMusicPlaybackInfo`（29 项事务），通过 `Stub.asInterface(binder)` 注册到 `mediacenter`（旧包装类保留作降级兜底）。
- 完整响应：`onPlay` / `onPause` / `onNext` / `onPrevious` / `onForward` / `onRewind` / `onLoopModeChange` / `onReplay` / `onExit` / `onCollect` / `onSourceSelected` / `onMediaCenterFocusChanged`。
- 完整回报：`getTitle` / `getArtist` / `getAlbum` / `getPlaybackStatus` / `getLoopMode` / `isSupportCollect` / `isCollected` / `isSupportLoopModeSwitch` / `isSupportVrCtrlPlayStatus`。

### 3.2 `QqBroadcast` / `MusicController` / `MusicSessionTracker` / `VoiceMediaBridge`
- `QqBroadcast`：补齐 `ACTION_FORWARD`（`m0=7&m1=15`）、`ACTION_REWIND`（`m0=8&m1=15`）、`ACTION_REPLAY`（`m0=8&m1=36000` 归零重播）、`stop` 映射 `m0=1`，并新增后台定向广播 `sendControlBroadcast`（不弹起 QQ 前台）。
- `MusicController`：新增 `setPlayModeFromVoice(oemLoopMode, fallbackPkg)` + `syncBridgeActionState()`，把真实收藏态 / 播放模式 / 能力表同步到 `OfficialMediaBridge`。
- `MusicSessionTracker`：`mediaBridgeCommands` 与 `voiceTransport` 完整支持 `stop` / `replay` / `forward` / `rewind` / `setLoopMode` / `setFavorite`（会话通道 + QQ 后台广播通道双通）。
- `VoiceMediaBridge`：过滤小咔泛指令 `rawText`（「播放音乐 / 放首歌 / 听歌 / 打开音乐」等），避免 QQ 把「播放音乐」当歌名搜索。
- 语音收藏保持「目标态」下发（`MusicController.setFavoriteFromVoice` + `VOICE_FAV_SNAPSHOT_WAIT_MS = 700L`）。

### 3.3 mediacenter 补丁 v1f（保留）
- 产物：`.work/xiaoka/mediacenter_patch/out/mediacenter_v1f.apk`（平台签名，versionCode 155）。
- 无需修改 `manager/d.smali` 的 `handleCtrlApp` 路由：小咔的切歌实际走 `playCtrlNext/Previous`（txn9/10），关闭音乐走 `handleCtrlApp(6,3)` → `d.Q(false)` → 我们的 `OfficialMediaBridge.onPause()`，全部直通且零投屏回归风险。

### 3.4 probe 工具全量扩展
- `.work/xiaoka/mediacenter_patch/probe/`：支持全量 `op`：`play|pause|stop|forward|rewind|next|prev|mode|replay|collect|info|playmusic|ctrl|song|artist|fav|rec|search` 及 `--ei cmd N` / `--ei mode 0|1|2` / `--ez z bool`。

## 4. 已知限制 / 边界

1. 桌面媒体卡片红心显示错误（用户确认是桌面 UI 既有问题，以 QQ/网易云自身界面及 `getAllPlaybackInfo.isCollected` 为准，未修）。
2. 网易云/汽水无对外搜索 AIDL，语音点播特定歌曲只能拉起 App；汽水无对外播放模式接口；三方 App 均无公开下载/音质控制接口（`isSupportDownload=false`）。
3. **小咔本体不可在 AVD 验证**（AIXiaokaGUI 仅 armeabi-v7a），端到端需实车；AVD 已完成 `IMediaCenterInternalApiSvc` 全 22 项音乐相关事务 → 桥 → 三方 App 闭环验证。

## 5. 说明：关于 `handleCtrlApp` 与 `playCtrlNext/Previous`

反编译小咔 `XKMediaLogic.java` 已证实：
- 小咔「上一首 / 下一首」实际调用 `playCtrlPrevious()` (txn10) / `playCtrlNext()` (txn9)（**不走** `handleCtrlApp`），升级 `OfficialMediaBridge` 为直通 AIDL Binder 后已 100% 生效（QQ 与网易云均已实测真实切歌）。
- 小咔「关闭音乐」调用 `handleCtrlApp(6, 3)`，`manager/d.v` 内部会调 `Q(false)` → `OfficialMediaBridge.onPause()`，同样已直接生效，无需改 `manager/d.smali`，避免影响 WeCarFlow 投屏行为。

## 6. 构建 / 安装 / 回滚

### 构建桌面 APK
```bash
cd <lynkco-oem-enhancer>
bash tools/build-oem-enhanced-launcher.sh --target 820a --channel preview \
  --out dist/ecarx.launcher3-oem-enhanced.apk
# versionCode 4399 / 2.0.13-preview；项目无 gradlew，只能用此脚本
```

### 安装
```bash
adb -s emulator-5572 install -r -d dist/ecarx.launcher3-oem-enhanced.apk
adb -s emulator-5572 install -r -d .work/xiaoka/mediacenter_patch/out/mediacenter_v1f.apk
```

### 切换语音目标（prefs）
```bash
# force-stop 桌面 → su 0 写 /data/data/ecarx.launcher3/shared_prefs/cardesk.xml
#   <string name="design_music_source_v1">qq|netease|soda</string>
# → am start HOME（冷启动/重装后必须 force-stop + 起 HOME 才起桥）
```

### 回滚 mediacenter 补丁
```bash
adb -s emulator-5572 shell pm uninstall -k --user 0 ecarx.xsf.mediacenter   # 回退 v154 原厂
```

### probe 用法
```bash
adb -s emulator-5572 shell am force-stop com.cardesk.mediaprobe
adb -s emulator-5572 shell am start -n com.cardesk.mediaprobe/.MainActivity \
  --es op {play|pause|stop|forward|rewind|next|prev|mode|replay|collect|info|playmusic|ctrl|song|artist|fav|rec|search} \
  [--ei cmd N] [--ei mode 0|1|2] [--ez z bool] --ez noDeclare true
```

## 7. 取证要点
- 截图：`adb -s emulator-5572 emu screenrecord screenshot <目录>/`（**目录带结尾斜杠**；本镜像 screencap/uiautomator 不可用）。
- 收藏态以 QQ/网易云**自身界面**及 `op=info` 回报的 `collected` 为准；桌面卡片红心不可信。
- 点桌面媒体卡片**专辑封面**可打开播放页且不切歌（点标题区会顺带切歌）。
- logcat 先 `-c` 再操作；车辆日志会刷掉桥日志。
