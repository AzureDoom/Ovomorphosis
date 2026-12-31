package mod.azure.ovomorphosis.util;

import mod.azure.azurelib.util.math.Mth;
import net.minecraft.util.math.Vec3d;

public final class AngleCompat {

    private AngleCompat() {}

    public static float approachDegrees(float current, float wanted, float maxTurn) {
        float difference = Mth.wrapDegrees(wanted - current);
        return current + Mth.clamp(difference, -maxTurn, maxTurn);
    }

    public static float rotateIfNecessary(float current, float reference, float maxDifference) {
        float difference = Mth.wrapDegrees(reference - current);
        float clamped = Mth.clamp(difference, -maxDifference, maxDifference);
        return reference - clamped;
    }

    public static Vec3d direction(float pitch, float yaw) {
        double pitchRadians = Math.toRadians(pitch);
        double yawRadians = Math.toRadians(yaw);
        double horizontal = Math.cos(pitchRadians);
        return new Vec3d(
            -Math.sin(yawRadians) * horizontal,
            -Math.sin(pitchRadians),
            Math.cos(yawRadians) * horizontal
        );
    }

    public static float frac(float value) {
        return value - Mth.floor(value);
    }
}
