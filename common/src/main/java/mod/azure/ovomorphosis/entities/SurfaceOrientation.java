package mod.azure.ovomorphosis.entities;

import net.minecraft.core.Direction;
import net.minecraft.util.Mth;
import org.joml.Matrix3f;
import org.joml.Quaternionf;
import org.joml.Vector3f;

public final class SurfaceOrientation {

    private static final float TURN_RATE = 0.35F;

    private static final float SETTLE_PER_TICK = 0.06F;

    private static final double SETTLE_DISTANCE = 0.6D;

    private static final float LEVEL_TOLERANCE = 0.9999F;

    private final Quaternionf previous = new Quaternionf();

    private final Quaternionf current = new Quaternionf();

    private final Quaternionf target = new Quaternionf();

    private final Matrix3f basis = new Matrix3f();

    private final Vector3f up = new Vector3f();

    private final Vector3f lean = new Vector3f(0.0F, 1.0F, 0.0F);

    private final Vector3f forward = new Vector3f();

    private final Vector3f right = new Vector3f();

    private boolean initialized;

    private boolean tilted;

    public void tick(boolean clinging, Direction attach, Vector3f crawlForward, float bodyYaw, double travelled) {
        if (clinging) {
            up.set(-attach.getStepX(), -attach.getStepY(), -attach.getStepZ());
            settle(travelled);
            forward.set(crawlForward);
        } else {
            up.set(0.0F, 1.0F, 0.0F);
            lean.set(up);
            setForwardFromYaw(bodyYaw);
        }

        flattenForward(bodyYaw);
        up.cross(forward, right);
        basis.set(right, up, forward);
        target.setFromNormalized(basis).normalize();

        if (!initialized) {
            initialized = true;
            current.set(target);
        }

        previous.set(current);

        if (previous.dot(target) < 0.0F) {
            target.mul(-1.0F);
        }

        if (clinging || tilted) {
            current.slerp(target, TURN_RATE).normalize();
        } else {
            current.set(target);
        }

        up.set(0.0F, 1.0F, 0.0F);
        current.transform(up);
        tilted = up.y < LEVEL_TOLERANCE;
    }

    private void settle(double travelled) {
        var rate = 1.0F - (float) Math.exp(-SETTLE_PER_TICK - travelled / SETTLE_DISTANCE);
        lean.lerp(up, rate);

        if (lean.lengthSquared() < 0.05F) {
            lean.set(up);
        }

        up.set(lean).normalize();
    }

    public boolean isActive(boolean clinging) {
        return initialized && (clinging || tilted);
    }

    public Quaternionf interpolate(float partialTick, Quaternionf destination) {
        return previous.slerp(current, partialTick, destination);
    }

    private void setForwardFromYaw(float bodyYaw) {
        var radians = bodyYaw * Mth.DEG_TO_RAD;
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
        var dot = forward.dot(up);
        forward.sub(up.x * dot, up.y * dot, up.z * dot);

        if (forward.lengthSquared() < 1.0E-3F) {
            return false;
        }

        forward.normalize();
        return true;
    }
}
