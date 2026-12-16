# Home 0343 → 1029 差异分析

分析日期为 2026-12-12，适配前的 KeiHome 基准为 `2201ce30`。两个签名一致的原包均在
`.artifacts/inputs/launchers/<版本>/launcher.apk`。1029 从下载目录移动留档。
这是从发行包可观察到的变化。符号的增减也可能来自重命名、内联、裁剪或依赖升级，
不能直接换算成用户功能数量。文末列出可以单独验证的产品方向。

| 项目 | 0343 | 1029 |
| --- | --- | --- |
| 版本 | 8.01.03.343-261102-12071722-R | 8.01.03.1029-261123-12081903-R |
| versionCode | 801030343 | 801031029 |
| APK 字节 | 61,506,900 | 62,555,953 |
| SHA-256 | `20800a0eaeb69e0f071a36d4ac7861d0334cdff1746ad27106fdb85e28abe6b3` | `8e31ec9624b8e2809bcc8a221fe44d8a7d475544539975e0234554369421faad` |
| HyperLauncher / UI 修订 | cbe9f65c / 245fa0f8 | 1ef34ec0 / 6d3ede98 |
| compile / min / target SDK | 35 / 35 / 36 | 36 / 35 / 36 |
| Flutter | 3.38.3-mi-1.17.28-beta1 | 3.38.3-mi-1.17.31-beta1 |
| hyper_theme / hyperos / rust_maml_sdk | 1.38.5 / 4.1.35 / 0.2.38 | 1.42.0 / 4.1.38 / 0.2.42 |
| libapp 嵌入符号条目 | 85,136 | 87,645 |

## APK、清单与资源

逐项比较解压后的 SHA-256，共新增 5 项、删除 0 项、修改 20 项。

- 新增 badget_maml_dul.svg 和 Pad 精简桌面 4×6、6×4 各自的普通及 private_model XML。
  更新 Q18 和 Q81 的三份 OS4 默认布局。默认模板变动不能证明升级会重排已有布局。
- 导航演示的返回、主页、任务三张 WebP 和 HyperOSSymbolsVF 字体有变化。
  空白处双击息屏的本地化提示重新措辞。其余变化包含 AssetManifest、构建信息、
  Flutter 版本、pubspec 锁文件、资源表、清单、三个签名条目和四个 ARM64 库。
- 清单新增 BIND_CONTINUITY_SERVICE、READ_STEPS 声明，查询 Google Restore，
  新增 OsmosisSourceService 与 OsmosisTargetService 两个迁移服务及 gRPC 过滤器。
  NavigationBarTypeActivity 的 configChanges 从 0x00000d00 变为 0x80000d00。
  新增 supportOperationIconV2 元数据，不能由此认定所有机型都已启用。
- 两版均无 DEX，hasCode=false。libapp、libapp_launcher、libnative_widget_sdk、
  libresources_frb 均发生变化。原有 widget 库哈希不能直接沿用。

## Dart AOT 变化与功能线索

按 llvm-nm -nS 输出中的名称分组，新增 2,148 个名称，消失 414 个，
4,504 个同名组的长度列表发生变化。相同长度仍可能有指令或字段变化。
各项的完整列表保留在本地分析目录，可按类名反查。

| 子系统 | 1029 观察 | 适配及验证重点 |
| --- | --- | --- |
| Dock | HotseatThemeBackground 监听亮度、解析分片并延迟释放，新增 HotseatThemeBackgroundWidget 和内容侧内边距。_DockGlassWidgetState 分离深浅色本地与共享滤镜 | 核对主题图层、玻璃、裁剪及生命周期，不能重复绘制或提前释放共享滤镜 |
| 拖拽与工作区 | HotseatDragHandler 新增持久化、交互完成与放回检测。WorkspaceGetxController 有 68 个同名组变化，CellLayoutGetxController 有 52 个 | 核对数据迁移与视觉布局，避免用移动用户图标做探针 |
| 普通及大图标 | AdaptiveIconDrawable 增加主题蒙版解析、同步和全蒙版判断，BigIconDesktopStyle 增加形状、光照及包裹，IconPackageRefresher 新增按包刷新和 V1 缓存清理 | 自适应前景不能重复裁切，核对大图标和普通图标是否应分流 |
| 标题、抽屉与文件夹 | 新增 IconTitleColorController 主题重载、抽屉暂停状态、应用市场深链和条目标记同步，FolderInfoModel 记录用户编辑过的名称 | 保持用户改名，区分暂停应用和全局调暗，验证标题上色及换行 |
| 最近任务 | RecentsStatusBarController 增加临时隐藏、确认、取消、释放与超时。GestureAnimRecentsController 增加跨应用稳定等待、继承圆角及缩放计算 | 对照快速切换、取消、回桌面，避免与其他模块争用状态栏 |
| 动画 | 新增 GestureAnimVelocityTracker、OuterScreenCornerTransition、PreStartRecentsManager 的双任务稳定处理，RemoteAnimationManager 有 50 个同名组变化 | 分开观察外屏、分屏、普通手机，不能直接套用旧版时序 |
| 小部件 | RemoteCompose 增加滚动、布局、文档无障碍和状态更新，出现 RenderAppWidgetFlightVisibility、DesktopWidgetExposeCollector，时钟及 MAML 控制器有变化 | 区分绘制、可见性与数据更新，单独验证 SDK 资源释放 |
| 搜索及输入 | _SearchBarTouchScaleState、StylusHandwritingTracker、SafePinyinHelper 与 Rust 拼音入口出现，旧 PinyinHelper 部分符号消失 | 检查搜索按压缩放与材质边界，拼音排序需固定数据集确认 |
| 无障碍 | 文件夹移动、创建、滚动播报及 _RecentsA11yScrollFocusState | 检查 TalkBack 焦点和公告，普通截图不能证明可用 |

## 适配前验证

旧版在桌面名称的 Text 最大行数传递、ShortcutIconWidget._addDisableColor、
Dock 指令角色三处拒绝。高光测试停在小文件夹样本列表，材质测试停在版本列表，
这两项需纳入样本后再判断。最近任务白底和壁纸重连已通过独立测试。
壁纸三个入口为 0xcc5508、0xcc62b0、0xcc81b4，不能按上一版统一平移。

MiuiBackGestureHook 本地 840946f 的五组解析在两个样本均通过。
6e52608 在读取长指令序列前检查首指令，并合并共享入口扫描。其提交记录的
281 → 71 ms 来自该项目自己的设备测量。KeiHome 已有 Dart 入口索引，应先检查
剩下的全段扫描和重复解码。e3bcb78 的反射缓存、IPC 和诊断优化需要考虑类加载器
更换与热重载失效，不能跨进程代用旧句柄。

## 后续可独立讨论的功能

1. 主题 Dock 背景与玻璃共存。先检查九宫格边缘和深浅切换，再决定保留原背景或仅替换材质。
2. 根据壁纸和主题调整图标名称对比度。先比较 IconTitleColorController 在图标包切换时的更新时点。
3. 按应用刷新图标。对比单包更新与完整桌面重启的缓存命中和图标闪烁，优先保留原生通知路径。
4. 保留手动命名的文件夹，仅对未改名的文件夹应用建议。需要跨重启验证编辑标记。

## 复查路径

本地 `.artifacts/research/launcher-1029/` 中的 diff.py 比较两个 APK 和各自的
0343.sym、1029.sym。apkadded、apkremoved、apkchanged 为逐文件清单，
symboladded、symbolremoved、symbolchanged 为逐符号差异。manifest.diff 已去除
源行号噪声。两个 .res、.lock 文件分别来自 aapt2 和包内 Flutter 构建资料。
ref.json 是参考项目的独立对照。以上静态观察不等同于设备运行结果。
