package com.hdz.wearcontrol;

public final class HeadTrackingChecks {
    private static void angle(HeadRelativeAzimuth pose, float source, float wanted) {
        double error = Math.IEEEremainder(pose.relative(source, 44) - wanted, 360);
        if (Math.abs(error) > 0.01) throw new AssertionError("azimuth error: " + error);
    }

    public static void main(String[] args) {
        HeadRelativeAzimuth pose = new HeadRelativeAzimuth();
        float quarter = (float) (Math.PI / 2);
        angle(pose, 45, 45);
        assert pose.update(0, 0, 0, false);
        pose.update(0, 0, -quarter, false); // Head turns right; a centered source moves to the left.
        angle(pose, 0, 270);
        angle(pose, 90, 0);
        assert !pose.update(Float.NaN, 1, 1, false);
        assert !pose.update(0, 0, 5, false);
        angle(pose, 0, 270);
        pose.update(0, 0, -quarter, true);
        angle(pose, 0, 0);
        pose.update(0, 0, quarter, false);
        angle(pose, 0, 180);
        pose.recenter();
        pose.update(quarter, 0, 0, false);
        angle(pose, 120, 120);
        pose.update(0, 0, 0, false);
        angle(pose, 0, 44);
        angle(pose, 90, 90);
        System.out.println("PASS calibrated head pose, left/right, recenter, tilt and invalid samples");
    }
}
