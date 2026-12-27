# WearEars 🎧⌚

> 原项目名`tws-control-for-wear`，现已重构并更名为**WearEars**。

[![Release](https://img.shields.io/github/v/release/hdzw1155/WearEars)](https://github.com/hdzw1155/WearEars/releases)
[![License](https://img.shields.io/github/license/hdzw1155/WearEars)](https://github.com/hdzw1155/WearEars/blob/main/LICENSE)
![Platform](https://img.shields.io/badge/platform-Wear%20OS%203%2B%20%7C%20Android%2011%2B%20%7C%20HUD%20%7C%20TV%20%7C%20Windows-3DDC84)
![Version](https://img.shields.io/badge/version-0.5.1-blue)
![Data collection](https://img.shields.io/badge/data_collection-none-success)

在**Wear OS 3+手表、Android 11+手机、智能眼镜/XR头显、Android TV与Windows 10/11电脑**上跨品牌查看TWS蓝牙耳机电量、切换降噪与音效的开源工具（Android应用ID为`com.hdz.wearcontrol`，版本`0.5.1`，versionCode 24，最低API 30、目标API 34）。所有通信仅走本地蓝牙与私有局域网，不依赖云端，不收集或上传数据。

> ⚠️ **风险提示**：本项目部分品牌协议来自社区逆向资料，并包含大量AI辅助编写的代码。私有蓝牙指令未经原厂授权，切换实验性功能或响铃寻机时存在突发爆音、音量突变、固件异常甚至损坏设备的风险。**首次试用新机型或点击标有「实验」的功能前，请务必摘下耳机并调低系统音量。**

---

## 0.5.5-exp-A 实验预览版

当前实验版Android版本为`0.5.5-exp-A`（versionCode 27），公开正式版仍以`0.5.1`为准。

- **全新“海洋”为题材的主题（默认启用）**：覆盖手机与Wear OS手表双端的主界面、设置页、本机均衡器、空间试听、开发者设置与蓝牙连接弹窗；设置页顶部提供「传统」与「海洋」两个入口，四套传统皮肤均完整保留可随时切回。
  - **四种材质灵感**：偏光灵感来自于光学，声浪来自于音学，蔚蓝来自大海，透镜来自手表背面的菲涅尔透镜。
  - **三种外观与帧率适配**：提供自动、浅海、深海与下潜外观，手机端默认自适应60帧，滑动期间零主线程CPU模糊并启用卡片外壳缓存，手表端保持省电稳帧。
- **安卓2×2桌面小组件与手机手表电量互报**：单屏聚合手表电量、耳机电量、聆听模式循环切换与自适应第四格，耳机在仓充电且已知盒电时显示充电盒电量，出仓自动切换为手机电量。零常驻后台服务、零定时轮询，通过系统蓝牙广播、系统缓存兜底、标准GATT、4秒短窗无连接BLE信标与局域网本地Mesh按需互报；架构细则见[安卓桌面磁贴技术方案](docs/安卓桌面磁贴技术方案.md)。
- **Wear OS手表端增强**：手表磁贴同步升级四种“海洋”光学材质；手表主页新增事件驱动的手机电量胶囊，30分钟未更新自动隐藏。
- **蓝牙连接弹窗、快捷磁贴与安全修复**：手机端可在「设置 → 耳机连接弹窗」预览并按需开启悬浮连接卡片（约6.5秒自动收起，锁屏不显示）；系统下拉快捷磁贴补齐授权校验与单电池回退；修复佩戴状态回退、手表冷启崩溃与空间试听传感器广播泄漏，恢复「查找耳机」入口并保留入耳禁响、二次确认与30秒强制停响三层护栏；设置页底部新增「彩蛋」入口，收录开发期保留的良性视觉与听觉Bug（如「过曝」），进入与开启前均需明确二次确认。
- **Windows与跨端基础**：Windows自动连接和重连会跳过仅能使用BLE控制的型号，QCY、TOZO仍可通过手机或手表协同控制；各端共用驱动清单与30秒停响计时。

## 0.5.1 新增品牌与功能

Android / Wear OS 与 Windows 共用 18 套品牌驱动。Android / Wear OS 可直连以下所有型号。Windows 可直连表中使用经典蓝牙的型号，QCY 和 TOZO 的低功耗蓝牙控制需要由手机或手表连接。以下新增项目均为实验适配，依据社区设备报文与公开实现离线核对。

| 品牌 | 已接入型号或型号族 | 可以做什么 |
| --- | --- | --- |
| **QCY** | **H3、MeloBuds N65** | 三态切换、固件与当前耳机 EQ。H3 显示整机电量和游戏模式状态，可恢复已记录的原厂十段默认曲线。N65 单独显示左右耳和盒电量，可切换游戏低延迟及 11 种原厂硬件 EQ。EQ 仅在蓝牙协商的单包容量足够时开放相应写入，操作后逐段核对耳机读回的曲线。写控对应已记录固件 H3 0.9.1.2、N65 2.0.13。 |
| **JBL** | Tour Pro 3 | 降噪、关闭、环境感知与 TalkThru 人声通透。耳机回报后可调降噪和环境感知强度（各 1–7 级），读取佩戴及耳机空间音频开关状态。 |
| **Nothing / CMF** | Nothing Ear (1)、(2)、(3)、(stick)、(open)、(a)、Ear（2024）、Headphone (1)；CMF Buds、Buds Pro、Pro 2、Buds 2、2 Plus、2a、Headphone Pro、Neckband Pro | 16 款按回包提供电量和低延迟。14 款支持三态，Ear (stick) 与 Ear (open) 无此入口。15 款有耳机 EQ 预设；Ear (a)、CMF Buds 2、CMF Headphone Pro 还可选四档降噪。 |
| **EarFun** | Air Pro 4 | 三态、左右耳和盒电量、固件。切换后会等耳机完成处理，再用读回状态更新界面。 |
| **TOZO** | NC9 Pro | 左右耳电量，关闭、普通降噪、通透、抗风噪、休闲、自适应六种模式。该型号的盒电量需要另一条连接，本版显示未知。 |
| **声阔 Soundcore** | Q20i、Life Q30、Life Q35、Space One、Space One Pro、Space 2、Space Q45、Space A40、Liberty 4 NC、Liberty 5、P40i、P30i / R50i NC、P20i / P25i / R50i、P31i / R60i NC | 14 个型号族中，12 族可切换三态、13 族可读电量。Space 2 当前提供三态；P20i 与 P31i 两族提供电量。Q30/Q35 另有 22 个耳机 EQ 预设和三种降噪场景。 |
| **Bose** | QC35、QC35 II、QC45、QuietComfort Headphones / SC、NC700、初代 QuietComfort Earbuds、二代 QuietComfort Ultra Headphones、二代 QuietComfort Ultra Earbuds、Ultra Open Earbuds | 按产品编号确认功能。QC35 系列有降噪与关闭，QC45 等有消噪与通透。NC700 有 0–10 级强度，二代 Ultra Earbuds 可读取分耳及盒电量。Ultra Open 只显示已回报的状态。 |
| **SoundPEATS** | H3 | 三态、按耳机返回的降噪场景、左右耳和盒电量、游戏与多点状态。在已记录固件上可写入 100 Hz 单段硬件曲线，选择 0 或 +6 dB，旧曲线无法读回。 |
| **三星** | Galaxy Buds、Buds+、Buds Live、Buds Pro、Buds2、Buds2 Pro、Buds FE、Buds4 Pro | 八款都有左右耳电量、佩戴和六档耳机 EQ。初代没有盒电量。Pro、Buds2、Buds2 Pro、FE、Buds4 Pro 有三态；Pro 和 FE 有两级降噪强度。 |

QCY 先在系统蓝牙里连接音频，再打开 WearEars。Android 11 按系统提示允许扫描所需的位置权限；Android 12 及以上允许“附近设备”。应用用厂商广播里的产品标识与已配对耳机地址匹配控制端。[H3 设备记录](https://github.com/tsnery/h3-control/blob/783baf5e03f68cac3f000f1100ce295dc3f4fdab/docs/protocol/qcy-h3-rcsp.md) · [N65 设备记录](https://github.com/MatheusFerreiraS/OpenQCY-Desktop-n65/blob/e32e4be9de6599b5a935b69ac0a03c8215f95c50/docs/n65-protocol-research.md)

### 通用耳机、本机调音与空间试听

| 想试的功能 | 从哪里进入 | 生效范围 |
| --- | --- | --- |
| 通用耳机电量 | Android 或手表在系统蓝牙连接耳机后打开应用，点电量区刷新 | 耳机声明 Fast Pair 消息服务并发送三段电量时，显示左右耳和盒电量。其他耳机使用系统上报或标准电池服务。 |
| 本机五段 EQ［实验］ | 设置 → 本机均衡器，选择音频试听 | 手机或手表本机播放，60 Hz 至 14 kHz，各段 ±6 dB，可保存、恢复平直。提升频段时自动预留余量。外部播放器需共享有效音频会话，生效状态显示在页面上。 |
| 空间试听与头追［实验］ | 360° 空间实验室 → 开始试听或选择 WAV 文件 | 16 位 PCM WAV，单声道或双声道，44.1/48 kHz。直达声与四壁反射随相对方位变化。Android 13+ 开放单个头追传感器且收到有效样本时，可校准正前方并随转头试听。 |

Sony 新增 WH-1000XM2、WH-ULT900N、WF-SP800N、WF-C500/C510/C710N 等型号识别。Android 也可用 Sony MDR 或 Edifier 的专属服务标识识别改名设备。具体控制以当前耳机回包为准。[Sony 社区设备记录](https://gadgetbridge.org/gadgets/headphones/sony/)

Fast Pair 分耳电量遵循 [Google 设备信息规范](https://developers.google.com/nearby/fast-pair/specifications/extensions/deviceinformation)。三星协议和样本来自 [GalaxyBudsClient](https://github.com/timschneeb/GalaxyBudsClient/tree/da9da2783f865b97c560e78c5153bc0228c72674)。通用电量遵循 [Bluetooth SIG Battery Service](https://www.bluetooth.com/wp-content/uploads/Files/Specification/HTML/BAS_v1.1/out/en/index-en.html)。多数 Android 设备会限制应用访问头追数据，此时仍可拖动声源试听。[Android 头追传感器](https://developer.android.com/reference/android/hardware/Sensor#TYPE_HEAD_TRACKER)

## 0.5.0大版本更新了什么

从`0.4.x`跨到`0.5.0`，这次算是一次从手表小工具走向多端跨品牌控制器的完整重构。同时，发布前我们前前后后对协议栈、状态机、听觉安全门禁、局域网协同和Android/Windows双端做了**两大轮对抗性审查**，并补齐了数十万项自动化健壮性测试，修掉了一大批关链竞态、通道抢占、音频限幅和边界崩溃隐患，这版的Bug应该会比之前少很多了。

1. **全新Windows 10/11独立单文件桌面版（免装Java，约22.5MB）**
   - 内置精简Java运行环境、全部9大品牌协议驱动与原生Windows蓝牙RFCOMM桥接，下载单个`WearEars-0.5.0-Windows.exe`直接双击就能用，内置单实例互斥唤醒，避免重复启动抢占通道。
   - **系统托盘常驻与实时电量徽章**：常驻任务栏通知区，支持「耳机图标/实时最低耳电量数字徽章」双样式（低电量≤20%变红）、悬停显示左右耳与充电盒电量、低电量一次性气泡提醒（回充≥30%自动复位），左键单击直接从任务栏上方弹出控制卡片，右键带快捷降噪与设置菜单。
   - **1:1复刻Android四套皮肤与完整设置**：同样支持至上主义、新极简、新经典、新液位四套皮肤、中英文热切换、蓝牙自动优选并连接在线耳机、开机自启动、**原生Win32全局快捷键**（`Ctrl+Alt+W/N/A/T/O`随时呼出面板或切降噪，绝不给查找耳机绑热键）、**蓝牙断连阶梯退避自动重连守护**（手动断开即静默抑制），以及360°双耳试听实验室。
2. **多端形态引擎、纯黑光波导双栏HUD与Android快捷设置磁贴**
   - Wear OS 3+手表、Android 11+手机、智能眼镜/XR头显与Android TV共用同一个APK。内置纯Java 11形态判定引擎，自动识别圆表、手机（480dp居中列）与非触屏横屏HUD，也可在设置页手动切换显示形态。
   - **纯黑光波导双栏HUD**：面向智能眼镜、XR与大屏采用`#000000`纯黑底色、0dp直角深炭卡片与高对比聚焦描边，支持镜腿、遥控器与蓝牙智能戒指DPAD导航及快捷键（`1/2/3`切降噪/通透/关、`R/Menu`刷新、`MediaNext/ChannelUp`循环切降噪）。
   - **Android下拉快捷设置磁贴**：下拉通知栏即可看到最近状态，只读本地缓存、零后台蓝牙常连耗电，点按直达主控制页（兼容Android 11-14）。
3. **纯局域网多端本地互联、应用层内网防火墙与独立开发者选项**
   - 同局域网内由一台已连耳机的手机、手表或Windows电脑开启「主机共享」，其余设备切为「从机遥控」，免去多端争抢同一蓝牙RFCOMM通道的冲突（UDP 19846局域网发现+TCP 19845四位动态PIN校验，默认关闭、零云端）。
   - **应用层内网防火墙（Android与Windows共用核心规则）**：支持仅同子网`/24`、私有IP白名单、认证失败限流封禁、独立只读观察模式（与过滤总开关解耦独立生效）、待认证连接容量上限、策略撤销即时踢断与审计日志。
   - 局域网互联、内网防火墙、本机应用联动（Tasker/MacroDroid）以及新增的**一键脱敏诊断报告**（自动剥离MAC、完整IP、PIN与设备昵称，一键复制用于排查新机型兼容问题）统一收纳进「设置→开发者选项」。
4. **同品牌手机「快撤按需短连接」（解决系统服务秒踢断连）**
   - 针对ColorOS/OriginOS/HyperOS/HarmonyOS同品牌手机自带耳机服务优先级更高、1~2秒踢掉第三方RFCOMM导致界面「已连接↔未连接」反复闪跳的问题，手机端默认启用900ms/450ms快撤按需短连接与被踢软吸收：同步完成后主动归还通道保留界面快照，点击控制再自动唤醒，配合12秒稳定存活门禁避免重连耗电风暴（手表端保持常连，异品牌手机可在设置页切回长连接）。
5. **通用特性引擎：9大品牌进阶能力直接上主屏**
   - 在基础三态降噪与电量之外，统一建模了**降噪细分档位（与抗风噪独立槽位共存不互斥）、通透子模式、内置EQ/vivo DeepX、耳机硬件空间音频与头追、游戏低延迟、双设备连接、入耳佩戴检测、查找耳机、固件版本**。
   - 不再把EQ与空间音频藏在深层隐藏入口，按耳机实际回包探测结果直接展示；未全量真机验收项统一标「实验」徽章并配首次操作安全提示。
6. **本机单端空间音频DSP与360°双耳HRTF试听实验室**
   - 明确区分「耳机硬件空间音频」与「本机单端空间音频」，本机单端DSP基于Android `DynamicsProcessing`、会话级`EnvironmentalReverb`与`Virtualizer`，任意蓝牙耳机可用，检测到耳机硬件空间音频或系统`Spatializer`开启时自动旁路防叠加，音乐暂停45秒后自动释放降低耗电。
   - 内置纯Java 11零GC 48kHz双耳声学内核与内置试听音源，手表支持表冠15°刻度旋转，手机与Windows桌面端支持直接拖拽定位。
7. **四套皮肤全端统一与安全/省电底线**
   - **至上主义、新极简、新经典、新液位**四套界面覆盖主屏、设置、空间实验室、弹窗与Windows桌面端，支持中英文切换与日夜适配，修复了Android 11手机`AppScrollView`启动空指针闪退与Neo磁贴电量清零问题。
   - **听觉安全红线**：查找耳机响铃保留入耳佩戴硬拦截、发声前二次确认、30秒自动停响与放回耳中/断连急停，且全链路硬拦截局域网、外部Intent与Windows全局热键远程触发；保留70%音量护栏（进入与离开自动上锁）。
   - **省电治理**：Android端零WakeLock、零常驻前台服务、零后台BLE扫描，切后台即断链停动画，手机端跳过Wear OS磁贴蓝牙广播唤醒。

---

## 📸 界面预览

### 全新“海洋”主题与2×2桌面磁贴（实机截图）

<table>
  <tr>
    <td><img src="docs/ocean-phone-home-dive.jpg" width="220"/><br><div align="center">手机端“海洋”主页（浅海/下潜）</div></td>
    <td><img src="docs/ocean-phone-widget-2x2.jpg" width="220"/><br><div align="center">安卓2×2桌面磁贴（双端电量互报）</div></td>
  </tr>
</table>

<table>
  <tr>
    <td><img src="docs/ocean-watch-battery.jpg" width="180"/><br><div align="center">手表端电量（透镜）</div></td>
    <td><img src="docs/ocean-watch-controls.jpg" width="180"/><br><div align="center">手表端聆听模式与音量</div></td>
    <td><img src="docs/ocean-watch-tools.jpg" width="180"/><br><div align="center">手表端均衡器与空间试听</div></td>
  </tr>
</table>

### 传统皮肤参考（至上、极简、经典、液位）

<table>
  <tr>
    <td><img src="docs/main-classic-v2.jpg" width="200"/><br><div align="center">经典主界面</div></td>
    <td><img src="docs/main-minimal-v2.jpg" width="200"/><br><div align="center">极简主界面</div></td>
    <td><img src="docs/main-liquid-v2.jpg" width="200"/><br><div align="center">液位主界面</div></td>
  </tr>
  <tr>
    <td><img src="docs/tile-classic-v2.jpg" width="200"/><br><div align="center">经典磁贴</div></td>
    <td><img src="docs/tile-liquid-v2.jpg" width="200"/><br><div align="center">液位磁贴</div></td>
    <td><img src="docs/tile-minimal-v2.jpg" width="200"/><br><div align="center">极简磁贴</div></td>
  </tr>
  <tr>
    <td colspan="3" align="center"><img src="docs/settings-v2.jpg" width="200"/><br/><div align="center">传统设置页参考</div></td>
  </tr>
</table>

---

## 📊 品牌支持与验证边界

请区分三类来源：**历史真机验证基线**（实测通过的基础链路与降噪/电量）、**开源资料扩展**（细分档位/抗风噪/EQ/扩展开关，未逐一真机验收前一律视为实验性），以及**标准蓝牙兜底**。

| 耳机品牌 | 传输方式 | 基础控制（降噪/电量） | 扩展特性（按探测开放，多为实验性） | 验证状态 |
| --- | --- | --- | --- | --- |
| **vivo/iQOO** | RFCOMM (GAIA) | 三态降噪/左中右电量 | 降噪档位、DeepX/EQ、空间音频、低延迟、佩戴、查找、固件 | ✅ 历史真机：vivo TWS Air3 Pro（含Windows直连与低延迟回执实测） |
| **华为FreeBuds/荣耀HONOR/华为智能眼镜** | RFCOMM (SPP) | 三态降噪/左中右电量（含充电）；智能眼镜跳过降噪探测、按回包显示单整机或左右镜腿电量 | 降噪档位、抗风噪、通透人声、内置EQ、低延迟、佩戴、空间音频（HONOR隔离不发不兼容帧；`HUAWEI Eyewear / Eyewear 2 / EYEWEAR II / 华为智能眼镜`仅做无降噪实验试探，不支持时回落标准蓝牙） | ✅ 历史真机：FreeBuds 6i、SE 4 ANC、HONOR Earbuds X9；⚠️ 智能眼镜待真机验收 |
| **小米/Redmi Buds** | RFCOMM (RCSP/MMA) | 按型号确认三态/左中右电量 | 降噪档位、自适应、通透、低延迟、双设备、佩戴、查找、空间音频（6 Play/6 Active禁用降噪） | ✅ 历史真机：Redmi Buds 6；其余型号实验性 |
| **OPPO/一加/realme** | RFCOMM (OPOv1) | 三态降噪/左中右电量（含充电） | 降噪档位、抗风噪（经能力回包确认后开放）、EQ、空间音频、低延迟、佩戴、查找 | ✅ 历史真机：Enco Air5 Pro、Enco Free4 |
| **原道NiceHCK** | RFCOMM (SPP) | 三态降噪/左中右电量 | 降噪深度、抗风噪等（按固件版本门控） | ✅ 历史真机：OriG in原道原点 |
| **Sony指定WH/WF** | RFCOMM (MDR V1/V2) | 回包确认三态/整机或分体电量 | 通透/语音聚焦、佩戴检测、多点等（按V2能力探测） | ✅ 历史真机：WF-1000XM5；其余候选型号实验性 |
| **漫步者EDIFIER** | RFCOMM (SPP)/BLE GATT | 按group映射（未知只读）/电量 | 降噪深度、抗风噪、低延迟 | ⚠️ 实验性（社区资料实现，未真机验证） |
| **弱水时砂RoseLink** | BLE GATT/RFCOMM | 按型号族映射/左中右电量 | 入耳检测、低延迟等 | ⚠️ 实验性（社区资料实现，未真机验证） |
| **Technics EAH-AZ** | RFCOMM (RACE) | 回包确认三态/左中右电量 | 降噪/通透强度等（不含A800） | ⚠️ 实验性（社区资料实现，未真机验证） |
| **QCY、JBL、Nothing / CMF、EarFun、TOZO、声阔、Bose、SoundPEATS、三星** | 按型号使用 BLE GATT 或经典蓝牙 | 见上方 0.5.1 型号表 | 按设备报告和固件开放 | ⚠️ 社区记录与离线回归，待本项目对应型号真机验收 |
| **其他蓝牙耳机** | Android 系统蓝牙、Fast Pair、标准电池服务 | 按耳机报告显示总电量或分耳及盒电量 | 本机 EQ 与空间实验室按播放端能力开放 | ⚠️ 标准兜底，高级硬件功能取决于耳机协议 |

> 18 个品牌驱动均可在构建期裁剪。Android 遇到无法识别或识别结果冲突的设备时走标准蓝牙。已识别耳机的私有握手失败时，主界面会核对同一台耳机的系统音频连接，成功后转入只读模式。此时点「重试耳机高级控制」可重新连接厂商协议。

---

## 🚀 安装与使用

请前往[GitHub Releases](https://github.com/hdzw1155/WearEars/releases)下载对应平台安装包（`WearEars-0.5.1.apk`与`WearEars-0.5.1-Windows.exe`）。

### Android端（手表/手机/智能眼镜/XR/TV共用`WearEars-0.5.1.apk`）

1. **先配对耳机**：在手表或手机的系统蓝牙里正常连上耳机（若使用局域网「从机遥控」模式，仅需在主机端连耳机）。
2. **安装APK**：
   - **Android手机/智能眼镜/XR/TV**：直接安装或通过`adb install -r WearEars-0.5.1.apk`侧载。
   - **Wear OS手表**：用手机上的**WearOS工具箱**/水滴助手/Bugjaeger无线调试安装，或电脑执行`adb install -r WearEars-0.5.1.apk`。
   - **两个常见安装坑**：
     1. 反复下载同名包时，手机或工具箱可能会把文件重命名为`.apk.1`，ADB会直接拒装，请确保文件名以`.apk`结尾。
     2. 0.5.1的Android内部版本码为24，使用与0.5.0相同的发布签名，已安装0.5.0的用户可直接保留数据覆盖升级；若与自编译签名冲突，请保留原应用并改用对应签名的安装包。
3. **首次启动与磁贴**：首次打开或跨`versionCode`升级需确认免责声明；手表端可在磁贴列表添加「耳机控制」磁贴，手机端可在下拉快捷设置面板添加WearEars快捷磁贴。
4. 在手表App的「设置 → 磁贴样式」选「至上」，即可使用红蓝黄分段电量条。此项单独控制磁贴外观。

### Windows端（Windows 10/11 64位使用`WearEars-0.5.1-Windows.exe`）

1. 在Windows蓝牙设置中正常配对并连接耳机。
2. 下载单个`WearEars-0.5.1-Windows.exe`直接双击运行（无需安装Java，首次启动会自动静默释放运行缓存到`%LOCALAPPDATA%\WearEars-Desktop\`，后续双击秒开；因个人开源包未购商业代码签名，若遇Windows Defender或火绒等安全软件提示，确认SHA-256一致后放行即可）。
3. 启动后会常驻任务栏右下角通知区（`^`隐藏图标面板，可拖到任务栏固定显示）：悬停查看电量，左键弹出/收起控制卡片，右键快捷切降噪或打开设置。
4. 点面板右上角的双箭头可切换紧凑和宽屏布局，下次启动会记住所选布局。「选择设备」直接打开已配对耳机列表。

---

## 🛠️ 在Windows离线构建与裁剪驱动

开发与架构详情请先看[底层架构与交接](docs/HANDOFF.md)和[按问题查文件](docs/FILE_MAP.md)。

环境要求：Python 3.9+（`py`启动器）、JDK 17、Android SDK Platform 34、Build Tools 34.0.0（桌面端蓝牙桥使用Windows内置.NET Framework 4.x `csc.exe`，单文件打包使用JDK `jpackage`与系统内置`iexpress.exe`）。默认JDK目录`%USERPROFILE%\android-tools\jdk-ms`，SDK目录`%LOCALAPPDATA%\Android\Sdk`（可用环境变量`WEAREARS_JDK`和`ANDROID_SDK_ROOT`覆盖）。Wear Tiles等离线jar已随仓附带，无需联网拉取Gradle依赖。

```powershell
# 运行纯核心规则单测
py -X utf8 build.py core

# 运行核心、Android 平台、18 套品牌驱动、空间 DSP 和 EQ 回归
py -X utf8 build.py test

# 全量测试 + 构建APK + zipalign + apksigner签名校验（产物：build/WearEars.apk）
py -X utf8 build.py verify

# Windows离线检查，不执行本机蓝牙枚举
py -X utf8 desktop/build_desktop.py offline

# Windows 桌面端全量编译、桌面单测、蓝牙桥冒烟与独立单文件 EXE 打包（产物：build/desktop/WearEars-Windows.exe）
py -X utf8 desktop/build_desktop.py verify
```

按需裁剪品牌驱动打包：

```powershell
py -X utf8 build.py apk --drivers none
py -X utf8 build.py apk --drivers vivo,huawei,xiaomi,oppo
```

首次构建会在`.local/debug.p12`生成本地调试密钥（不入库）。如需自定义发布签名，可设置`WEAREARS_KEYSTORE`、`WEAREARS_KEY_ALIAS`、`WEAREARS_STORE_PASS`（必要时加`WEAREARS_KEY_PASS`）。

---

## ⚠️ 免责声明与开源致谢

- 本项目为非官方第三方社区开源工具，仅供个人学习与技术交流，与vivo/华为/荣耀/小米/OPPO/一加/realme/漫步者/弱水时砂/原道/Sony/Technics及其关联公司无任何隶属或授权关系。
- 按现状提供，不作任何明示或默示担保；因使用本项目引发的设备异常、听力不适或保修问题由使用者自行承担。
- 协议资料参考自开源社区公开逆向文档与项目：TWS-Pods-PC、HyperEars、Pods-Protocol-Reverse、QuickBuds、SonyHeadphonesClient、redmi-buds-linux、OpenXia、omarchy-headphones、RoseLink-Protocol、rosebuds、NiceHCK_Controller及其Windows实现、OpenFreebuds等。完整上游归属见[NOTICE](NOTICE)，离线依赖许可见[vendor/NOTICE.md](vendor/NOTICE.md)。
- 源码许可证：[MIT](LICENSE)。
