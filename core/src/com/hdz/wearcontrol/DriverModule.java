package com.hdz.wearcontrol;

import java.util.UUID;

public interface DriverModule {
    boolean matches(String name);
    /** A service specific to this protocol. Shared transport UUIDs such as SPP/GAIA are insufficient. */
    default boolean identifiesService(UUID advertised) { return false; }
    WireDriver create();

    static DriverModule resolve(DriverModule[] modules, String name, UUID[] services) {
        DriverModule found = null;
        for (DriverModule module : modules) {
            boolean matches = name != null && !name.isEmpty() && module.matches(name);
            if (!matches && services != null) {
                for (UUID service : services) {
                    if (service != null && module.identifiesService(service)) { matches = true; break; }
                }
            }
            if (!matches) continue;
            if (found != null) return null;
            found = module;
        }
        return found;
    }
}
