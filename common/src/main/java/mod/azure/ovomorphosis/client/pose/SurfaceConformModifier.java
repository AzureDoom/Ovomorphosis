package mod.azure.ovomorphosis.client.pose;

import mod.azure.azurelib.animation.pose.AzBoneChain;
import mod.azure.azurelib.animation.pose.AzPoseContext;
import mod.azure.azurelib.animation.pose.AzPoseModifier;
import net.minecraft.client.Minecraft;
import net.minecraft.core.Direction;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import org.joml.Vector3f;

import java.util.Arrays;
import java.util.function.Predicate;

import mod.azure.ovomorphosis.entities.AbstractAlienEntity;

public final class SurfaceConformModifier<T extends LivingEntity> implements AzPoseModifier<T> {

    private static final double MAX_CAMERA_DISTANCE = 32.0D;

    private static final double SEARCH_MARGIN = 0.5D;

    private static final float BEND_RATE = 0.6F;

    private static final float BLEND_RATE = 0.35F;

    private final SurfaceConformSolver.Mode mode;

    private final String[] bones;

    private final float tipZ;

    private final float radius;

    private boolean onlyWhenClinging;

    private Predicate<T> suspended = entity -> false;

    public SurfaceConformModifier(
        SurfaceConformSolver.Mode mode,
        float tipZPixels,
        float radiusPixels,
        String... bones
    ) {
        this.mode = mode;
        this.bones = bones;
        this.tipZ = tipZPixels;
        this.radius = radiusPixels / 16.0F;
    }

    public SurfaceConformModifier<T> onlyWhenClinging() {
        this.onlyWhenClinging = true;
        return this;
    }

    public SurfaceConformModifier<T> suspendedWhen(Predicate<T> suspended) {
        this.suspended = suspended;
        return this;
    }

    @Override
    public void apply(AzPoseContext<T> pose) {
        var entity = pose.animatable();
        var state = pose.state(State::new);

        if (state.chain == null) {
            if (state.failed) {
                return;
            }

            state.chain = AzBoneChain.resolve(pose, bones);

            if (state.chain == null) {
                state.failed = true;
                return;
            }

            state.solver = new SurfaceConformSolver(mode, state.chain.size());
            state.lastPoints = new float[(state.chain.size() + 1) * 3];
        }

        var target = shouldConform(entity) ? 1.0F : 0.0F;
        var deltaTicks = (float) pose.deltaTicks();

        state.blend = pose.isDiscontinuous()
            ? target
            : state.blend + (target - state.blend) * ease(BLEND_RATE, deltaTicks);

        if (target == 0.0F && state.blend < 0.01F) {
            state.blend = 0.0F;
            state.snap = true;
            return;
        }

        var smoothing = pose.isDiscontinuous() || state.snap ? 1.0F : ease(BEND_RATE, deltaTicks);
        state.snap = false;

        solve(entity, pose.partialTick(), state, smoothing);
        bend(entity, pose.partialTick(), state);
    }

    private void solve(T entity, float partialTick, State state, float smoothing) {
        var solver = state.solver;
        var chain = state.chain;
        var point = state.point;

        chain.reset();
        state.frame.update(entity);

        state.resetBounds();

        for (var i = 0; i <= solver.segments(); i++) {
            chainPoint(chain, i, point);
            solver.setClearance(i, point.y * SurfaceModelSpace.scaleOf(entity));
            SurfaceModelSpace.modelToEntity(entity, partialTick, point);
            state.minX = Math.min(state.minX, point.x);
            state.minY = Math.min(state.minY, point.y);
            state.minZ = Math.min(state.minZ, point.z);
            state.maxX = Math.max(state.maxX, point.x);
            state.maxY = Math.max(state.maxY, point.y);
            state.maxZ = Math.max(state.maxZ, point.z);
            state.frame.entityToFrame(point);
            solver.setAnimatedPoint(i, point.x, point.y, point.z);
        }

        var origin = entity.getPosition(partialTick);

        if (state.lastTick != entity.tickCount || state.lastAttach != state.frame.attach()) {
            aimGuide(entity, state);

            if (state.lastAttach != state.frame.attach()) {
                state.carryOver();
            }

            state.lastTick = entity.tickCount;
            state.lastAttach = state.frame.attach();
            state.collectBoxes(entity, state.searchArea(origin));
        }

        var contact = state.frame.rotate(state.frame.contact(origin));

        solver.solve(
            state.boxes,
            state.boxCount,
            contact.x,
            contact.y,
            contact.z,
            radius * SurfaceModelSpace.scaleOf(entity),
            smoothing,
            state.blend
        );
    }

    private void aimGuide(T entity, State state) {
        if (mode != SurfaceConformSolver.Mode.WRAP || !(entity instanceof AbstractAlienEntity alien)) {
            return;
        }

        var forward = state.frame.rotate(new Vec3(alien.getCrawlForward()));
        var direction = tipZ < 0.0F ? 1.0F : -1.0F;
        state.solver.setGuide((float) forward.x * direction, (float) forward.z * direction);
    }

    private void bend(T entity, float partialTick, State state) {
        var solver = state.solver;
        var chain = state.chain;

        state.frame.frameToEntity(state.target.set(solver.resultX(0), solver.resultY(0), solver.resultZ(0)));
        state.lastPoints[0] = state.target.x;
        state.lastPoints[1] = state.target.y;
        state.lastPoints[2] = state.target.z;

        for (var i = 0; i < solver.segments(); i++) {
            chainPoint(chain, i + 1, state.point);
            state.target.set(solver.resultX(i + 1), solver.resultY(i + 1), solver.resultZ(i + 1));
            state.frame.frameToEntity(state.target);
            state.lastPoints[i * 3 + 3] = state.target.x;
            state.lastPoints[i * 3 + 4] = state.target.y;
            state.lastPoints[i * 3 + 5] = state.target.z;
            SurfaceModelSpace.entityToModel(entity, partialTick, state.target);
            chain.aim(i, state.point, state.target, 1.0F);
        }

        chain.apply();
    }

    private void chainPoint(AzBoneChain chain, int index, Vector3f dest) {
        if (index < chain.size()) {
            chain.joint(index, dest);
        } else {
            chain.pointOnBone(chain.size() - 1, 0.0F, 0.0F, tipZ, dest);
        }
    }

    private boolean shouldConform(T entity) {
        if (entity.isInWater() || entity.isPassenger() || suspended.test(entity)) {
            return false;
        }

        if (entity instanceof AbstractAlienEntity hider && hider.isHiding()) {
            return false;
        }

        var clinging = entity instanceof AbstractAlienEntity alien && alien.isClinging();

        if (!clinging && (onlyWhenClinging || !entity.onGround())) {
            return false;
        }

        var camera = Minecraft.getInstance().gameRenderer.getMainCamera().getPosition();
        return camera.distanceToSqr(entity.position()) <= MAX_CAMERA_DISTANCE * MAX_CAMERA_DISTANCE;
    }

    private static float ease(float rate, float deltaTicks) {
        return 1.0F - (float) Math.exp(-rate * deltaTicks);
    }

    private static final class State {

        private final Vector3f point = new Vector3f();

        private final Vector3f target = new Vector3f();

        private AzBoneChain chain;

        private SurfaceConformSolver solver;

        private float[] lastPoints;

        private double[] boxes = new double[64 * 6];

        private int boxCount;

        private int lastTick = Integer.MIN_VALUE;

        private Direction lastAttach = Direction.DOWN;

        private final SurfaceFrame frame = new SurfaceFrame();

        private float minX;

        private float minY;

        private float minZ;

        private float maxX;

        private float maxY;

        private float maxZ;

        private float blend;

        private boolean snap = true;

        private boolean failed;

        private void carryOver() {
            if (solver.mode() != SurfaceConformSolver.Mode.WRAP) {
                return;
            }

            var points = new float[lastPoints.length];

            for (var i = 0; i < points.length; i += 3) {
                frame.entityToFrame(target.set(lastPoints[i], lastPoints[i + 1], lastPoints[i + 2]));
                points[i] = target.x;
                points[i + 1] = target.y;
                points[i + 2] = target.z;
            }

            solver.reseed(points);
        }

        private void resetBounds() {
            minX = Float.MAX_VALUE;
            minY = Float.MAX_VALUE;
            minZ = Float.MAX_VALUE;
            maxX = -Float.MAX_VALUE;
            maxY = -Float.MAX_VALUE;
            maxZ = -Float.MAX_VALUE;
        }

        private AABB searchArea(Vec3 origin) {
            var reach = Math.max(maxX - minX, Math.max(maxY - minY, maxZ - minZ));
            var box = new AABB(
                origin.x + minX,
                origin.y + minY,
                origin.z + minZ,
                origin.x + maxX,
                origin.y + maxY,
                origin.z + maxZ
            ).inflate(SEARCH_MARGIN);

            return switch (frame.attach().getAxis()) {
                case X -> box.inflate(reach, 0.0D, 0.0D);
                case Y -> box.inflate(0.0D, reach, 0.0D);
                case Z -> box.inflate(0.0D, 0.0D, reach);
            };
        }

        private void collectBoxes(LivingEntity entity, AABB area) {
            boxCount = 0;

            for (var shape : entity.level().getBlockCollisions(entity, area)) {
                shape.forAllBoxes(this::addBox);
            }
        }

        private void addBox(double minX, double minY, double minZ, double maxX, double maxY, double maxZ) {
            var offset = boxCount * 6;

            if (offset + 6 > boxes.length) {
                boxes = Arrays.copyOf(boxes, boxes.length * 2);
            }

            var first = frame.rotate(new Vec3(minX, minY, minZ));
            var second = frame.rotate(new Vec3(maxX, maxY, maxZ));
            boxes[offset] = Math.min(first.x, second.x);
            boxes[offset + 1] = Math.min(first.y, second.y);
            boxes[offset + 2] = Math.min(first.z, second.z);
            boxes[offset + 3] = Math.max(first.x, second.x);
            boxes[offset + 4] = Math.max(first.y, second.y);
            boxes[offset + 5] = Math.max(first.z, second.z);
            boxCount++;
        }
    }
}
