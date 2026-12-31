package mod.azure.ovomorphosis.util;

import mod.azure.azurelib.util.math.Quaternion;
import mod.azure.azurelib.util.math.Vector3f;

public final class Rotation3f {

    private float x;

    private float y;

    private float z;

    private float w = 1.0F;

    public Rotation3f set(Rotation3f other) {
        return set(other.x, other.y, other.z, other.w);
    }

    private Rotation3f set(float x, float y, float z, float w) {
        this.x = x;
        this.y = y;
        this.z = z;
        this.w = w;
        return this;
    }

    public Rotation3f setFromAxes(Vector3f right, Vector3f up, Vector3f forward) {
        float trace = right.x + up.y + forward.z;
        if (trace >= 0.0F) {
            float root = (float) Math.sqrt(trace + 1.0F);
            float half = 0.5F / root;
            set((up.z - forward.y) * half, (forward.x - right.z) * half, (right.y - up.x) * half, root * 0.5F);
        } else if (right.x >= up.y && right.x >= forward.z) {
            float root = (float) Math.sqrt(right.x - (up.y + forward.z) + 1.0F);
            float half = 0.5F / root;
            set(root * 0.5F, (up.x + right.y) * half, (right.z + forward.x) * half, (up.z - forward.y) * half);
        } else if (up.y > forward.z) {
            float root = (float) Math.sqrt(up.y - (forward.z + right.x) + 1.0F);
            float half = 0.5F / root;
            set((up.x + right.y) * half, root * 0.5F, (forward.y + up.z) * half, (forward.x - right.z) * half);
        } else {
            float root = (float) Math.sqrt(forward.z - (right.x + up.y) + 1.0F);
            float half = 0.5F / root;
            set((right.z + forward.x) * half, (forward.y + up.z) * half, root * 0.5F, (right.y - up.x) * half);
        }
        return normalize();
    }

    public Rotation3f normalize() {
        float length = (float) Math.sqrt(x * x + y * y + z * z + w * w);
        return length < 1.0E-6F
            ? set(0.0F, 0.0F, 0.0F, 1.0F)
            : set(x / length, y / length, z / length, w / length);
    }

    public Rotation3f negate() {
        return set(-x, -y, -z, -w);
    }

    public Rotation3f conjugate() {
        return set(-x, -y, -z, w);
    }

    public float dot(Rotation3f other) {
        return x * other.x + y * other.y + z * other.z + w * other.w;
    }

    public Rotation3f slerp(Rotation3f target, float amount, Rotation3f destination) {
        float cosine = dot(target);
        float magnitude = Math.abs(cosine);
        float from;
        float to;
        if (1.0F - magnitude > 1.0E-6F) {
            float sineSquared = 1.0F - magnitude * magnitude;
            float inverseSine = 1.0F / (float) Math.sqrt(sineSquared);
            double omega = Math.atan2(sineSquared * inverseSine, magnitude);
            from = (float) Math.sin((1.0D - amount) * omega) * inverseSine;
            to = (float) Math.sin(amount * omega) * inverseSine;
        } else {
            from = 1.0F - amount;
            to = amount;
        }
        if (cosine < 0.0F) {
            to = -to;
        }
        return destination.set(
            from * x + to * target.x,
            from * y + to * target.y,
            from * z + to * target.z,
            from * w + to * target.w
        );
    }

    public Vector3f transform(Vector3f vector) {
        float crossX = 2.0F * (y * vector.z - z * vector.y);
        float crossY = 2.0F * (z * vector.x - x * vector.z);
        float crossZ = 2.0F * (x * vector.y - y * vector.x);
        vector.set(
            vector.x + w * crossX + y * crossZ - z * crossY,
            vector.y + w * crossY + z * crossX - x * crossZ,
            vector.z + w * crossZ + x * crossY - y * crossX
        );
        return vector;
    }

    public Quaternion toQuaternion() {
        return new Quaternion(x, y, z, w);
    }
}
