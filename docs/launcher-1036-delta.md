# Home 1029 → 1036 差异分析

分析日期为 2026-12-15，适配前的 KeiHome 基准为 `95d30629`。两个签名一致的原包均留档在
`.artifacts/inputs/launchers/<版本>/launcher.apk`（`1036` 已从下载目录移动归档，并同步记录至
`.artifacts/inputs/manifest.json`）。本文仅记录从发行包与二进制反汇编可直接观察到的变化；
符号去重、内联策略与对象池布局调整不会等同于功能增删。

| 项目 | 1029 | 1036 |
| --- | --- | --- |
| 版本 | `RELEASE-8.01.03.1029-261123-12081903-R` | `RELEASE-8.01.03.1036-261123-12141725-R` |
| versionCode | `801031029` | `801031036` |
| APK 字节 | 62,555,953 | 62,580,529 (+24,576 B) |
| APK SHA-256 | `8e31ec9624b8e2809bcc8a221fe44d8a7d475544539975e0234554369421faad` | `9d136bc6390b8381dbf580587612adfa4a359969d0b2c8bcb789288d8399e754` |
| 构建流水线 | `cdp-pipeline-1796727620218` | `cdp-pipeline-1797240126492` |
| HyperLauncher / UI 修订 | `1ef34ec0` / `6d3ede98` | `7d2bb0cd` / `e034242f` |
| compile / min / target SDK | 36 / 35 / 36 | 36 / 35 / 36 |
| Flutter | `3.38.3-mi-1.17.31-beta1` | `3.38.3-mi-1.17.31-beta1`（未变） |
| `hyper_theme` / `hyperos` / `rust_maml_sdk` / `frb` | `1.42.0` / `4.1.38` / `0.2.42` / `2.7.0` | 完全一致 |
| Rust SDK（`libapp_launcher.so` / `widget` / `resources`） | `1.7.20261116` (9+2) / `3.9.20261102` (4) / `1.7.20260709` (1) | 完全一致 |
| `libapp.so` 字节（`.text`） | 33,340,976 (`0x1622ae0`) | 33,345,080 (+4,104 B; `.text` `0x1621010`, -6,864 B) |
| `libapp_launcher.so` 字节 | 17,043,296 | 17,047,944 (+4,648 B) |
| `libnative_widget_sdk.so` | 2,962,504 | 2,962,504（字节级一致） |
| `libresources_frb.so` | 1,507,160 | 1,507,160（字节级一致） |
| `debug.elf` 字节 / 嵌入符号条目 | 5,571,128 / 87,645 | 5,576,632 / 87,646 (+1) |

## APK、清单、资源与原生库

逐项比较 ZIP 内部全部条目的 SHA-256：共**新增 0 项、删除 0 项、修改 8 项**，说明 1036 属于同一 `261123` 发布支线上的定向修复迭代。

- **签名与清单**：`apksigner verify --print-certs` 证书完全一致；`AndroidManifest.xml` 除 `versionCode`（`801031029 → 801031036`）与 `versionName` 外无任何权限、组件、元数据或配置项变动。两版均无 DEX（`hasCode=false`）。
- **资源与资产**：`resources.arsc`、全部布局 XML、图片、字体、`flutter-version.txt`、`pubspec.lock.txt`、`FontManifest.json`、`NativeAssetsManifest.json`、`app_tools.json` 全部字节级一致。
  - `assets/flutter_assets/AssetManifest.bin` 长度相同（111,649 B），仅有 40 处字节顺序差异，来源为打包阶段 `2.0x` 与 `3.0x` 资源变体的序列化先后顺序交换，无实际资产增减。
  - `assets/flutter_assets/assets/debug/build_info.txt` 更新流水线 ID 及 `HyperLauncher` / `HyperLauncherUI` 提交哈希。
- **四个 ARM64 原生库**：
  - `libnative_widget_sdk.so`（`19de341c...`）与 `libresources_frb.so`（`18f176c3...`）与 1029 **字节级一致**，原有 MAML ZIP 共享与延迟释放合约不受影响。
  - `libapp_launcher.so`（`+4,648 B`）：`dynsym` 无导出变更，仅新增 2 个未定义导入（`SessionInfo_get_session_id`、`RustDynWStream_drop`）；18 个 Rust crate 版本字符串全部维持不变。`.rodata` 仅新增安装会话图标缓存与进度同步相关字符串（`progress_session_icons`、`updateInstallSessionProgress`、`save_session_icon*`、`get_active_sessions`、`send session progress`、`load_progress_shortcut use session icon`）。
  - `libapp.so`（`+4,104 B`，其中 `.gnu_debugdata` 增加 4,108 B，`.text` 反而净减 6,864 B）。

## Dart AOT 变化与实质功能线索

按 `llvm-nm -nS` 分组比较 `1029.sym` 与 `1036.sym`，表面出现 255 个新增名称、255 个消失名称和 200 个长度变化组，剔除编译器噪声后的真实结构如下：

1. **编译器去重与编号噪声（非业务改动）**：
   - 226 对 `:get:`/`:set:` stub 仅因 Dart AOT 共享桩的代表方法名前缀从 `dyn` 切换为 `getEditIndicatorMarginBottom` 而整体改名，实际新增/删除字段为 0。
   - 25–26 个 `_FfiCallback_*` 因新增 `_fb_handleInstallSessionProgress` 导致 FFI 回调序号顺移。
   - `DeviceConfig.iconHeight` 并非删除，而是与 `ItemBackground._getBackgroundSize` 代码体相同，在 1036 去重后由后者作为代表符号名（20 个等长调用方同步体现该代表名切换）。
   - **140+ 个布局 getter 长度缩减（`GridController.currentConfig` 非内联级联）**：`GridController.currentConfig` 本身指令未变（两版均为 `0x64` B），但 1036 新增调用点后，Dart AOT 停止将其内联至 `GridController.*`、`DeviceConfig.*`、`Folder*`、`CellLayout*` 等 140 余处方法（例如 `GridController.titleLines` `0x9c → 0x54`、`GridController.hotSeatsHeight` `0x68 → 0x20`、`GridController.dockCellWidth` `0x114 → 0x90`、`GridController.dockCellHeight` `0x108 → 0x84`），反而将变短后的 `hotSeatsHeight`（`0x20` B）与 `titleHeight`（`0x28` B）内联进了部分调用方（包括 Hotseat 外层闭包与 `ShortcutIconWidget._buildTextWidget`）。

2. **真实业务改动（6 个收口主题）**：

| 子系统 | 1036 观察（含 Rust 与 Dart） | 适配及验证重点 |
| --- | --- | --- |
| 安装会话进度与图标缓存 | Rust 侧（`libapp_launcher.so`）接入 `SessionInfo_get_session_id` / `RustDynWStream_drop`，新增 `progress_session_icons` 缓存与 `save_session_icon` / `get_active_sessions` / `updateInstallSessionProgress`；Dart 侧新增 `FuncBridge.handleInstallSessionProgress`、`_fb_handleInstallSessionProgress`、`InstallProgressManager.handleInstallSessionProgress`，`LauncherModelProcessor.handleProgressRestore`（`+228 B`）改为按浮点进度同步，点击进度图标 `ApplicationProgressProcessor.onProgressIconClicked`（`+392 B`）新增 step6 跳转 Play Store 详情页兜底 | 不影响 KeiHome 图标包替换链路；验证进度图标与普通图标解析不冲突 |
| 冷启动配置等待与搜索栏重载 | `[ColdStart] settingsConfigsReady timeout 200ms` 放宽为 `5s`；`LauncherStateManager._getSettingsConfig`（`+140 B`）新增调用 `LauncherStateManager._reloadSearchBarIfNeed`，`LauncherSplitState._refreshSearchBar`（`-200 B`）与 `GridController.loadGridConfig`（`-508 B`）移除重复的 `updateTypeWhenSearchBarChange` 调用，统一收口至状态管理器与 `LauncherLayoutType.updateTypeWhenSearchBarChange`（`+28 B`） | 间接触发 `GridController.currentConfig` 非内联级联，直接影响标签行数与 Dock 合约 |
| 拖拽浮层与 Hotseat 标题 | 移除 `DragOverlayMarker._of` 与 `DragOverlayMarker.isFromHotseat`，`DragOverlayMarker.isInOverlay` 直接调用 `Element.dependOnInheritedWidgetOfExactType`；`ShortcutIconWidget._buildTextWidget`（等长 `0x790 B`）与 `ProgressShortCutIconWidget._buildTextWidget`（`-12 B`）均移除 `isFromHotseat` 判断；`CellLayoutGetxController.onDrop`（`-96 B`）移除冗余的无字模式/标题高度分支 | `ShortcutIconWidget._buildTextWidget` 虽总长未变，但 `getTextColor` 调用点从 `+0xf4` 前移至 `+0xe8`，随后 `titleHeight` 展开 `+0xc` 重新对齐至 `+0x1b0`，需修复 `launcher_label_profile` 对 `+0xf4` 的硬编码 |
| 最近任务与滑动手势 | `RecentsStatusBarController.releaseOnBackground`（`-36 B`）由枚举对象比较简化为直接标志位 `cbnz`；移除 `_TaskWidgetState._isLaunchTargetCard` 并微调 `_TaskWidgetState._handleDragEndVertical`（`-16 B`）；`SwipeDetector._reportDragEnd`（`+84 B`）新增通过 `Inst\|find` 读取系数做 `fmul` 缩放后再与 `1.0` 比较 | 核验最近任务白底、圆角裁剪与手势状态栏无回归 |
| 图标代理参数分派 | `FutureDrawableHandleProxy.toImage`（`+64 B`）在命名参数分派器中新增一个可选参数槽位检查 | 不影响 `IconCacheV2` / Monet RawImage 恢复主路径 |
| RemoteCompose / 主题 Dock / 文件夹 | `launcher-lifecycle.py` 的 47 项静态结构与变异检查在 1036 全部通过；仅主机侧离线脚本 `launcher_remote_fixture.py:73` 对 1029 固定对象池偏移 `POOL + 0x1d3a8` 的断言需要避免当成 1036 回归 | 确认 RemoteCompose 与 1029 新增生命周期路径本身未发生破坏性变化 |

## 适配前兼容性预检矩阵

在修改任何生产代码前，以基线 `95d30629` 对 `.artifacts/inputs/launchers/1036/` 执行全量离线解析器探针，结果如下：

| 模块 / 解析器 | 1036 预检结果 | 具体观察 / 失败原因 |
| --- | --- | --- |
| `arm64_dart_entry_index` | 通过 | 索引上限 `81920` 覆盖 1036 全部入口，无溢出 |
| `monochrome_gate` | 通过 | `function=0x1e3720c+0x204`, `gate=0x1e37308`, 40 项主机检查通过 |
| `monet_tint` | 通过 | `tint_rva=0x9a8f40`, 26 项拒绝用例 + 69 项 ARM64 桥接仿真通过 |
| `monet_selection` | 通过 | `run.py` 完整合约与符号对照通过 |
| **`monet_image_recovery`** | **拒绝** | `missing/ambiguous guarded Image clone`：`UninstallAppHelper._buildShortCutDoBoomAnim` 的 `0x100` B 窗口及 32 B 异步返回桩均未变，但窗口内有两条指向同一返回桩的外部 `b` 指令（`+0x34` 与 `+0x54`），现有逻辑仅规范化了第一条，第二条因目标距离偏移 `-0x50` B（`0x17f5f7a8 → 0x17f5f794`）导致窗口哈希失配 |
| `icon_highlight` | 通过 | 直接解析通过 |
| `small_folder_material` | 通过 | `FolderBackgroundWidget.build+0x80`（`0x171ee28`）与 `1036.sym` 一致 |
| `icon_dimming` | 通过 | `ShortcutIconWidget._buildTextWidget+0xf0`（`0x16ff028`，已自动跟踪 `-0xc` 位移）与 `MessageDecorationBox._buildDecoration`（`0x1743f38` / `0x1743fdc`）全部与 `1036.sym` 一致 |
| `transition_blur`（含抽屉空闲） | 通过 | `folder=0xa78588`, `drawer=0xf85614`, `drawerIdle=0xf3e85c` |
| `carousel_idle` | 通过 | `host=CurrentOrFallback`, `prepare=0x1612a50`, `eager=0x1618684`, `visible=0x1a07688`, `drag=0xc77120`，与 `1036.sym` 一致 |
| `maml_icon_update` | 通过 | `proxy=0x15e6270`, `clock=0x15e6278`, `timerLoad=0xb843f030`, `cover=0x13e2748`, `repl=0xf971fb60`，与 `1036.sym` 一致 |
| `recents_white_backing` | 通过 | 直接解析通过 |
| `wallpaper_reconnect`（`libapp_launcher.so`） | 通过 | 三入口相对 1029 统一后移 `+0xf94`：`do_bind=0xcc649c`, `trigger=0xcc7244`, `get_service=0xcc9148`，全部结构体偏移不变（`arc=0x10`, `dest=0xd5`, `recon=0x101`, `bound=0x38`） |
| `maml_zip_release` / `maml_zip_share` | 通过 | `libnative_widget_sdk.so` 与 1029 字节级一致 |
| `launcher_glass_material` + 搜索胶囊 + `dock_glass_refresh` | 通过（经 `ResolveLauncherLabelState`） | `ResolveLauncherLabelState` 独立允许 `0x2b`/`0x2f`（`config=0xb57a9c`, `rx_field=0x2f`, `value=0xfc2d80`），因此主材质、搜索胶囊（`admitted=0x2`）与刷新链均通过 |
| **`launcher_label_profile`** | **拒绝（并存在隐性失效）** | ① 第 443 行 `config_field = inline_lines ? 0x2f : 0x2b` 将 `Rx<GridConfig>` 字段偏移错误耦合到 `titleLines` 是否内联 `currentConfig`——1036 字段仍为 `0x2f` 但 `inline_lines=false`，触发 `unsupported label fields/patch ingress`；② 即使修通第 443 行，第 452 行硬编码 `Call(im, p.builder + 0xf4)` 也会因 `ShortcutIconWidget.getTextColor` 前移至 `+0xe8` 而导致六项「桌面外观」开关在 1036 上静默降级关闭 |
| **`dock_glass_profile`** | **拒绝** | `ambiguous Dock instruction roles`：`Outer` 闭包（`0x139a70c`）在 `+0x2d4` 处因 `GridController.hotSeatsHeight` 缩短为 `0x20` B 被内联展开为 `bl GridController.currentConfig; ldur d0, [x0, #0x4b]`（多 1 条指令），导致 `kDockOuter` 合约失配；`GridController.dockCellWidth`（`0x9ffed8`, `0x90` B）与 `GridController.dockCellHeight`（`0x993ec0`, `0x84` B）亦需纳入最新模式校验 |

## 适配计划

1. **`launcher_label_profile.cpp`**：
   - 将第 443 行与 `ResolveLabelState`（第 165 行）对齐：独立允许经过验证的 `0x2b` 或 `0x2f` `config_rx_field`，不再将其与 `inline_lines` 绑定。
   - 将第 452 行 `Call(im, p.builder + 0xf4)` 改为在 `[p.builder + 0x80, line_call)` 内搜索匹配 `kTitleColor` 的唯一直接 `BL` 调用（0 个或多于 1 个均 fail-closed），确保六项「桌面外观」门控（标题色、文件夹标题色、自适应蒙版、大图标裁剪、应用/文件夹阴影）在 1029 与 1036 均精确命中。
2. **`dock_glass_patterns.inc` 与 `scripts/tests/dock-glass/fixtures.json`**：
   - 将 `1036`（`outer=0x139a70c`、`inner=0x139af58`、`phone_size=0x48c`、`theme_child=true`）加入 `fixtures.json`，通过 `generate_patterns.py` 重新生成合约表，并验证全量 19 个样本的独立符号对照与桥接用例。
3. **`monet_image_recovery_resolver.cpp` 与 `scripts/tests/monet-image-recovery/generate_contracts.py`**：
   - 在 `GuardedClone` 规范化中，对所有指向**同一个已通过 32 B SHA-256 校验的 `tail` 目标**的外部 `b` 分支统一做相对偏移掩码（指向其他地址的分支仍保持精确校验、fail-closed），并重新生成 `monet_image_recovery_patterns.h`，验证全量样本与变异拒绝测试。
4. **离线回归样本与真机验收**：
   - 将 `1036` 纳入全部原生/Python 离线样本清单，随后在 `pandora`（Xiaomi 17 Pro, OS4.0.10.0）覆盖更新 KeiHome 与系统桌面 1036 并完成全能力实测与视觉复核。

## 复查路径

本地 `.artifacts/research/launcher-1036/` 保留 `1029.sym`、`1036.sym`、`manifest.diff`、`badging.diff`、`sign.diff`、`apkadded` / `apkremoved` / `apkchanged`、`symboladded` / `symbolremoved` / `symbolchanged`、`symbolchanged_full.txt` 与预检日志。以上静态结论均将在适配与 `pandora` 真机升级后另行形成 `docs/launcher-1036-compatibility.md` 验收记录。
