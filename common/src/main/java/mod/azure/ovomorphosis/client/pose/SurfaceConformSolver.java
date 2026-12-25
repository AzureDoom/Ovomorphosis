package mod.azure.ovomorphosis.client.pose;

import net.minecraft.util.Mth;

public final class SurfaceConformSolver {

    public enum Mode {
        DRAPE,
        PUSH_UP,
        WRAP
    }

    private static final float HALF_PI = (float) (Math.PI / 2.0D);

    private static final float SWEEP_STEP = (float) Math.toRadians(10.0D);

    private static final float MAX_DOWNWARD_BEND = (float) Math.toRadians(50.0D);

    private static final float MAX_CLEARANCE = 0.35F;

    private static final float CONTACT_TOLERANCE = 0.002F;

    private static final int REFINE_STEPS = 6;

    private final Mode mode;

    private final int segments;

    private final float[] animated;

    private final float[] result;

    private final float[] animatedPitch;

    private final float[] solvedPitch;

    private final float[] smoothedPitch;

    private final float[] headingX;

    private final float[] headingZ;

    private final float[] length;

    private final float[] clearance;

    private float guideX;

    private float guideZ;

    private double[] boxes = new double[0];

    private int boxCount;

    private double originX;

    private double originY;

    private double originZ;

    public SurfaceConformSolver(Mode mode, int segments) {
        this.mode = mode;
        this.segments = segments;
        this.animated = new float[(segments + 1) * 3];
        this.result = new float[(segments + 1) * 3];
        this.animatedPitch = new float[segments];
        this.solvedPitch = new float[segments];
        this.smoothedPitch = new float[segments];
        this.headingX = new float[segments];
        this.headingZ = new float[segments];
        this.length = new float[segments];
        this.clearance = new float[segments + 1];
    }

    public Mode mode() {
        return mode;
    }

    public int segments() {
        return segments;
    }

    public void setAnimatedPoint(int index, float x, float y, float z) {
        animated[index * 3] = x;
        animated[index * 3 + 1] = y;
        animated[index * 3 + 2] = z;
    }

    public void setClearance(int index, float clearance) {
        this.clearance[index] = clearance;
    }

    public void setGuide(float x, float z) {
        var size = (float) Math.sqrt(x * x + z * z);
        guideX = size > 1.0E-3F ? x / size : 0.0F;
        guideZ = size > 1.0E-3F ? z / size : 0.0F;
    }

    public void reseed(float[] points) {
        for (var i = 0; i < segments; i++) {
            var from = i * 3;
            var dx = points[from + 3] - points[from];
            var dy = points[from + 4] - points[from + 1];
            var dz = points[from + 5] - points[from + 2];
            smoothedPitch[i] = (float) Math.atan2(dy, dx * guideX + dz * guideZ);
        }
    }

    public float resultX(int index) {
        return result[index * 3];
    }

    public float resultY(int index) {
        return result[index * 3 + 1];
    }

    public float resultZ(int index) {
        return result[index * 3 + 2];
    }

    public void solve(
        double[] boxes,
        int boxCount,
        double originX,
        double originY,
        double originZ,
        float radius,
        float smoothing,
        float blend
    ) {
        this.boxes = boxes;
        this.boxCount = boxCount;
        this.originX = originX;
        this.originY = originY;
        this.originZ = originZ;

        measureAnimatedPose();
        solvePitches(radius);

        for (var i = 0; i < segments; i++) {
            smoothedPitch[i] += (solvedPitch[i] - smoothedPitch[i]) * smoothing;
        }

        resetResultRoot();

        for (var i = 0; i < segments; i++) {
            var pitch = animatedPitch[i] + (smoothedPitch[i] - animatedPitch[i]) * blend;

            if (mode == Mode.WRAP) {
                pitch = sweep(i, pitch, Math.max(pitch, HALF_PI), radius, radius);
            }

            advance(i, pitch);
        }
    }

    private void measureAnimatedPose() {
        var lastX = 0.0F;
        var lastZ = 1.0F;

        if (mode == Mode.WRAP) {
            measureAlongGuide();
            return;
        }

        for (var i = 0; i < segments; i++) {
            var from = i * 3;
            var to = from + 3;
            var dx = animated[to] - animated[from];
            var dy = animated[to + 1] - animated[from + 1];
            var dz = animated[to + 2] - animated[from + 2];
            var horizontal = (float) Math.sqrt(dx * dx + dz * dz);

            if (horizontal > 1.0E-4F) {
                lastX = dx / horizontal;
                lastZ = dz / horizontal;
            }

            headingX[i] = lastX;
            headingZ[i] = lastZ;
            length[i] = (float) Math.sqrt(horizontal * horizontal + dy * dy);
            animatedPitch[i] = (float) Math.atan2(dy, horizontal);
        }
    }

    private void measureAlongGuide() {
        for (var i = 0; i < segments; i++) {
            var from = i * 3;
            var to = from + 3;
            var dx = animated[to] - animated[from];
            var dy = animated[to + 1] - animated[from + 1];
            var dz = animated[to + 2] - animated[from + 2];
            var size = (float) Math.sqrt(dx * dx + dy * dy + dz * dz);
            var forward = dx * guideX + dz * guideZ;
            var weight = size > 1.0E-4F ? Mth.clamp(forward / size, 0.0F, 1.0F) : 0.0F;
            var sideX = (dx - guideX * forward) * weight;
            var sideZ = (dz - guideZ * forward) * weight;
            var aheadX = guideX * Math.max(forward, size * 0.2F) + sideX;
            var aheadZ = guideZ * Math.max(forward, size * 0.2F) + sideZ;
            var ahead = Math.max(1.0E-4F, (float) Math.sqrt(aheadX * aheadX + aheadZ * aheadZ));

            headingX[i] = aheadX / ahead;
            headingZ[i] = aheadZ / ahead;
            length[i] = size;
            animatedPitch[i] = (float) Math.atan2(dy, dx * headingX[i] + dz * headingZ[i]);
        }
    }

    private void solvePitches(float radius) {
        resetResultRoot();

        var previousPitch = 0.0F;

        for (var i = 0; i < segments; i++) {
            var clearance = Mth.clamp(animated[(i + 1) * 3 + 1], radius, MAX_CLEARANCE);
            var pitch = mode == Mode.WRAP
                ? sweep(
                    i,
                    Math.max(-HALF_PI, previousPitch - MAX_DOWNWARD_BEND),
                    HALF_PI,
                    Math.max(radius, this.clearance[i + 1]),
                    radius
                )
                : mode == Mode.DRAPE
                    ? sweep(
                        i,
                        Math.max(-HALF_PI, previousPitch - MAX_DOWNWARD_BEND),
                        HALF_PI,
                        clearance,
                        radius
                    )
                    : sweep(i, animatedPitch[i], HALF_PI, radius, radius);

            solvedPitch[i] = pitch;
            previousPitch = pitch;
            advance(i, pitch);
        }
    }

    private float sweep(int segment, float lowest, float highest, float clearance, float radius) {
        if (!isBlocked(segment, lowest, clearance, radius)) {
            return lowest;
        }

        var blocked = lowest;

        while (blocked < highest) {
            var candidate = Math.min(highest, blocked + SWEEP_STEP);

            if (!isBlocked(segment, candidate, clearance, radius)) {
                return refine(segment, blocked, candidate, clearance, radius);
            }

            blocked = candidate;
        }

        return highest;
    }

    private float refine(int segment, float blocked, float free, float clearance, float radius) {
        for (var i = 0; i < REFINE_STEPS; i++) {
            var middle = (blocked + free) * 0.5F;

            if (isBlocked(segment, middle, clearance, radius)) {
                blocked = middle;
            } else {
                free = middle;
            }
        }

        return free;
    }

    private boolean isBlocked(int segment, float pitch, float clearance, float radius) {
        var from = segment * 3;
        var horizontal = (float) Math.cos(pitch) * length[segment];
        var dx = headingX[segment] * horizontal;
        var dy = (float) Math.sin(pitch) * length[segment];
        var dz = headingZ[segment] * horizontal;

        return intersects(result[from] + dx, result[from + 1] + dy, result[from + 2] + dz, clearance, radius)
            || intersects(
                result[from] + dx * 0.5F,
                result[from + 1] + dy * 0.5F,
                result[from + 2] + dz * 0.5F,
                radius * 0.5F,
                radius * 0.5F
            );
    }

    private boolean intersects(float x, float y, float z, float clearance, float radius) {
        var worldX = originX + x;
        var worldY = originY + y;
        var worldZ = originZ + z;
        var minY = worldY - clearance + CONTACT_TOLERANCE;
        var maxY = worldY + radius;
        var side = radius - CONTACT_TOLERANCE;

        for (var o = 0; o < boxCount * 6; o += 6) {
            if (
                minY < boxes[o + 4] && maxY > boxes[o + 1]
                    && worldX - side < boxes[o + 3] && worldX + side > boxes[o]
                    && worldZ - side < boxes[o + 5] && worldZ + side > boxes[o + 2]
            ) {
                return true;
            }
        }

        return false;
    }

    private void resetResultRoot() {
        result[0] = animated[0];
        result[1] = animated[1];
        result[2] = animated[2];
    }

    private void advance(int segment, float pitch) {
        var from = segment * 3;
        var to = from + 3;
        var horizontal = (float) Math.cos(pitch) * length[segment];
        result[to] = result[from] + headingX[segment] * horizontal;
        result[to + 1] = result[from + 1] + (float) Math.sin(pitch) * length[segment];
        result[to + 2] = result[from + 2] + headingZ[segment] * horizontal;
    }
}
