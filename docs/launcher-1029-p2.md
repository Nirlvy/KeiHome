# 1029 P2 生命周期研究与回归

2026-12-12 至 13 日，pandora OS4.0.10.0.XBLCNXM，Home 801031029。
证据在 `.artifacts/research/1029-p2/`。对后续样本先运行离线检查。

```sh
python3 scripts/tests/launcher-lifecycle.py --negative .artifacts/inputs/launchers/1029/libapp.so
```

脚本核对嵌入符号和 ARM64 直接调用。变异检查分别破坏编辑集合、提前返回、
定时器取消及两个小部件释放入口，均被拒绝。调用存在不能代替实机检查。

## 文件夹

标记、清除、查询都访问同一静态槽的 LinkedHashSet。异步请求前存在清除，
默认名称回调在 setTitle 前读取编辑标记并可直接返回。setTitle 另有写库路径。
升级前后对类型 2、21、22、23 的四条候选记录比较 ID、标题、itemFlags 摘要，
结果一致。没有修改用户名称。未证明内存标记跨进程恢复，未开启自动改名。
下一步用临时文件夹覆盖等待建议时改名、重启、同名场景。证据不足时只允许主动采纳。

## 最近任务

overview.mp4 和 cancel.mp4 分别记录 b1186 和 b1187。第一轮短滑实际回桌面，
第二轮显式 CANCEL 后前台仍为 KeiHome。两轮各有两组 hideTentative、confirmHidden、
show，均在同一 generation 内配对。查看进入、快速切换和回桌面的圆角及状态栏恢复，
未捕获 cancelTentative 分支。保持 OEM 控制器的代次和超时归属。未增加竞争写入。
MiuiBackGestureHook 0.12.7 已安装，未确认原生 Hook 在本进程激活。仍需双模块对照。

## MAML 与 RemoteCompose

fstat 期间策略关闭后，清理线程可能尚未持锁，原路径仍能增加旧目录的强引用。
新路径在表锁内再读策略，关闭时先解锁，再交给原生打开路径。已有读取者保持原有
释放责任。旧实现触发回归断言。两种布局在 ASan/UBSan 和 TSan 下每轮共 49 项通过。
延迟释放测试中 9,287 次分配均只释放一次。

b1186 切换前台后等待两秒，再采六个点。为桌面全进程数据，不能归因到单个引擎。
原始记录在 *.samples。

| 画面 | 采样秒数 | 用户态与内核态时钟滴答增量 | 末次 FD 数 |
| --- | ---: | ---: | ---: |
| 首页含 MAML 时钟 | 5.36 | 4 | 434 |
| KeiHome 覆盖 | 5.36 | 0 | 377 |
| 恢复首页 | 5.29 | 4 | 434 |
| 相邻页 | 5.27 | 3 | 444 |
| 再次 HOME 仍在相邻页 | 5.34 | 3 | 444 |

MAML 可见性有日志，跨午夜录像显示时钟已更新。RemoteCompose 的 ticker 驱动动画及
系统时间更新，dispose 释放 ticker、位图缓存和离屏状态。未识别到能独立确认的
RemoteCompose 动态样本。仍需分别验证动态进度、移除及重新挂载。未强行停止 ticker。

## 验收

正式签名版 1.23.0+ge7efb53.b1187。覆盖安装、8 个观测目标热重载与 Java 核对通过。
新桌面 PID 12195，握手 0x1f3ff，ZIP 共享与延迟释放初始化、命中日志均已观察。
系统及 SystemUI 进程不变。录制后布局、主题、夜间模式和壁纸校验一致。

## 12 月 13 日续测

在带 pyelftools 和 Unicorn 的本地原生测试环境运行。去掉 --branches 可只检查静态调用图。
分支测试仅适用于 1029；适配其他桌面时应先核对方法体、寄存器与字段。

```sh
python3 scripts/tests/launcher-lifecycle.py --negative --branches .artifacts/inputs/launchers/1029/libapp.so
```

27 个角色、5 个反例、16 组 ARM64 分支场景通过。Unicorn 执行样本实际指令，
用合成字段提供边界条件，遇到目标调用或返回即停止，没有运行 Flutter VM。

- 编辑退出路径先标记再设置名称。异步更新路径先清除标记，再请求默认名称并注册回调。
  两个场景从查询标记后的返回点开始。编辑过则提前返回，未编辑则到达写入调用。
  这不能证明重启后集合会重建，不能据此允许自动覆盖用户名称。
- 最近任务对 2 种代次、2 种持有状态、2 种整数表示分别执行 _owns 和
  cancelTentative 的代次判断。只有当前代次且处于暂时隐藏状态才进入清理调用。
- RemoteCompose 组合有无计时器与 ticker 未创建、已停止、活动中三种状态。
  有待处理计时器时先到达取消入口。无计时器时分别到达创建前的分配点、重启入口、
  直接返回。不要对活动 ticker 重复调用 start。MAML 单独检查 Overview 到调度暂停、
  暂停全部、恢复候选和生命周期守卫的连接。

真机复测沿用 b1187、桌面 PID 12195。next/gestures.mp4 与 next/events.log 显示
第 3 代从 homeHoldState 进入并正常恢复；第 4 代快速切换后 appPaused 先释放，
随后 recentsDispose 的 show 因持有权失效被跳过。录像可见回到首页，时钟从
00:08 变为 00:09。pre.json 与 post.json 相同。没有声称真机命中 cancelTentative，
也没有改动第三方模块、重命名用户文件夹或把 MAML 时钟当作 RemoteCompose 样本。

## 12 月 14 日复核

沿用上面的 1029 原包和命令。首轮检测 34 个角色，11 次破坏必要条件的
负例均被拒绝。24 个分支场景中，新增 8 个针对 RemoteCompose 的
`_maybeStartTicker`。从各个托管谓词返回处起步，提供已有 timer、ticker 和
合成的文档指针，观察到以下分支。

- 文档动画、跑马灯任一为真会进入取消低频 timer 的路径，准备使用 ticker。
- 二者都为假时还要检查粒子和监听器。两个条件中任一个成立仍会进入
  ticker 路径。两个条件都不成立才进入已有 ticker 的释放调用。
- `_onTick` 仍处理系统时间、触摸表达式、粒子和下一帧期限。启动和停止
  不是单一的页面可见性判断。本次没有添加全局停帧开关。需用真实
  RemoteCompose 挂件核对页外、遮挡、重新可见和移除时的更新。

其余新增检查覆盖 1029 单包刷新中的旧缓存、V2 普通及单色缓存、图标句柄
和更新回调。Dock 主题图通过 `HotseatThemeBackgroundData.parse` 解码
九宫格，更新时发布新数据，旧图经 `_disposeAfterFrame` 等待帧结束。
实验叠加玻璃时要沿用这套所有权；不能缓存已归还的旧图。当前 Pandora
主题没有单独的 com.miui.home 资源，最初三份 MTZ 也未发现明确以 Dock
或 Hotseat 命名的背景条目，尚不能据此验证真机九宫格拉伸。

应用标题的 `IconTitleColorController._reload` 读取主题颜色并更新
ValueNotifier。文件夹标题有单独的 `_folderTitleTextStyle` 和网格字号读取。
后续已定位独立取色与标准阴影分支，分别完成应用和文件夹的真机对照。
见[独立标题及标准阴影](launcher-1029-appearance.md#12-月-14-日独立标题及标准阴影)。
上述离线检查不参与运行时版本判断。

### 帧调度下限与文件夹样式

后续补测增加 `RemoteComposeFrameDriver.clampNextFrame`。该轮共 35 个角色、
12 个负例、33 个分支场景。直接执行 1029 的入口确认 -1 原样返回，0 在查询
默认帧率前变成 1，正数保持。模拟取整后间隔为 17 时，1、16、17 和 1000
分别得到 17、17、17 和 1000。这里的 17 是测试输入，不能当成机型固定值。
若后续为离屏实例限制更新频率，必须保留 -1，不能把原本更长的等待缩短。
这个测试没有注入真实挂件，也没有修改运行时调度。

1029 文件夹图标标题构造器在取得网格字号前保存 x2，分配样式后将同一参数
写入样式字段。字号从另一路读取。仅凭这个入口无法断言上游颜色来源或安全
构造阴影列表，不能直接用应用标题色替代所有文件夹状态。

### Dock 和 RemoteCompose 生命周期补测

在同一份 1029 libapp.so 上运行以下命令。分支检查需要 Unicorn 和保留嵌入
符号的原始 ARM64 镜像，变异只作用于内存副本。确认 68 个入口及其调用关系，
拒绝 47 组变异。默认执行 218 个分支场景。加入下文的四张 Dock 图片及五份
RemoteCompose 文档后共 244 个场景。

```sh
python3 scripts/tests/launcher-lifecycle.py --negative --branches .artifacts/inputs/launchers/1029/libapp.so
bash scripts/tests/dock-glass/run_tests.sh
```

| 路径 | 1029 上核实的行为 | 仍需实机确认 |
| --- | --- | --- |
| 主题图解码 | 过期结果只释放刚解码的图片。新旧都为空时跳过发布。替换已有图片时，旧图延迟到帧末释放 | 快速切主题、切深浅、锁屏返回时旧图是否残留或提前消失 |
| 九宫格 | 检查有没有解码出的分割数据，以及无分割数据时宽或高只有一像素的处理分支 | 用带非对称拉伸区的真实主题检查边缘、圆角、缩放和内容边距 |
| 亮度和资源路径 | 只在主题启用且资源存在时读取 Home 资源。模式不变时不清理缓存，模式变化时清理并通知。销毁时移除监听，释放旧图 | 用日夜内容不同的真实主题切换亮度，检查桌面正在使用的图、返回和 Pad |
| Player | 已有待处理帧时合并新请求。检查更新和销毁时监听器移除与重新注册的调用顺序 | 切页后恢复首帧、换源和重挂载时是否有重复回调 |
| 共享状态 | 旧 Player 和更新器按身份分别解绑，不能清除新持有者。检查局部更新分支，复用同一状态时跳过持久离屏资源释放 | 覆盖离屏期间变更进度、时钟跨分钟、动画切换和资源替换，核对恢复画面与最新数据 |

Dock 几何通过 54173 项检查。用同一 Release 链接产物运行
`scripts/tests/dock-glass/` 下的 test_bridge、test_refresh、test_modes、
test_glass_scope，分别通过 4457、1692、630、593 项。1029 结构解析得到
`glass_child=1`，结构与拒绝用例通过 129 项。这些检查不能判断实际的主题图
与玻璃前后关系、透明度或渲染开销。

最初三份 MTZ 的 com.miui.home 均为空归档，两个 ZIP 也没有
`hotseat_background.9.png` 或 `hotseat_background.png`。Pandora 的活动主题
未提供 com.miui.home，缓存中的五个 mrc 文件均为空。当前桌面组件记录、
缓存和布局未能证实有 RemoteCompose 实例。MAML 不计为该引擎的样本。
保留系统调度与现有 Dock 绘制行为。下一轮先确认主题确实加载了对应背景、
动态组件确实进入 Player 或 Document 路径，再按上表做对照。
起初的回执在 `.artifacts/continue1214/` 下的 branches.json、dock.log
及各项 dock-*.json。最新完整记录在 `multi/brightness-all.json`。

#### 直接检查主题 Dock 资源

用 `--dock-mtz` 读取嵌套的 `com.miui.home` ZIP。仅匹配 `res/drawable*/hotseat_background.9.png`
及其 `nightmode/` 版本，检查条目大小、重名、PNG 校验和、编译分割点数量与范围。
全程在内存中读取选中条目，不安装主题。`--dock-png` 可单独传入已取得的编译资源。

```sh
python3 -B scripts/tests/test_launcher_dock_fixture.py
python3 scripts/tests/launcher-lifecycle.py --negative --branches .artifacts/inputs/launchers/1029/libapp.so \
  --dock-mtz "$SAMPLES/hyper-glass.mtz" \
  --dock-png "$SAMPLES/miuiandroid-0-drawable-hdpi.9.png" \
  --dock-png "$SAMPLES/miuiandroid-0-drawable-xhdpi.9.png"
```

- oxfury 的 [Hyper Glass](https://www.miuithemer.com/themes/hyper-glass-hyperos-theme-for-xiaomi-and-redmi-phones/)
  与[归档清单](https://github.com/AndreBFarias/Dracula_Hyper-OS3/blob/d6445f174e62cad504bbc76621131d9f4afc8bed/docs/HYPER_GLASS_SPEC.md)
  的 SHA-256 `e6d712e294a888c7491e7752699305c8e397401fc674f08bc69c3f42f2b35f71` 一致。
  日夜 xxhdpi 图均为 1080×288，分割矩形 `[581,127,582,128]`，左右各 140，上下各 34。
  原图 alpha 范围 0–153，中心 51。两份 PNG 内容相同，不能用来判断换图是否及时。
- [miuiandroid 的 MIUI 4.0 Black Android 1089](https://github.com/miuiandroid/MIUI-V4-Theme-XML/blob/9a71486cdd97be13ea0b27052ee5a6bc278a739a/MIUI-4.0-Black-Android-1089.mtz)
  提供 3×107、3×160 两张完全透明的图，拉伸区均在最底一行。

脚本用原始 `npTc` 字节执行 1029 `decodeNinePatchChunk` 中读取分割点和边距的指令，
在托管对象分配边界分段执行矩形校验和 `_buildImage`。正密度时先取基准倍率乘以
`3 / systemDensity`，非正密度保留基准。存在拉伸区时每个轴还须容纳两侧固定边距和
至少一个拉伸像素。Hyper Glass 在 360×96、320×128 和 720×76 三组目标下分别得到
3、3.375 和约 3.789。原始记录在 `.artifacts/continue1214/multi/dock-mtz.json`，
`SAMPLES` 指向相邻的 `samples` 目录。四组读取回归覆盖日夜异图、重复路径、过大条目及损坏分割数据。

[主题图和 Glass 的子项顺序](dock-glass-refresh.md#themed-hotseat)已单独验证。
[手机锁屏往返](launcher-1029-release.md#12-月-15-日手机复验)已验证当前主题和深浅图标切换。第三方主题的叠加效果与日夜异图只确认资源和渲染路径，有具体反馈时再用原主题复现。Pad 不在本轮范围。

#### 用真实文档核对 RemoteCompose 调度

使用 AndroidX 提交 `2b3f59189e1b98d8911ecaebb2e55dac598f5489` 的
[五份 player-view 示例](https://github.com/androidx/androidx/tree/2b3f59189e1b98d8911ecaebb2e55dac598f5489/compose/remote/integration-tests/player-view-demos/src/main/res/raw)
及[两个测试类](https://github.com/androidx/androidx/tree/2b3f59189e1b98d8911ecaebb2e55dac598f5489/compose/remote/remote-core/src/test/java/androidx/compose/remote/core/testing)。
样本的文件名及 SHA-256 见 `scripts/tests/launcher_remote_fixture.py`。仅在本地使用这些文件。

把五个 `.rc` 文件和 `HeadlessRemoteContext.java`、`SoftwareRasterPaintContext.java`
放到 `$RC`。`$CP` 包含 `androidx.compose.remote:remote-core:1.0.0-alpha24`
（本次 JAR SHA-256 `91d57dec6bbc99475f324b6509ad51f8074cf68ac89875265614a6941454943d`）、
`jspecify` 1.0.0、`annotation-jvm` 1.9.1 和 Kotlin 标准库 2.2.21。用 JDK 17 以上执行。
脚本的基础读入回归在 `python3 scripts/checks.py scripts-stdlib --run` 中，无需 AndroidX 或 Unicorn。

```sh
mkdir -p "$RC/build"
javac -proc:none -cp "$CP" -d "$RC/build" "$RC/HeadlessRemoteContext.java" \
  "$RC/SoftwareRasterPaintContext.java" scripts/tests/RemoteComposeSamples.java
java -Djava.awt.headless=true -Xmx224m -cp "$RC/build:$CP" RemoteComposeSamples "$RC" > "$RC/results.json"
python3 scripts/tests/launcher-lifecycle.py --negative --branches .artifacts/inputs/launchers/1029/libapp.so \
  --remote-samples "$RC/results.json" --dock-mtz "$SAMPLES/hyper-glass.mtz" \
  --dock-png "$SAMPLES/miuiandroid-0-drawable-hdpi.9.png" \
  --dock-png "$SAMPLES/miuiandroid-0-drawable-xhdpi.9.png"
```

AndroidX 解析每份文档并记录注册的监听器。模拟时间使用毫秒，在 55 秒绘制两份实例，
分别于 59.5 和 60.001 秒更新输入，仅绘制对照实例，63.333 秒再绘制两份实例。
计步通过 `DataListFloat.update` 写入 8000、9500 两个值。检查点为绘制指令参数、
表达式结果或位图调用次数。秒钟的旋转角度从 330° 到 378°，扫秒从 330° 到约 19.998°，
计步弧从 130.5° 到 171°。恢复值都与对照一致。彩屑两边都发起 100 次位图绘制。

彩屑依赖 `ID_ANIMATION_DELTA_TIME`。单独推进时钟不能代替这个输入。测试在每个实例内部按绘制顺序跟踪
100 次位图绘制前的纵向平移量，避免比较两份独立的随机初始位置。对照组依次输入 0、16、32 毫秒，
另一组跳过 2 秒绘制后依次输入 16、0、32 毫秒。逐项检查位移等于 `(100 + 5 × 序号) × 帧间隔秒数`，
序号从 0 开始。恢复首帧使用显式输入的 16 毫秒。这个检查覆盖 AndroidX 绘制参数，系统播放器和
Home 自行提供的帧间隔、像素变化仍需在对应环境验证。

Home 1029 的 `ViewWidgetConverter._applySetDrawInstruction` 从系统操作中读取绘制指令，
再调用 `RemoteComposeParser.parse`、可显示性检查及最终显示决策。ARM64 测试分段执行原始
`WireReader` 读头、版本和前缀分支，五份样本均无需修正前缀，兼容级别为 6 或 7。
五份文档各取五个时间点，将 AndroidX 记录的监听器输入 `getOpsToUpdate` 的判定分支。
没有更早的待办操作时，25 项结果一致。这里没有在 Home 内执行整份文档的解析和绘制。

| 文档 | 当前毫秒数为 0、33、999、59999、60001 时的请求值（毫秒） |
| --- | --- |
| `clock.rc` | 1002、969、3、3、1001 |
| `experimental_sweep_clock1.rc` | 均为 1 |
| `step_progress_arc.rc`、`battery_radial_gauge.rc`、`impulse_demo_confetti_demo.rc` | 均为 -1 |

`_onTick` 会在粒子、边缘效果、跑马灯或涟漪活跃时把请求提升到 1，再应用帧率限制。
最终为 -1 时停止 ticker 并取消、清空计时器。1 表示继续。更长的间隔停止 ticker，
替换原计时器，按毫秒转微秒等待。直接用监听器的 -1 判断动画结束会漏掉活跃效果。

沿 `_RemoteComposeViewState._ensureTicking` 的直接调用找到对应的 `TickerProviderStateMixin`
实例化代码，验证 `TickerMode.getNotifier` 和 `Ticker.muted=`。禁用时取消已登记的帧回调并
清空标识，启用时仅给仍活跃且没有待处理帧的实例调度。这个机制和延迟计时器、共享数据更新
各有自己的生命周期。还要确认宿主是否在翻页时更新当前实例的 `TickerMode`。

#### Pandora 系统播放器的离屏对照

12 月 14 日在 Pandora Android 17 上，用 `RemoteViews.DrawInstructions` 加载上面五份原始文档。
记录的视图类型均为 `com.android.internal.widget.remotecompose.player.RemoteComposePlayer`。
测试宿主由仪表进程创建，没有向桌面添加挂件。Home 1029 的 Flutter 播放器与 Android
框架播放器是两套实现。下面的数据只用于判断哪些工作值得在 Home 上继续检查。

`RemoteComposeDeviceTest` 的窗口模式用 `SurfaceControlViewHost` 挂载扫秒时钟。宿主没有
连接到用户桌面。每次改变位置或可见性后预留 90 ms，接着记录约 300 ms 内子树向上
报告的失效次数及 `ViewTreeObserver.OnDrawListener` 收到的窗口绘制次数。硬件加速下
父容器的 `dispatchDraw` 可能不会重复调用，单看它会误判子树已经停帧。

| 状态 | 裁剪后的可见宽度 | 第一轮失效 / 绘制 | 第二轮失效 / 绘制 |
| --- | ---: | ---: | ---: |
| 完整可见 | 500 | 16 / 16 | 9 / 9 |
| 移出一半 | 250 | 19 / 19 | 9 / 9 |
| 完全移出，仍为 VISIBLE | 0 | 18 / 18 | 9 / 9 |
| 保持位置，改成 INVISIBLE | 0 | 0 / 0 | 0 / 0 |
| 恢复 | 500 | 18 / 18 | 9 / 9 |

显式隐藏能消除该窗口在观察期内的重复绘制。这里统计的是绘制回调，未测 GPU 提交、
功耗或桌面进程的工作量。两轮观察的每段时长均为 300 至 309 ms。

像素模式按文档的原始尺寸和测试上下文的 160 dpi 绘制，设备显示设置保持原样。
四帧依次为初始、恢复首帧、重新创建播放器、再次绘制。

- 计步初始为 7250。不可见期间对同一播放器依次 `reapply` 8000 和 9500 的文档副本。
  恢复第一帧与新建播放器直接显示 9500 的结果逐像素相同，且不同于初始帧。
- 秒钟和扫秒时钟在恢复和重新挂载后均继续变化。扫秒跨分钟后仍有更新。
- 电量表保持静态。彩屑组件收到按下和抬起事件，四帧像素相同，未验证粒子运动。
- 部分像素用例曾被系统冻结，恢复对应测试进程后只检查内容，不以其等待时间衡量性能。

复测可使用[匹配的主包和测试包](testing.md)，预先确认样本与上文 SHA-256 一致。
将一份已核验的 `.rc` 以原文件名推到 `/data/local/tmp/` 下未占用的位置。指定测试类和参数，
检查 `OK (1 test)` 以及 `KeiHomeRcTest` 日志。未传样本参数时该项跳过。

```sh
adb -s "$SERIAL" shell am instrument -w -r \
  -e class os.kei.hyper.home.RemoteComposeDeviceTest \
  -e remoteSample "$NAME" -e remoteSha256 "$SHA256" \
  os.kei.hyper.home.test/androidx.test.runner.AndroidJUnitRunner
```

像素模式从应用缓存的 `rc-$SHA256` 获取 `0.png` 至 `3.png`，导出核对后只删除本次创建的
文件和空目录。窗口模式为 `experimental_sweep_clock1.rc` 额外传入 `-e remoteWindow true`，
结束后释放独立窗口。测试完成后移除对应的临时 `.rc`。

这次保留正式签名的 R8 主包 b1354。最初两次启动 AndroidJUnitRunner 缺少 Kotlin 和
AndroidX Tracing 的未混淆类，仪表进程退出。仅本次测试包额外打入标准库和 Tracing，
仅运行不依赖主包内部符号的上述用例。b1357 验证五份像素样本，b1360 再验计步及两轮窗口。
本地记录在 `.artifacts/continue1214/multi/remote/` 的 `b1357/player-*`、
`player-step_progress_arc.rc`、`window-first` 和 `window-experimental_sweep_clock1.rc`。
测试前后的两份布局库、自定义图标配置、主题 icons、深浅模式及 Home、SystemUI、
system_server 进程一致。后续涉及应用内部代码的测试仍需使用配套构建。

现有桌面布局还没有能确认进入 `ViewWidgetConverter` 的动态文档。实际接入前需核对实例
所属页面、堆叠和拖动预览的可见范围，保留局部更新与到期时间，验证同一实例的返回首帧。
本轮未给 Home 增加全局停帧开关。

#### 亮度、主题资源与 Dock 销毁

`ThemeChangeSignals.handleConfigEvent` 将 UI mode 变化交给 `ThemeResourcesSystem.applyNightMode`。
同一模式直接返回。模式变化时，系统更新主题资源及其备用资源的夜间标记，清理渲染缓存并
通知主题监听器。`HotseatThemeBackground.startListening` 先移除已有观察者再登记。
平台亮度回调进入 `update`，每次加载前递增请求序号。`dispose` 移除监听、递增序号、
清空当前图片并释放旧图。

用独立图片句柄模拟日间、夜间、再回到日间的三个请求。遍历六种解码完成顺序，分别覆盖
组件存活及销毁两种情况。存活时只有第三次请求能发布，旧图交给帧末回收。销毁后，
三次返回都走释放分支。测试在托管调用处暂停并注入返回值，真实回调时序仍需在桌面验证。

`ThemeResourcesSystem.getResBitmap` 先检查主题开关，再按包选择 Home 专用资源或普通资源。
选定资源缺失时取空值。`ThemeResources._getIconBitmapLocal` 按夜间标记选取不同的路径前缀。
最小宽度 360、719 dp 进入普通分支，720、1024 dp 先检查宽屏资源。这里验证的是分支选择，
Pad 上最终可见的尺寸和日夜换图仍待验收。

使用上文「用真实文档核对 RemoteCompose 调度」中的完整命令重跑。12 月 15 日核对的结果在
`.artifacts/continue1214/multi/brightness-{default,all}.json` 及相邻的 `.log`。
