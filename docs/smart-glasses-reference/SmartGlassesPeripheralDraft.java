package com.hdz.wearcontrol.glasses.reference;

import com.hdz.wearcontrol.Controls;
import com.hdz.wearcontrol.DriverModule;
import com.hdz.wearcontrol.FeatureDescriptor;
import com.hdz.wearcontrol.FeatureId;
import com.hdz.wearcontrol.OptionItem;
import com.hdz.wearcontrol.WireDriver;

import java.util.Locale;
import java.util.UUID;

/**
 * 参考草稿 1：将「纯音频智能眼镜」作为被控制外设接入 WearEars 的驱动骨架。
 *
 * 注意：
 * 1. 本文件仅作架构参考，未整合进主工程与 drivers/modules.json。
 * 2. 音频眼镜通常为开放式扬声器，不具备 ANC 降噪；电量多为整机单电量（或眼镜+镜盒）。
 * 3. 严禁臆造厂商私有协议字节；未抓包确认的帧必须留空/占位并标记 VERIF_UNTESTED。
 */
public final class SmartGlassesPeripheralDraft extends WireDriver {

    /** 示例：标准 SPP UUID 与自定义 BLE GATT 服务（按实际抓包替换） */
    private static final UUID SPP_UUID = UUID.fromString("00001101-0000-1000-8000-00805f9b34fb");

    /** 品牌匹配规则：按蓝牙广播/配对名称前缀或关键词识别 */
    public static final class Module implements DriverModule {
        @Override
        public boolean matches(String name) {
            if (name == null) return false;
            String lower = name.toLowerCase(Locale.ROOT);
            // 示例关键词，正式接入时需替换为具体机型白名单并避开手机/无关外设误匹配
            return lower.contains("eyewear") || lower.contains("audio glasses");
        }

        @Override
        public WireDriver create() {
            return new SmartGlassesPeripheralDraft();
        }
    }

    /**
     * 若未来要在核心枚举扩展眼镜专属功能，可在 core/.../FeatureId.java 补充：
     *   PRIVACY_AUDIO,   // 防漏音 / 隐私通话
     *   TEMPLE_GESTURE,  // 镜腿触控手势方案
     *   VOICE_WAKEUP     // 语音唤醒开关
     * 在未扩展 FeatureId 前，可先通过现有通用能力（固件信息、佩戴状态、内置 EQ 等）汇报。
     */
    private static final FeatureDescriptor[] SPECS = new FeatureDescriptor[]{
            FeatureDescriptor.readOnly(
                    FeatureId.WEAR_STATUS,
                    VERIF_UNTESTED,
                    false,
                    "仅部分音频眼镜支持镜腿红外/电容摘戴感应",
                    "Wear sensing depends on glasses hardware"
            ),
            FeatureDescriptor.readOnly(
                    FeatureId.FIRMWARE_INFO,
                    VERIF_UNTESTED,
                    false
            ),
            FeatureDescriptor.choice(
                    FeatureId.EQUALIZER,
                    VERIF_UNTESTED,
                    false,
                    new OptionItem(0, "标准平衡", "Balanced"),
                    new OptionItem(1, "防漏音人声", "Privacy Vocal"),
                    new OptionItem(2, "户外增强", "Outdoor Boost")
            )
    };

    private int currentEq = -1;
    private boolean wearSupported;

    @Override
    protected UUID[] services(UUID[] advertised) {
        // 若设备走 BLE GATT，可在 opened() 中调用 openBle(...)；此处演示 RFCOMM SPP 匹配
        return new UUID[]{SPP_UUID};
    }

    @Override
    protected void opened() {
        // 链路刚建好时，按保守顺序查询基础状态：整机电量 + 固件 + 能力探测
        ready();
        queryBattery();
        queryEqualizer();
    }

    @Override
    protected void received(byte[] bytes) {
        if (bytes == null || bytes.length < 4) return;
        // TODO: 按真实协议帧头/校验和解析；以下为结构示例，不可直接用于实机发包
        int cmd = bytes[0] & 0xFF;
        switch (cmd) {
            case 0x01: { // 示例：整机电量回包 [0x01, batteryPct(0..100), charging(0/1), ...]
                int pct = bytes[1] & 0xFF;
                int charging = bytes[2] & 0xFF;
                if (pct <= 100) {
                    // CAP_BATTERY_SINGLE 下只传 left 槽位即可，right/box 传 0xFF 表示未知/无
                    events().onBattery(pct, 0xFF, 0xFF, charging != 0 ? 1 : 0);
                }
                break;
            }
            case 0x02: { // 示例：眼镜音效 / 防漏音模式回包
                currentEq = bytes[1] & 0xFF;
                confirmFeature(SPECS[2], currentEq);
                events().onEqualizer(currentEq);
                break;
            }
            case 0x03: { // 示例：佩戴检测回包（0=未佩戴, 1=佩戴中）
                wearSupported = true;
                int worn = (bytes[1] & 0xFF) != 0 ? 3 : 0; // 对齐 DeviceState.WEAR_BOTH / WEAR_NONE
                confirmFeature(SPECS[0], worn);
                break;
            }
            default:
                trace(logTag(), "Unhandled frame cmd=0x" + Integer.toHexString(cmd));
                break;
        }
    }

    @Override
    public void queryBattery() {
        // TODO: 写入经抓包验证的查询电量协议帧；未确认前不要发送随机字节
        trace(logTag(), "queryBattery() placeholder - awaiting verified protocol frame");
    }

    @Override
    public void queryNoise() {
        // 开放式音频眼镜无 ANC，直接汇报未知（-1），不触发无效指令
        events().onNoiseMode(-1);
    }

    @Override
    public void changeNoise(int mode, Runnable flushed) {
        // 不支持主动降噪时明确拒绝，不假装成功
        reportError("Audio glasses do not support ANC mode switching");
        if (flushed != null) flushed.run();
    }

    @Override
    public void queryEqualizer() {
        // TODO: 写入经抓包验证的音效/防漏音查询帧
        trace(logTag(), "queryEqualizer() placeholder");
    }

    @Override
    public void setEqualizer(int preset) {
        // TODO: 校验 preset 是否在 SPECS[2] 选项内后再发送写命令
        if (SPECS[2].findOption(preset) == null) {
            reportError("Unsupported preset: " + preset);
            return;
        }
        trace(logTag(), "setEqualizer(" + preset + ") placeholder");
    }

    @Override
    public FeatureDescriptor[] featureDescriptors() {
        return SPECS;
    }

    @Override
    public void queryFeature(FeatureId id) {
        if (id == FeatureId.EQUALIZER) {
            queryEqualizer();
        } else if (id == FeatureId.WEAR_STATUS && wearSupported) {
            trace(logTag(), "queryFeature(WEAR_STATUS) placeholder");
        }
    }

    @Override
    public int caps() {
        // 关键：声明单整机电量，不声明 CAP_NOISE，界面会自动适配为眼镜单电量卡片并隐藏降噪栏
        return CAP_BATTERY_SINGLE | CAP_EQUALIZER;
    }

    @Override
    public int verifLevel() {
        // 社区逆向或参考草稿一律标为 VERIF_UNTESTED，直到真机完整验收
        return VERIF_UNTESTED;
    }

    @Override
    public String brandName() {
        return "AudioGlasses-Ref";
    }
}
