# WearEars 智能眼镜适配参考草稿（未整合进主项目）

本目录为独立参考代码，仅供后续开发或其它 AI 参照架构与接口对齐使用，**尚未接入 `build.py` 编译路径，也不会影响主项目构建**。

## 文件说明

1. [`SmartGlassesPeripheralDraft.java`](SmartGlassesPeripheralDraft.java)
   - **定位**：把「纯音频智能眼镜」（如镜腿扬声器类音频眼镜）作为蓝牙外设接入 WearEars。
   - **对齐主项目接口**：`WireDriver`、`DriverModule`、`Controls`、`FeatureDescriptor`。
   - **关键设计**：
     - 声明 `Controls.CAP_BATTERY_SINGLE`（单整机电量，自动隐藏 TWS 左右耳与充电盒槽位）。
     - 不声明 `Controls.CAP_NOISE`（开放式音频眼镜无主动降噪时自动隐藏降噪三态，不虚报能力）。
     - 演示「未实测私有帧占位写法」与 `VERIF_UNTESTED` 诚实标注，避免臆造厂商私有字节。
     - 展示未来在 `FeatureId` 中扩展眼镜专属特性（如防漏音/隐私通话、镜腿触控）的建议方式。

2. [`GlassesHostLayoutDraft.java`](GlassesHostLayoutDraft.java)
   - **定位**：把 WearEars 直接安装到「运行 Android 11+ 的 AR/智能眼镜」上作为宿主端运行（用来在眼镜端控制佩戴着的耳机）。
   - **对齐主项目组件**：`DeviceForm`、按键/镜腿焦点导航、横屏微显示双栏容器。
   - **关键设计**：
     - 形态探测：在现有 Watch / Phone 之外增加 `GLASSES_HUD` 形态判断（无触屏、横屏微显示或手动开关）。
     - 非触屏交互：为卡片与按钮注入 `DPAD` / 镜腿滑动方向键焦点、高对比度极简聚焦边框（适配光波导屏幕）。
     - 横屏布局：左栏放设备状态与整机/分体电量，右栏放控制列表，适配 16:9 / 4:3 近眼视场。

## 后续真正整合进主项目时的检查清单

- 若新增品牌驱动：在 `drivers/<brand>/src/com/hdz/wearcontrol/...` 落盘，并在 `drivers/modules.json` 注册，严禁写入未经真机或可靠开源抓包验证的私有协议字节。
- 若新增字符串资源：必须成对修改 `app/res/values/strings.xml` 与 `app/res/values-en/strings.xml`。
- 若修改 UI：同步核对至上、新极简、新经典、新液位四套皮肤及手表/手机/眼镜形态。
- 合入后在 `项目/wearears/` 下执行 `py -X utf8 build.py verify` 完成全量单测与 APK 签名校验。
