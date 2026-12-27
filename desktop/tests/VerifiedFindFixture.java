package com.hdz.wearcontrol;

/** Test sources only. No shipped driver has supplied this evidence. */
public final class VerifiedFindFixture {
    public static FeatureDescriptor descriptor() {
        return FeatureDescriptor.findBuds(Controls.VERIF_REAL, false, null, "", "", 25_000);
    }
}
