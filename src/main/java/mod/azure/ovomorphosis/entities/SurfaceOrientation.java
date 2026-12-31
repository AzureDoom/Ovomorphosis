package mod.azure.ovomorphosis.entities;

import mod.azure.azurelib.animation.pose.AzVectors;
import mod.azure.azurelib.util.math.Mth;
import mod.azure.azurelib.util.math.Vector3f;
import net.minecraft.util.EnumFacing;

import mod.azure.ovomorphosis.util.Rotation3f;

public final class SurfaceOrientation {

    private static final float TURN_RATE = 0.35F;

    private static final float SETTLE_PER_TICK = 0.06F;

    private static final double SETTLE_DISTANCE = 0.6D;

    private static final float LEVEL_TOLERANCE = 0.9999F;

    private final Rotation3f previous = new Rotation3f();

    private final Rotation3f current = new Rotation3f();

    private final Rotation3f target = new Rotation3f();

    private final Vector3f up = new Vector3f();

    private final Vector3f lean = new Vector3f(0.0F, 1.0F, 0.0F);

    private final Vector3f forward = new Vector3f();

    private final Vector3f right = new Vector3f();

    private boolean initialized;

    private boolean tilted;

    public void tick(boolean clinging, EnumFacing attach, Vector3f crawlForward, float bodyYaw, double travelled) {
        if (clinging) {
            up.set(-attach.getFrontOffsetX(), -attach.getFrontOffsetY(), -attach.getFrontOffsetZ());
            settle(travelled);
            forward.load(crawlForward);
        } else {
            up.set(0.0F, 1.0F, 0.0F);
            lean.load(up);
            setForwardFromYaw(bodyYaw);
        }

        flattenForward(bodyYaw);
        right.load(up);
        right.cross(forward);
        target.setFromAxes(right, up, forward);

        if (!initialized) {
            initialized = true;
            current.set(target);
        }

        previous.set(current);

        if (previous.dot(target) < 0.0F) {
            target.negate();
        }

        if (clinging || tilted) {
            current.slerp(target, TURN_RATE, current).normalize();
        } else {
            current.set(target);
        }

        up.set(0.0F, 1.0F, 0.0F);
        current.transform(up);
        tilted = up.y < LEVEL_TOLERANCE;
    }

    private void settle(double travelled) {
        float rate = 1.0F - (float) Math.exp(-SETTLE_PER_TICK - travelled / SETTLE_DISTANCE);
        lean.lerp(up, rate);

        if (AzVectors.lengthSquared(lean) < 0.05F) {
            lean.load(up);
        }

        up.load(lean);
        up.normalize();
    }

    public boolean isActive(boolean clinging) {
        return initialized && (clinging || tilted);
    }

    public Rotation3f interpolate(float partialTick, Rotation3f destination) {
        return previous.slerp(current, partialTick, destination);
    }

    private void setForwardFromYaw(float bodyYaw) {
        float radians = bodyYaw * Mth.DEG_TO_RAD;
        forward.set(-Mth.sin(radians), 0.0F, Mth.cos(radians));
    }

    private void flattenForward(float bodyYaw) {
        if (!removeUpwardPart()) {
            setForwardFromYaw(bodyYaw);

            if (!removeUpwardPart()) {
                forward.set(up.y, up.z, up.x);
                removeUpwardPart();
            }
        }
    }

    private boolean removeUpwardPart() {
        float dot = forward.dot(up);
        forward.add(-up.x * dot, -up.y * dot, -up.z * dot);

        if (AzVectors.lengthSquared(forward) < 1.0E-3F) {
            return false;
        }

        forward.normalize();
        return true;
    }
}
