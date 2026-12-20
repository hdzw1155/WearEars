package com.hdz.wearcontrol;

/** Projects a source in the calibrated horizontal plane onto the listener's current horizontal plane. */
final class HeadRelativeAzimuth {
    private final double[] center = new double[9];
    private final double[] current = new double[9];
    private boolean calibrated;

    void recenter() { calibrated = false; }

    boolean update(float rx, float ry, float rz, boolean discontinuity) {
        if (discontinuity) recenter();
        double angle = Math.sqrt((double) rx * rx + (double) ry * ry + (double) rz * rz);
        if (!Double.isFinite(angle) || angle > Math.PI + 0.001) return false;
        // TYPE_HEAD_TRACKER supplies an axis times angle in radians, unlike TYPE_ROTATION_VECTOR.
        double scale = angle < 1e-8 ? 0.5 : Math.sin(angle / 2) / angle;
        double x = rx * scale, y = ry * scale, z = rz * scale, w = Math.cos(angle / 2);
        current[0] = 1 - 2*(y*y + z*z);
        current[1] = 2*(x*y - z*w);
        current[2] = 2*(x*z + y*w);
        current[3] = 2*(x*y + z*w);
        current[4] = 1 - 2*(x*x + z*z);
        current[5] = 2*(y*z - x*w);
        current[6] = 2*(x*z - y*w);
        current[7] = 2*(y*z + x*w);
        current[8] = 1 - 2*(x*x + y*y);
        if (!calibrated) {
            System.arraycopy(current, 0, center, 0, center.length);
            calibrated = true;
        }
        return true;
    }

    float relative(float sourceDegrees, float lastDegrees) {
        if (!calibrated) return sourceDegrees;
        double angle = Math.toRadians(sourceDegrees);
        double right = Math.sin(angle), forward = Math.cos(angle);
        // In AOSP pose convention the listener-relative stage is inverse(current) * center.
        double wx = center[0]*right + center[1]*forward;
        double wy = center[3]*right + center[4]*forward;
        double wz = center[6]*right + center[7]*forward;
        double x = current[0]*wx + current[3]*wy + current[6]*wz;
        double y = current[1]*wx + current[4]*wy + current[7]*wz;
        if (x*x + y*y < 0.0001) return lastDegrees; // Immediately overhead: azimuth is undefined.
        double azimuth = Math.toDegrees(Math.atan2(x, y));
        return (float) ((azimuth + 360) % 360);
    }
}
