package com.hdz.wearcontrol;

/** Static transport eligibility only. Each bound driver still confirms its runtime features. */
public final class DriverProfile {
    public enum Transport { CLASSIC, BLE, CLASSIC_OR_BLE }

    public final String key;
    public final String displayName;
    public final DriverModule module;
    public final Transport transport;
    public final boolean modelRequired;

    DriverProfile(String key, String displayName, Transport transport, boolean modelRequired, DriverModule module) {
        this.key = key;
        this.displayName = displayName;
        this.transport = transport;
        this.modelRequired = modelRequired;
        this.module = module;
    }

    public boolean canUseClassic() { return transport != Transport.BLE; }
}
