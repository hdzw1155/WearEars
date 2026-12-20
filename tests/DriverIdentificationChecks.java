package com.hdz.wearcontrol;

import com.hdz.wearcontrol.huawei.HuaweiSppClient;
import java.util.UUID;

public final class DriverIdentificationChecks {
    private static int checks;
    private static UUID id(String s) { return UUID.fromString(s); }
    private static void check(boolean ok, String message) {
        if (!ok) throw new AssertionError(message);
        checks++;
    }

    public static void main(String[] args) {
        DriverModule sony = new SonyClient.Module(), edifier = new EdifierClient.Module();
        DriverModule[] modules = {sony, edifier, new HuaweiSppClient.Module()};
        UUID mdr1 = id("96cc203e-5068-46ad-b32d-e316f5e069ba");
        UUID mdr2 = id("956c7b26-d49a-4ba8-b03f-b17d393cb6e2");
        UUID edf = id("edf00000-edfe-dfed-fedf-edfedfedfedf");
        UUID spp = id("00001101-0000-1000-8000-00805f9b34fb");
        check(DriverModule.resolve(modules, null, new UUID[]{mdr1, mdr2}) == sony, "unnamed Sony MDR");
        check(DriverModule.resolve(modules, "Studio", new UUID[]{null, edf}) == edifier, "renamed Edifier");
        check(DriverModule.resolve(modules, "My headphones", new UUID[]{spp}) == null, "shared SPP cannot identify a protocol");
        check(DriverModule.resolve(modules, "LinkBuds", new UUID[]{edf}) == null, "conflicting name and service");
        check(DriverModule.resolve(modules, null, new UUID[]{edf, mdr2}) == null, "conflicting service IDs");
        check(DriverModule.resolve(new DriverModule[]{edifier}, "WH-1000XM5", new UUID[]{mdr2}) == null, "omitted module stays absent");
        for (String name : new String[]{"Sony LinkBuds", "LE_LinkBuds S", "WF-L900", "WF-SP800N",
                "WH-1000XM2", "WH-ULT900N", "ULT WEAR", "WF-C500", "WF-C510", "WF-C710N", "WI-C100",
                "WI-SP600N", "MDR-XB950BT"}) {
            check(DriverModule.resolve(modules, name, null) == sony, "additional MDR candidate " + name);
            check(!SonyProtocol.isVerifiedReal(name), "new name stays experimental " + name);
        }
        for (String name : new String[]{"WF-C5000", "LinkBuds Speaker", "ULT FIELD", "Sony BRAVIA", "Generic Glasses"}) {
            check(DriverModule.resolve(modules, name, null) == null, "unknown name stays standard " + name);
        }
        for (String name : new String[]{"HUAWEI Eyewear 2", "华为智能眼镜", "EYEWEAR II"}) {
            check(DriverModule.resolve(modules, name, null) instanceof HuaweiSppClient.Module,
                    "Huawei smart glasses route to Huawei module: " + name);
        }
        System.out.println("PASS " + checks + " driver identification checks");
    }
}
