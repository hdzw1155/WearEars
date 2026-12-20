# WearEars 下一代底层架构与交接

## 2026-12-20 · v0.5.1 正式发布

正式发布 `v0.5.1`（`VERSION_NAME = 0.5.1`、`VERSION_CODE = 24`）。Android 成品已使用与 `v0.5.0` 相同的签名密钥库（`../tws-control-for-wear/keystore/debug.keystore`，证书 SHA-256 `f6278b0ec001000e9cafac41ea17687e7186fbe3c0ce5662277d767e1dbb71e3`）重新编译并通过全套 `py -X utf8 build.py verify` 与 `py -X utf8 build.py apk --drivers none` 校验，`v0.5.0` 老用户可直接保留数据覆盖升级。Windows 成品沿用与最新源码字节一致且已通过 862 项桌面检查的单文件包。

| 正式发布附件 | 字节数 | SHA-256 |
| --- | ---: | --- |
| `build/release/WearEars-0.5.1.apk` | `990585` | `9679d19a4aa9409948b05e6387ee9d66eb8461a0b710217287e64865cddee958` |
| `build/release/WearEars-0.5.1-Windows.exe` | `23719936` | `94bb9147220ea3b753b81687244b34d684d224e6a5f6c5c4237b7492a2c47b15` |

## 2026-12-12 · 0.5.1（华为智能眼镜实验兼容与交接）

产品版本保持 `0.5.1`，`build.py` 中 Android 内部 `VERSION_CODE` 由 `23` 递增至 `24`（同签名覆盖升级）。本轮改动**仅留在本地，未提交 Git、未推送远端，也未发布 GitHub 预发布版本**（Git `HEAD` 仍为 `7b16109`）。

### 本轮新增改动

1. **华为智能眼镜实验适配（`VERIF_UNTESTED`，零臆造协议字节）**：
   - `drivers/huawei/src/com/hdz/wearcontrol/huawei/HuaweiProtocol.java`：新增 `isEyewear(String)`（匹配 `eyewear` 与 `智能眼镜` 并排除荣耀）及 `supportsAnc(String)`（智能眼镜返回 `false`），并将 `isEyewear` 纳入 `supportsMultipoint(String)` 白名单以便尝试 `2B 2F / 2B 2E` 双设备探测。
   - `drivers/huawei/src/com/hdz/wearcontrol/huawei/HuaweiSppClient.java`：`Module.matches()` 补入 `eyewear ii`（补充覆盖联名二代常见的 `EYEWEAR II` 蓝牙名，连同既有 `huawei` / `华为` 规则覆盖 `HUAWEI Eyewear`、`HUAWEI Eyewear 2`、`华为智能眼镜`）。当 `!supportsAnc(connectedName)` 时，`potentialCaps()` 不声明 `CAP_NOISE`（界面自动隐藏降噪卡、手机短连不再等待 `mode >= 0`），`opened()`、`queryInitialFeatures()`、`queryNoise()`、`changeNoise()` 与 `queryFeature()` 跳过 `2B 2A` 降噪与 `2B B4` 抗风噪/空间音频探测，`parseAncState()`/`parseAncPush()` 忽略降噪状态（仍保留 `2B 03` TLV 8/9 实时佩戴解析）；仅保留电量（`01 08` 兼容 `TLV 01` 单电与 `TLV 02` 左右镜腿无盒）、固件（`01 07`）、佩戴（`2B 11` / `2B 25`）、低延迟（`2B 6C`）与双设备（`2B 2F`）按实际回包确认。若特定型号不走 `5A` SPP，Android 端通过 `ConnectionOwner` 自动回落 `StandardClient`。
2. **回归测试与文档同步**：
   - `tests/HuaweiExtChecks.java`（总计 135 项）与 `tests/DriverIdentificationChecks.java`（总计 40 项）新增华为智能眼镜识别、无降噪屏蔽、单电/双镜腿电量与佩戴/双设备用例。
   - `README.md` 同步更新 `versionCode 24` 与华为智能眼镜实验边界说明。
   - 独立草稿目录 `docs/smart-glasses-reference/` 保持未接入状态，供后续若要做独立眼镜UI/AR HUD宿主模式时参考。

### 本地验收与最新产物清单

- `py -X utf8 build.py verify` 全量通过（exit 0）：含 `52 core checks`、`430 audit regression checks`、`135 Huawei extension checks`、`40 driver identification checks`、`89075 protocol robustness checks`、`480029 spatial DSP checks`、`362 ZH/EN string parity checks` 与全套 Android 平台回归，`v1+v2+v3` 签名与 `zipalign -c 4` 校验通过。
- `py -X utf8 desktop/build_desktop.py verify` 全量通过（exit 0）：Win32 蓝牙桥 `check`/`list` 冒烟通过，95 份桌面及驱动源码编入 `WearEars-Desktop.jar` 并通过 `862 desktop checks`，`jpackage` 与 `iexpress` 单文件打包完成。

| 产物（相对仓库根目录） | SHA-256 | 说明 |
| --- | --- | --- |
| `build/WearEars.apk` | `f89dc3e51463ace0d458d516d927d5c62950180cc627c89d08cb74622372b98d` | `0.5.1` / `versionCode 24` 最新全量签名包 |
| `build/desktop/WearEars-Windows.exe` | `94bb9147220ea3b753b81687244b34d684d224e6a5f6c5c4237b7492a2c47b15` | 22.6 MB Windows 单文件桌面版 |
| `build/desktop/WearEars-Desktop.jar` | `bf110484e4754ff8129171bed04133b2db25d7bf8e9e81b93208e40c6f60ed60` | 桌面核心 JAR（含最新华为智能眼镜兼容） |
| `build/desktop/WearEarsBtBridge.exe` | `a1621a4eda5a3d18b7249489b2dde819cc59db397b914c5ea6d96ab757cd019f` | Win32 原生蓝牙 RFCOMM 桥 |

### 下一棒注意事项与待实机验收项

1. **桌面端运行与文件占用排查**：工作区目录带沙盒低完整性标记，且火绒会对新打包的未签名自解压 EXE 进行拦截；本机实测同时发现后台曾残留旧进程 `build/release/WearEars-0.5.0-Windows.exe` 占用单实例锁。人工/下一位助手试跑桌面版前，建议先结束所有残留 `WearEars*.exe`，再将 `build/desktop/WearEars-Windows.exe` 放到普通目录（并放行火绒提示）双击运行，或使用正常完整性环境以 `javaw.exe -Dfile.encoding=UTF-8 -jar` 启动 `WearEars-Desktop.jar`。
2. **华为智能眼镜真机验收**：尚未在真实华为智能眼镜（`HUAWEI Eyewear` / `Eyewear 2` / `EYEWEAR II`）上验收。重点核对：是否走 SPP 信道 1/16 还是回落标准蓝牙、电量走 `TLV 01` 单电还是 `TLV 02` 左右镜腿、以及左右镜腿双电在无盒时四套皮肤的显示观感（目前盒槽位显示 `--`）。可请用户导出「开发者选项 → 一键脱敏诊断报告」再决定是否需要独立眼镜UI或补充协议字节。
3. **版本发布与仓库收尾**：`0.5.1` 全部改动（含前期 9 个新增品牌驱动、Android 17 修复、Watch7 至上磁贴与本轮智能眼镜适配）目前均未 `git commit`。若后续决定挂 `0.5.1` 预发布，请使用 Pre-release 标记以免覆盖 `0.5.0` 的 Latest 展示，且严禁对已有下载量的历史 Tag 使用 `--clobber` 覆盖同名附件；官网仓库 `../wearears-website` 当前停在 `gemini-refinement` 分支（`146ea88`）。

## 2026-12-03 · 0.5.1

产品版本为 0.5.1。Android 17 修复包的内部版本码为 22，可同签名覆盖 0.5.1 的首个构建（版本码 21）。两个平台共用 `build.py` 中的版本名。[品牌、型号和功能矩阵](../README.md) · [协议与抓包归属](../NOTICE)

- 新驱动位于 `drivers/qcy`、`drivers/jbl`、`drivers/nothing`、`drivers/earfun`、`drivers/tozo`、`drivers/soundcore`、`drivers/bose` 和 `drivers/soundpeats`。三星扩至八种设备。Android 装配表在 `drivers/modules.json`，Windows 注册在 `DesktopCoreBridge`。
- QCY 依靠已配对音频设备地址与厂商广播配对，获得控制端后通过 GATT 通信。TOZO 直连音频设备的 GATT 服务。Windows 目前可通过 Android 主机遥控这两个品牌的基础模式。
- Android 标准蓝牙还支持设备已公布的 Fast Pair 消息服务。完整分耳电量会替换旧快照，服务失效或超时则恢复系统或标准电池服务。
- 所有新增型号的硬件切换、真实听感与长时间稳定性仍待本项目实机验收。公开设备录包、字段测试和本地手机安装验证各自记录。

### 0.5.1 交付核验

| 成品 | SHA-256 |
| --- | --- |
| `build/WearEars-0.5.1-supreme-tile.apk`（Android 23 号构建） | `959e7c735814b5f6a64fb02b2181424506379bf04cdb3cb93ec348467b70ed63` |
| `build/desktop/WearEars-0.5.1-Windows-ui2.exe` | `90d2286f9766b19b17811d58047f4d9622c4d888afb958f485b0dff96257cde0` |
| `build/WearEars-0.5.1-android17-fix1.apk` | `2dd0165e8551f8d8c63e16b7e863ae5e0e29dee3ad3e691137a4180ed7ce714b` |
| `build/WearEars-0.5.1.apk` | `f709db170e55f833d0eafdf6807f9f82ead19f874b847a48d02f093f1ad4e997` |
| `build/desktop/WearEars-0.5.1-Windows.exe` | `db6cc86c3997779ee7229c1c21132b4a44e0ee291a7f60a53d62ea4827efc263` |

- 12 月 4 日 Windows 版通过 862 项桌面检查。启动实际面板后验证紧凑与宽屏、选设备、中英文、换肤及试听页。连接 vivo TWS Air3 Pro 后收到左右耳电量，首页保持原滚动位置。单文件 EXE 中的 JAR 与实测 JAR 字节一致。
- 新「至上」磁贴通过 Android 全量构建及官方 Wear Tiles 渲染器的 360～432 像素圆屏验证，覆盖断开、连接、单电池、长英文名和点击区域。12 月 5 日已在 Galaxy Watch7 上从 22 号同签名覆盖到 23 号，安装后 APK 哈希与上表一致，首页 Activity 冷启动耗时 399 ms。磁贴在表盘上的显示单独验收。

- Android 全量构建与协议回归、v1/v2/v3 签名和对齐校验通过，零品牌裁剪可构建。QCY 专项 182 项，另有 Android 11/12 权限、真实连接代码的广播配对、GATT 移交和协商单包长度回归。Windows 单文件打包、蓝牙桥枚举与 849 项桌面检查通过。
- vivo V2307A 已同签名覆盖安装。手机报告版本 0.5.1 / 21，首次安装时间保留，已安装 APK 哈希与表中一致。主界面已在手机上启动并取得画面。USB 断开前没有在这个版本重做手机的 WAV 试听与头追按钮点验。

### 2026-12-04 · Android 17 手机端修复

- vivo V2307A 的系统蓝牙实测中，仅 Galaxy Watch7 保持 HFP 通话连接时，较早的应用构建仍显示“已连接、总电量 --”。自动选机现在排除系统设备类型为腕表的候选，并清理同地址的旧自动选择快照。
- 最终包已同签名覆盖到这台 API 37 手机上。安装后的 APK 与上表 SHA-256 一致；在同一块 Watch7 的 HFP 仍为 Connected 时，WearEars 首页已显示“没找到耳机”。
- 系统蓝牙服务响应不齐时，中途到达的电量只保存在本次连接，按已配对地址核对实际媒体输出。离线测试覆盖 A2DP、HFP、LE Audio、PIN 手选和通话手表。按需短连接等待首批读回，无数据时尝试同一设备的标准状态。
- 官方 API 37 模拟器已验证从版本码 21 覆盖升级、附近设备授权、无耳机首页以及通过系统文件选择器播放 WAV。真实耳机的电量、降噪和其他写入仍须连接对应型号后验证。

## 早期本地构建记录 · 0.6.0-preview1

当时构建的新增设备、使用入口和验证范围现汇总至[项目首页](../README.md)。三星协议位于 `drivers/samsung`。通用电量与私有握手回退分别由 `StandardBatteryRead` 和 `ConnectionOwner` 处理。本机 EQ 的会话归属在 `WearEarsSpatialEffect`，设备频段映射在 `LocalEqCurve`。空间实验室用 `PcmWaveSource` 读本地 PCM，用 `ImageSourceRoom` 渲染四壁早期反射，用 `LabHeadTracker` 订阅前台头部姿态。以下 Wave 记录保留原日期和版本。

- 本次 APK 位于 `build/WearEars-0.6.0-preview1.apk`，SHA-256 为 `ae5a868cd4e9aac3b8a0f90f6cccbf03cd1ce8ca9714dc34c53bd588894783c4`。vivo V2307A 从 0.5.0 同签名覆盖升级，已核对最终安装包哈希。
- 手机验证覆盖 EQ 页面、头追不可用状态和系统选择器返回 44.1 kHz 双声道 WAV 后启动 AudioTrack。播放时系统静音。真实耳机的头追延迟、空间音色、标准电池读取、三星硬件写入及手机原生 EQ 五段增益回读仍待验收。
- 完整 Android 构建通过全部回归及 v1/v2/v3 签名和对齐校验，零品牌裁剪 APK 亦可构建。Windows 通过 800 项检查及本机蓝牙桥枚举验证，单文件位于 `build/desktop/WearEars-0.6.0-preview1-Windows.exe`。

**更新日期：2026-11-24（Wave 1–5 架构演进）。** 当前仍处于 `0.5.0-dev`（versionCode 16）开发基线，在既有九品牌底层连接与磁贴底座之上，已完成：
1. **Wave 1**：`VolumeGuard.observe()` 外部降音撤销高音授权、`DeviceState` 空地址归一及既有驱动审计修复；
2. **Wave 2**：通用特性引擎（`FeatureId`/`FeatureDescriptor`/`FeatureTransactions`）、三层安全门禁（`SafetyGates`）、渐进披露面板与 Android 手机竖屏适配（`DeviceForm`、480dp 列宽、系统滚动条、至上底部切页条、226 项中英文对等）；
3. **Wave 3**：HMOV 四大品牌（vivo/iQOO、华为/荣耀、小米/Redmi、OPPO/一加/realme）深度协议扩展与运行时能力/黑名单门控；
4. **Wave 4**：手表/手机单端本地空间音频三层架构（Layer 1 本机 DSP、Layer 2 纯 Java 360° 双耳 HRTF 实验室、Layer 3 防双重空间化仲裁）；
5. **Wave 5**：剩余五品牌（NiceHCK/Edifier/Sony/Technics/RoseLink）高回报扩展与文档/工作区同步。

按故障查文件请直接翻 [文件导航与改动指南](FILE_MAP.md)。

## 分层架构与职责边界

| 层与执行位置 | 主要文件 | 维护边界与设计理由 |
| --- | --- | --- |
| 领域规则与纯 DSP（纯 JVM） | [Selection](../core/src/com/hdz/wearcontrol/Selection.java)、[DeviceState](../core/src/com/hdz/wearcontrol/DeviceState.java)、[Transactions](../core/src/com/hdz/wearcontrol/Transactions.java)、[FeatureTransactions](../core/src/com/hdz/wearcontrol/FeatureTransactions.java)、[VolumeGuard](../core/src/com/hdz/wearcontrol/VolumeGuard.java)、[WearEarsBinauralKernel](../core/src/com/hdz/wearcontrol/WearEarsBinauralKernel.java) | 选机、真实状态、主降噪事务、按特性隔离的扩展事务、音量护栏与 48 kHz 零 GC 双耳 HRTF 算法均无 Android 依赖，可在 JVM 上以确定性时钟与信号测试。 |
| 协调与连接（主线程） | [ControlHub](../app/src/com/hdz/wearcontrol/ControlHub.java)、[ConnectionOwner](../app/src/com/hdz/wearcontrol/ConnectionOwner.java)、[SessionReports](../app/src/com/hdz/wearcontrol/SessionReports.java) | 统一服务主界面与磁贴；连接层管理代次、40s 握手总预算与 3/6/12s 重试；事务层独立负责超时（主降噪 12s、扩展特性 7s、查找耳机 4s）与回读。 |
| 驱动装配与品牌协议（独立会话线程） | [modules.json](../drivers/modules.json)、[DriverRegistry](../app/src/com/hdz/wearcontrol/DriverRegistry.java)、[WireDriver](../core/src/com/hdz/wearcontrol/WireDriver.java)、[WireSession](../app/src/com/hdz/wearcontrol/WireSession.java)、[drivers](../drivers) | 编译期生成 `InstalledDrivers.java`；每条连接独占驱动实例与串行线程；各品牌按探测回包动态 `confirmFeature()`，未通过型号/位图/固件门控的特性绝不暴露写入入口，危险操作码在协议编码层硬拦截。 |
| RFCOMM / GATT 与标准蓝牙 | [RfcommLink](../core/src/com/hdz/wearcontrol/RfcommLink.java)、[AndroidSockets](../app/src/com/hdz/wearcontrol/AndroidSockets.java)、[GattLink](../app/src/com/hdz/wearcontrol/GattLink.java)、[GattPump](../core/src/com/hdz/wearcontrol/GattPump.java)、[StandardClient](../app/src/com/hdz/wearcontrol/StandardClient.java) | RFCOMM 保持 4s 单候选超时、8×512B 有界读缓冲与 32 项写队列；GATT 先确认 CCCD 再 20B 串行分片；未知品牌零私有特征，走系统 Profile + 电量广播。 |
| 本机单端空间音频与实验室 | [WearEarsSpatialEffect](../app/src/com/hdz/wearcontrol/WearEarsSpatialEffect.java)、[SystemSpatializer](../app/src/com/hdz/wearcontrol/SystemSpatializer.java)、[SpatialLabActivity](../app/src/com/hdz/wearcontrol/SpatialLabActivity.java)、[SpatialLabDialView](../app/src/com/hdz/wearcontrol/SpatialLabDialView.java) | **边界清晰**：本机单端 DSP 仅处理运行 WearEars 这台手表或手机本机输出的媒体流（无法拦截另一台手机的音频）。Layer 1 优先绑定播放器 `sessionId > 0`（仅在此路径挂 `EnvironmentalReverb`），无播放 45s 自动释放；ROM 拒控时降级 `UNSUPPORTED`。Layer 3 监听耳机硬件空间音频与 OS `Spatializer`，任一激活即旁路本机 DSP。Layer 2 实验室以 `SPATIALIZATION_BEHAVIOR_NEVER` 独占试听，超 70% 音量自动 `-12 dBFS` 限幅并在 `onPause` 立即停播释放。 |
| 界面、双端适配、安全门禁与磁贴 | [MainActivity](../app/src/com/hdz/wearcontrol/MainActivity.java)、[SettingsActivity](../app/src/com/hdz/wearcontrol/SettingsActivity.java)、[DeviceForm](../app/src/com/hdz/wearcontrol/DeviceForm.java)、[SafetyGates](../app/src/com/hdz/wearcontrol/SafetyGates.java)、[DeviceFeaturesPanel](../app/src/com/hdz/wearcontrol/DeviceFeaturesPanel.java)、[EffectsPanel](../app/src/com/hdz/wearcontrol/EffectsPanel.java)、[NoisePanel](../app/src/com/hdz/wearcontrol/NoisePanel.java)、[VolumePanel](../app/src/com/hdz/wearcontrol/VolumePanel.java)、[TwsTileService](../app/src/com/hdz/wearcontrol/TwsTileService.java) | 自动识别手表圆屏与手机竖屏；Neo 与至上风格均支持动态特性展开与诚实的能力局限说明卡；查找耳机强制执行三层佩戴保护（在耳硬拦截 -> 听觉确认 -> 响铃一键停止+30s 自动停+实时入耳急停）；实验性特性带 `[实验]` 标记与首次弹窗确认。 |

### 维护时必须保留的关键不变量

- **时间与缓冲**：连接总预算 40s，RFCOMM 单候选 4s，前台重试 3/6/12s；主降噪事务 12s，通用特性 7s（1s 延迟回读），查找耳机写出确认 4s、最长响铃 30s；本机 DSP 静音 45s 自动释放。
- **跨车道联动**：切换主降噪模式自动取消在途的 `ANC_LEVEL`/`TRANS_MODE`；关闭硬件空间音频自动取消在途的 `SPATIAL_SCENE`/`HEAD_TRACKING`；开启本机单端空间音频时若硬件空间音频正开启，会自动请求关闭后者。
- **协议安全红线**（详表见 [FILE_MAP.md](FILE_MAP.md)）：
  - 小米禁发 `0x03/0x06/0x0B/0xC1-C4/0xD0-D3/0xE1-E7` 与 Config ID `52,75,77,86,119,127,0xEEEE`，保留 `0x02`/`0xF3` 顺序，不写抗风噪；
  - 华为 HONOR 永不发 `2B 2E/2F`，全系禁发 `2B 33`；
  - OPPO 禁发 `0x0F00/0xEF01-EF09/0x0405/0x040B`，`0x0404` 后必回读 `0x010C`，抗风噪仅在 `0x810D` 确认后开放；
  - vivo 禁发 `0x014D/0x014A/0x014C` 与 `0x0220`；
  - Technics 严禁探测未知 Airoha RACE ID；Edifier 初始握手仅限 `D0/F2/CC/C1` 且禁发 `0x49`；NiceHCK 禁发 `0x0204`；RoseLink 禁发 `32`/`2B`；Sony 禁发 `3C .. 02`。
  - 反相布尔牢记：小米佩戴检测（`0x0A`/`0x06`）、Sony V2 免摘（`F8 0C`）/摘下暂停（`F8 01`）、RoseLink 入耳检测（`08`）均为 `0x00=ON, 0x01=OFF`。

## 离线验证记录与尚待真机验收

在仓库根目录运行 `py -X utf8 build.py verify` 可执行全套 JVM 回归、平台测试与 APK 签名对齐验证。

### Wave 1–4 已落盘离线回归基线

| 检查套件 | 已验通过数 | 覆盖重点 |
| --- | ---: | --- |
| [CoreChecks](../tests/CoreChecks.java) | 41 | 选机、主事务竞争、部分回包、免责版本、风格迁移、GATT 分片节奏 |
| [AuditRegressionChecks](../tests/AuditRegressionChecks.java) | 413 | `VolumeGuard.observe()` 外部降音撤销高音授权（全档位 2..100）、`DeviceState` 空地址归一 |
| [FeatureEngineChecks](../tests/FeatureEngineChecks.java) | 67 | 通用特性注册/写入/父子取消、查找耳机 30s 自动停与入耳/断链急停 |
| [ProtocolChecks](../tests/ProtocolChecks.java) | 713 | 既有九品牌协议向量、异常字节与基础交互规则 |
| [RfcommChecks](../tests/RfcommChecks.java) | 17 | RFCOMM 回退、可取消阻塞连接、慢写与有界读 |
| [Wave1DriverFixChecks](../tests/Wave1DriverFixChecks.java) | 139 | Wave 1 各品牌驱动边界与稳定性修复 |
| [WireChecks](../tests/WireChecks.java) | 168 | 真实品牌驱动接入测试端口的握手、写出、回读与失败路径 |
| [VivoExtChecks](../tests/VivoExtChecks.java) | 284 | vivo/iQOO 扩展探测、佩戴/低延迟/查找/固件/双设备只读/EQ 与空间音频门控 |
| [HuaweiExtChecks](../tests/HuaweiExtChecks.java) | 68 | 华为/荣耀机型归一、HONOR 隔离、ANC 表位切换、抗风噪/空间/低延迟/佩戴/EQ |
| [XiaomiExtChecks](../tests/XiaomiExtChecks.java) | 200 | 小米/Redmi 禁发拦截、VID:PID 能力表、反相佩戴、自适应、查找耳机急停与空间音频 |
| [OppoExtChecks](../tests/OppoExtChecks.java) | 904 | OPPO/一加/realme 握手零成本发现、PID/位图门控、`0x0404` 回读与禁发拦截 |
| [SpatialDspChecks](../tests/SpatialDspChecks.java) | 480,029 | 双耳 HRTF ITD/ILD/耳廓/FDN 数学特性、10s 扫频零 NaN 与峰值安全限幅 |
| [platform_checks.py](../tests/platform_checks.py)（含 [PlatformChecks](../tests/platform/com/hdz/wearcontrol/PlatformChecks.java) & [StandardRefreshChecks](../tests/platform/com/hdz/wearcontrol/StandardRefreshChecks.java)） | 226 + 89 + 23 | 226 项 ZH/EN 字符串对等、Android GATT/CCCD/免责/磁贴账本、标准蓝牙 Profile 刷新 |
| Wave 5 其余五品牌扩展（`tests/OtherBrandsExtChecks.java`） | 随 Wave 5 合入后由 `build.py verify` 自动运行 | NiceHCK 固件 `>=4.08` 门控、Edifier 深度/风噪/低延迟、Sony V2 反相与能力探测、Technics 强度保留、RoseLink V2 项 |

Wave 4 结束时的全量签名包 `build/WearEars.apk` 已通过 `aapt2`、`javac --release 11`、`D8`、`zipalign -c 4` 与 `apksigner verify`；Wave 5 代码合入后须重跑 `py -X utf8 build.py verify` 与 `py -X utf8 build.py apk --drivers none` 并记录最新 SHA-256。

### 尚待真机实测验收清单

当前尚无本版开发 APK 在真实 Watch7、Android 手机或各品牌耳机上的实机运行记录。真机验收请分别记录设备型号、系统版本、耳机固件、APK 哈希、入口表现与实听反馈：

| 验收项 | 操作与通过标准 | 出问题先看 |
| --- | --- | --- |
| 1. 门禁、升级与双端布局 | Watch7 与手机冷启动：未同意前磁贴/旧快捷入口只引导确认；同签名 code 15→16 升级后旧磁贴点击失效。核对手机端 480dp 居中、系统滚动条、设置日夜状态栏及至上底部切页条。 | AppPrefs、TileLedger、DeviceForm、MainActivity、SettingsActivity |
| 2. 音量与查找耳机安全 | 用系统音量键在 >70% 与 <70% 间切换，确认降至 70% 以下后高音量授权自动撤销。连接支持佩戴状态的耳机，验证入耳时查找耳机被拦截、摘下后需确认、响铃时放回耳中立刻停响。 | VolumeGuard、VolumePanel、SafetyGates、FeatureTransactions |
| 3. HMOV 与五品牌协议 | 优先在有历史基线的 Air3 Pro / FreeBuds 6i / Redmi Buds 6 / Enco Air5 Pro / Free4 / OriG in 上核对基础控制无回退，再逐项勾选扩展特性（降噪档位、通透、低延迟、佩戴、固件等），确认实测行为与标记一致。实验品牌先摘耳低音量验证。 | 对应品牌 Protocol / Client、WireSession |
| 4. 本机单端空间音频与仲裁 | 在手表或手机本机播放音乐，开启本机单端空间音频并切换 4 场景；核对停播 45s 后自动释放；开启硬件空间音频或系统 OS 空间音频时确认状态变为旁路且无叠音；在无音效支持 ROM 上确认平滑降级 `UNSUPPORTED`。 | WearEarsSpatialEffect、SystemSpatializer、EffectsPanel |
| 5. 360° 双耳 HRTF 实验室 | 分别在 Watch7（表冠 15° 刻度）与手机（触屏拖拽）试听 360° 声像移动、头宽与耳廓调参；把媒体音量拉高至 >70% 验证 `-12 dBFS` 限幅与横幅；按 Home / 锁屏验证声音立即停止且无音频焦点残留。 | SpatialLabActivity、SpatialLabDialView、WearEarsBinauralKernel |

## 留给下一位维护者的修改顺序

先从真机现象或离线失败用例出发，在 [FILE_MAP.md](FILE_MAP.md) 定位规则归属层，在同层 `*Checks.java` 补上可重现输入与断言后再改实现。改协议必保历史黄金帧与禁发黑名单；改空间 DSP 必保无 NaN/峰值上限与防重仲裁；改 UI 须同步检查中英文 226+ 键对等以及手表/手机双端布局。收尾前运行 `py -X utf8 build.py verify` 与 `py -X utf8 build.py apk --drivers none`。
