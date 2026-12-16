# Phone 0339 和 0343 适配记录

2026-12-12 在 pandora（OS4.0.10.0.XBLCNXM）按 0338 → 0339 → 0343 顺序覆盖安装，保留 0343。
原包从下载目录移入 `.artifacts/inputs/launchers/<编号>/launcher.apk`。完整路径、字节数及 SHA-256 见
`.artifacts/inputs/manifest.json`。分析、测试和设备记录位于 `.artifacts/research/launcher-0339-0343/`。

| 版本 | APK SHA-256 | 桌面 PID |
| --- | --- | --- |
| RELEASE-8.01.03.339-261102-12021927-R | `d5f8b62571d22e641720c3c28778346de88d0427986ad57a5dd3923ec8288542` | 1877 |
| RELEASE-8.01.03.343-261102-12071722-R | `20800a0eaeb69e0f071a36d4ac7861d0334cdff1746ad27106fdb85e28abe6b3` | 6797 |

## 解析与回归

两版签名与 0338 一致。aapt2 解出的清单只变更 versionCode 和 versionName，均为
`hasCode=false`，无 DEX，Flutter 版本均为 `3.38.3-mi-1.17.28-beta1`。
0339 和 0343 分别更换了 libapp.so，0343 还更换了 libapp_launcher.so。
两个版本的 widget SDK 和 resources FRB 均与 0338 相同。

旧解析器在两版均拒绝最近任务裁剪路径。使用各自嵌入的 debug.elf 定位
`RecentsSuperellipseConfig.isEnabled`，重新生成 Dock 特征后只新增一种指令序列。
样本表的 outer 锚点位于背景调用者入口前 0x50 字节，沿用已有的搜索窗口。
这些偏移仅用于离线验证。运行时仍要求唯一命中及关联调用通过，不按版本或哈希分支。
17 个 Dock 样本通过独立符号比对。两版均通过最近任务白底、壁纸重连及变异拒绝测试。
0343 壁纸重连三个入口相对 0339 均前移 0x80 字节，无需更新生产代码。

Monet selection、RawImage 特征重新生成后与仓库一致。两版各自通过 gate、tint、
image、selection 以及最终链接校验，另有名称、高光、材质和 Dock 桥接测试。
两个 MAML ZIP 样本集也通过。签名 APK 中的原生库与未剥离测试库的 .text 相同。

## 参考研究

只读使用本机 MiuiBackGestureHook `840946f` 的 miui-home-hyos-native。
在 0338、0339、0343 上运行其 tests/run_resolver_image_regression.py，
Dart 状态、上下文操作、桌面侧状态、长按输入和 SfAnim 五组均可解析，见 reference.json。
其 Overview 多候选消歧要求共享退出回调的状态槽、对象和准备及发布目标，
之后才比较相邻对象池成员。该策略适用于有成对回调证据的情形。
本次失败来自缺失的指令变体，保留 KeiHome 的唯一性约束即可。
未复制对方源码、偏移或修改参考仓库。1029 未参与本次测试。

## 实机验收范围

覆盖安装 KeiHome `1.23.0+ge94ba6c.b1162.dirty`，包含此前的非桌面作用域调整。
保留原安装 APK、新签名 APK 和 mapping.txt。API 102 服务端报告 7 成功、0 失败、
0 未知，Java 侧完成核对。两次桌面更新后均重新验证安装包哈希、原生初始化和
`0xf3ff` 能力位。0339 曾收到一次 broker_status=2，随后状态页显示同一 PID 在线。
0343 直接就绪。两版均查看首页、文件夹、最近任务和模块状态页。
220 条桌面项目及 11 条屏幕记录的内容摘要与升级前相同，主题、壁纸、夜间模式、
system_server 和 SystemUI PID 均未改变。未切换 Monet 图标或主动触发壁纸断连。
高光初始化日志标明已挂载图标刷新未验证，保留此验收边界。
