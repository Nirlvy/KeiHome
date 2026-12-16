# Home 1029 适配与验收

[1.23.0 发布前验收](launcher-1029-release.md)记录候选版本、策略忙状态复核、旧包升级及验证范围。

[适配前的 0343 差异分析](launcher-1029-delta.md) 在代码改动之前提交。下列结果来自
2026-12-12 的 pandora 和主机。证据目录为 `.artifacts/research/launcher-1029/`。

## 解析契约

- 名称行数的 Smi 移位与解码交换 x1、x4。先验证加载、移位、字段写入、符号扩展和
  浮点转换，再以配置位选择恢复寄存器。前缀字段也随 Widget 变化。调暗解析兼容
  新的字段和对象池位置，保留旧布局约束。初版破坏了 7722，经修正，20 个 Phone
  样本均成功解析调暗入口。
- Dock 的列表保存后开始填充首项。以独立符号核对新布局，检查唯一根，保留
  RenderStack 新的类型范围判断、原生裁剪调用及任务圆角来源。18 个 Dock 样本
  的位置与嵌入符号一致。1029 的重复候选与根边界测试也通过。
- 新材质闭包在 Rx.value 返回后保存亮度，再按最近任务状态选择本地或共享滤镜。
  两个分支分别接入同一偏好，继续使用原生缓存和延迟初始化。刷新栈图绑定原始
  Rx 返回地址。新增的共享路径在桥接测试中单独运行，测试跳过无关控制器查找，
  设备上另核对三处安装。未人为切换所有深浅色组合。
- DeleteIconContainer 加入 Should 的直接调用图。将第四个调用者绑定到对应生成模式，
  旧调用图仍保持原约束。RawImage 离线生成器区分同名 dispose 及更大栈帧中的
  clone 守卫窗口。运行时不依赖符号、版本或样本地址。
- 1029 的 Monet gate、tint、image、selection 和最终链接检查通过。selection 有
  81 项主机检查、35 条桥接路径和 1,445 个原生断言。名称 624 个 ARM64 用例，
  材质 2,864 个桥接用例，Dock 3,561 个链接用例。MAML ZIP 两组测试通过。

## 性能对照

参考 MiuiBackGestureHook 6e52608 的首指令筛选。对通过 ValidateArm64DartImage
的可执行段只在已验证边界内直接读取候选首字，调用点先筛选 BL，再解码目的地。
后续跨边界读取、分支目标及候选唯一性仍由受检读取器核对。
在同一 Mac 使用 clang++ -O2，先解析名称，再计时材质主解析和搜索胶囊解析。
同一 1029 样本按旧、新、新、旧顺序各执行两组，每组六次。

| 实现 | 次数 | 均值 | 范围 |
| --- | ---: | ---: | ---: |
| 适配后、优化前 | 12 | 72.54 ms | 71.91–73.26 ms |
| 优化后 | 12 | 31.65 ms | 31.34–32.02 ms |

该段均值下降 56.4%。基准见 bench.cpp、unopt.cpp、slow.txt、fast.txt。
只覆盖加载阶段的两项解析。没有测量端到端启动、帧率或功耗。
后续若引入反射缓存或 IPC 合并，需要在模块热重载后重新验证类加载器归属、
回调交接和设置生效延迟。

## pandora

- 系统为 OS4.0.10.0.XBLCNXM。KeiHome 从 b1162 覆盖到正式签名
  `1.23.0+gfa60d82.b1169`，versionCode 123001169。APK SHA-256 为
  `f885394f8df8899434b94a544cf5b73c50394b17763713749d50b438822c2073`。
  已留存 APK、mapping.txt 与未剥离 SO。已安装 APK 的 .text 与受测库相同。
- API 102 返回 10 成功、0 失败、0 未知。system 和 SystemUI 均有 retired/adopted。
  脚本缺少 `System-server icon refresh hooks installed`，Java 交接检查返回 false。
  另见 final-java.log 中交接后图标回调、READY、caps=0xffff 和 recentsWb=true。
  此项保留为日志验收缺口。
- 系统桌面从 0343 覆盖到 1029，已核对 APK SHA-256。桌面 PID 23965，
  native_init 接受 hyos_spawner，原生握手 0xf3ff。材质 sites=3、
  extraScopes=2、ambiguous=0。壁纸重连、名称、高光、小文件夹、Monet、RawImage、
  Dock、调暗、最近任务和 MAML ZIP 均有初始化记录。
- 策略通道曾返回一次 busy，之后同一 PID 报告在线。实际查看首页、打开的文件夹、
  最近任务和状态页。结束时桌面 PID 未变，system_server 和 SystemUI PID 也未变。
  220 条项目和 11 条屏幕的布局摘要、图标主题、夜间模式、六个壁纸相关文件校验均一致。
  保留原有 ColorOS 主题和关闭的 Monet 图标开关。没有主动断开壁纸服务或覆盖测试
  已挂载图标高光刷新。未测试 Pad 或 1029 新增的迁移服务。
