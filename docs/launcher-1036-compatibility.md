# Home 1036 适配与验收

[适配前的 1029 → 1036 差异分析](launcher-1036-delta.md) 在代码改动之前提交（`5e57d2e2`）。
下列结果来自 2026-12-15 的主机离线回归与 `pandora`（Xiaomi 17 Pro）真机升级验收；
完整证据目录位于 `.artifacts/research/launcher-1036/`。

## 解析契约修复

1. **标签配置与六项「桌面外观」门控（`launcher_label_profile.cpp`、`launcher_appearance_patterns.inc`）**：
   - `1036` 延续 `1029` 的 `GridController` `Rx<GridConfig>` 偏移 `0x2f`，但 Dart AOT 停止将 `GridController.currentConfig` 内联进 `GridController.titleLines`（`inline_lines=false`）。移除 `ResolveLauncherLabels` 将 `0x2b`/`0x2f` 绑定到 `inline_lines` 的冗余假设，与 `ResolveLabelState` 一致地独立校验两处已审计偏移。
   - `1036` 的 `ShortcutIconWidget._buildTextWidget` 移除了 `DragOverlayMarker.isFromHotseat`（`-0xc`），随后展开 `GridController.titleHeight`（`+0xc`），使总长仍为 `0x790` B，但 `ShortcutIconWidget.getTextColor` 调用点从 `+0xf4` 前移至 `+0xe8`。将原 `+0xf4` 硬编码改为在 `[p.builder + 0x80, line_call)` 内查找匹配 `kTitleColor` 的唯一直接 `BL` 调用（0 个或多于 1 个均 fail-closed）。
   - 修复 `launcher_appearance_patterns.inc` 中 13 处 Dart 对象池 `ADD+LDR` 对仅掩码高页 `ADD`、漏掩码低 12 位 `LDR` 偏移（`0xffffffffu → 0xffc003ffu`）的问题；`kFolderThemeChoice` 与 `kTitleColor` 间的回退颜色槽精确词比对保持不变。
   - 21 份 Phone 样本（`7722`–`1036`）全部通过标签解析与拒绝测试；仅 `1029` 与 `1036` 精确命中全部 6 个外观门控（`1036`：`titleGate=0x16ff788`、`adaptiveGate=0xebe7b8`、`bigGate=0x17169ac`、`folderGate=0x17293d4`、`appShadow=0x16ff22c`、`folderShadow=0x172961c`，均与 `debug.elf` 符号一致），19 个旧版样本全部保持 `0` 零误报。
2. **Dock 玻璃外层闭包（`dock_glass_patterns.inc`、`scripts/tests/dock-glass/fixtures.json`）**：
   - 因 `GridController.hotSeatsHeight` 缩短至 `0x20` B 后被内联进 Hotseat 外层闭包（`0x139a70c+0x2d4`），纳入 `1036` 样本并由 `generate_patterns.py` 重新生成合约表，仅新增 1 组 `kDockOuter3` 变体（+53 行）；其余 50 余项 Dock/最近任务角色全部复用既有合约。
   - 19 份 Dock 样本全部通过独立符号对照（`verify_fixture_oracle.py`），`1036` 另通过 129 项结构/变异拒绝、`test_modes.py`、`test_refresh.py` 与几何测试。
3. **Monet RawImage 图像恢复（`monet_image_recovery_resolver.cpp`、`monet_image_recovery_patterns.h`）**：
   - `UninstallAppHelper._buildShortCutDoBoomAnim` 的 `0x100` B `GuardedClone` 窗口内存在两条指向同一 32 B 异步返回桩的外部 `b` 分支（`+0x34` 与 `+0x54`）。在 `tail_digest` 校验通过后，对所有指向**同一已认证 `tail` 目标**的外部 `b` 指令统一掩码相对位移，同时在 `test_resolver.cpp` 中增加“仅移动单条尾跳转（拆分目标）必须 fail-closed 拒绝”的负向断言。
   - `1029` 与 `1036` 合并为同一 `kGuardedClone` 形态（总计仍为 29 个形态，零膨胀），`monet-selection/run_matrix.py` 全部四项（`gate` / `tint` / `image` / `selection`，含两份合约表字节级重生成校验）均通过。

## 主机与链接态 ARM64 回归矩阵

基线提交 `21df048b` + `c13329c7`，以 Release 未剥离库 `libkeihome_hyos_lsp.so` 为链接态桥接被测体，11/11 组离线回归全部通过：

- `monet-matrix-1036`：`gate`（40 项）、`tint`（26 项拒绝 + 69 项 ARM64 桥接）、`image`（54 项 ARM64 恢复 + 拆分尾跳转拒绝 + Release 编译链接）、`selection`（完整符号与字节重生成）全部通过。
- `labels-all-21`：21 份样本（含 `1036`）解析、6 项外观门控符号对照与链接态 ARM64 桥接通过。
- `dock-profile-all-19`、`dock-modes-refresh-1036`、`dock-geom`：19 份样本符号对照与 `1036` 桥接/模式/刷新测试通过。
- `highlight-1036`（含 `1x1` 小文件夹材质）、`material-1036`（含搜索胶囊 `admitted=0x2`）、`dim-1036`、`perf-profiles-all`（`carousel_idle`、`maml_icon_update`、`transition_blur` 覆盖 `7722`/`0343`/`1029`/`1036`/`pad-5490`）、`recents-wallpaper-bg-1036`（`recents_white_backing` + `wallpaper_reconnect` 变异 + `bg_thread_priority`）、`maml-zip-all`（`maml-zip-release` SAN + `maml-zip-share`）全部通过。
- JVM 单测：`LauncherVersionLabelTest`（新增 `Home 1036`）与 `LauncherBuildVersionsTest` 通过。

## `pandora` 真机验收

- **设备与基线**：Xiaomi 17 Pro（`5eea1f50`，`OS4.0.10.0.XBLCNXM`，Android 17 / API 37）。
- **构建与签名包核验**：正式签名 Release APK `1.23.0+gc13329c.b1412`（`versionCode=123001412`，55,700,924 B，SHA-256 `6370ae5d9a992d28a7b47c0990ee7b778ed8390eb9f6ad56965f8afb39a7a5a1`）。包内 `libkeihome_hyos_lsp.so` 与受测未剥离库的 `.text` 段 SHA-256 完全一致（`fec9b196fd206f2333c52add29785314bc5ca6577005a9e019373f1a82be3cde`）；已留存 APK、`mapping.txt` 与未剥离 `.so`。
- **KeiHome 原地更新与 API 102 热重载**：从 `b1408` 覆盖安装至 `b1412`，核验已安装 APK SHA-256 一致；`system`、`com.android.systemui`、`com.android.thememanager`、`com.android.settings`、`com.miui.securitycenter`（含 `.remote` / `.power`）均完成热重载与旧代 DEX 释放，无系统进程重启。
- **系统桌面 1029 → 1036 原地升级与原生初始化**：覆盖安装 `.artifacts/inputs/launchers/1036/launcher.apk`，核验已安装 APK SHA-256 为 `9d136bc6390b8381dbf580587612adfa4a359969d0b2c8bcb789288d8399e754`（`versionCode=801031036`）。新桌面进程 PID `2129` 启动日志确认：
  - `native_init accepted hyos_spawner`、`KeiHomeLspMadvise` 直接挂钩 `libhyper_os_flutter.so`；
  - `KeiHomeThreadPrio`（3 库）、`KeiHomeWallpaperReconnect`（`bind=0x70560cc49c`、`trig=0x70560cd244`、`get=0x70560cf148`）、`KeiHomeLabels`（`builder=0x16fef38`、`lines=0x926928`）、`KeiHomeHighlight`、`KeiHomeMaterial`（1x1 文件夹背景）、`KeiHomeMonet`（`tint`/`selection`/异步门控）、`KeiHomeImageRecovery`（`clone=0xa39d34`、`update_return=0x180eca0`）、`KeiHomeDock`（`child=1`、`phone=0x139af58`）、`KeiHomeGlass`（`sites=3`、`extraScopes=2`、`ambiguous=0`）、`KeiHomeIconDim`、`KeiHomeRecents`、`KeiHomeMamlRelease`（`capacity=256`）与 `KeiHomeMamlShare`（`hits=1`）全部就绪；
  - 原生策略握手：`policy greeting sent: pid=2129 capabilities=0x3ff3ff`（全能力位就绪），系统侧 5 项策略应答与 85 次图标刷新回调均成功，无崩溃或拒绝日志。
- **视觉与页面复核**（5 张真机截图均经 `image-prep` 肉眼核验）：
  - 桌面首页（`home-1036.png`）：Dock 玻璃底板、搜索胶囊、小文件夹与大文件夹、壁纸调暗及双行标题均正常无裁切；
  - 最近任务（`recents-1036.png`）：卡片超椭圆圆角与暗色任务图标无白底残边；
  - KeiHome 状态页（`keihome-status-1036.png`）：显示 `模块已就绪`、`桌面在线`、`Home 1036`、`PID 2129`、`系统 · 已加载`、`桌面 · 已就绪`；
  - 桌面外观页（`keihome-appearance-1036.png`）：`2 / 2 项受支持的设置已确认`，标题色、文件夹标题色与阴影等选项均可用；
  - 运行环境与版本页（`keihome-env-1036.png`）：准确解析出 `RELEASE-8.01.03.1036-261123-12141725-R`（`801031036 · API 35–36 · compileSdk 36`）与 `HyperLauncher 修订号 7d2bb0cd`。
- **状态无损核验**：升级前后 `system_server=3925`、`com.android.systemui=6191`、`com.android.thememanager=31706`、`com.miui.miwallpaper=5769` 均未重启，`com.miui.home=2129` 全程稳定；`Night mode: yes`、`launcher4x6.db`（219 条项目 `98d5d9c6...`、11 屏 `3e941d52...`）、全部 6 份壁纸文件及 `/data/system/theme/icons`（`299f8331...`）SHA-256 均与升级前完全一致。
- **验收边界**：保留原有关闭状态的 Monet 图标开关，未人为切换 Monet 开关、主动断连壁纸服务或测试 Pad 机型与 1036 新增安装会话进度图标跳转；已挂载图标高光即时刷新仍保持日志标明的未验证边界。
