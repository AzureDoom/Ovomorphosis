package mod.azure.ovomorphosis.client.pose;

import mod.azure.azurelib.animation.pose.AzBoneChain;
import mod.azure.azurelib.animation.pose.AzPoseContext;
import mod.azure.azurelib.animation.pose.AzPoseModifier;
import mod.azure.azurelib.animation.pose.AzVectors;
import mod.azure.azurelib.animation.pose.ik.AzIkEffector;
import mod.azure.azurelib.animation.pose.ik.AzIkSolver;
import mod.azure.azurelib.animation.pose.ik.AzIkSolvers;
import mod.azure.azurelib.util.math.Vector3f;
import net.minecraft.client.Minecraft;
import net.minecraft.entity.Entity;
import net.minecraft.util.EnumFacing;
import net.minecraft.util.math.RayTraceResult;
import net.minecraft.util.math.Vec3d;

import java.util.Collections;

import mod.azure.ovomorphosis.entities.AbstractAlienEntity;
import mod.azure.ovomorphosis.util.VecCompat;

public final class SurfaceLimbModifier<T extends AbstractAlienEntity> implements AzPoseModifier<T> {

    private static final double MAX_CAMERA_DISTANCE = 24.0D;

    private static final float BLEND_RATE = 0.4F;

    private static final float OFFSET_RATE = 0.6F;

    private static final float PROBE_LIFT = 0.1F;

    private static final float PROBE_UP = 0.35F;

    private static final float PROBE_DOWN = 0.8F;

    private static final float LEDGE_PROBE = 1.15F;

    private static final float EDGE_DEPTH = 0.3F;

    private static final float CLIMB_FACTOR = 0.8F;

    private static final float MAX_OFFSET = 1.0F;

    private final String[] bones;

    private final AzIkSolver solver = AzIkSolvers.twoBone();

    private final AzIkEffector effector;

    private final float scale;

    private final boolean onlyWhenClinging;

    public SurfaceLimbModifier(String upper, String lower, String end) {
        this(upper, lower, end, AzIkEffector.PIVOT, 1.0F, true);
    }

    public SurfaceLimbModifier(
        String upper,
        String lower,
        String end,
        AzIkEffector effector,
        float scale,
        boolean onlyWhenClinging
    ) {
        this.bones = new String[] { upper, lower, end };
        this.effector = effector;
        this.scale = scale;
        this.onlyWhenClinging = onlyWhenClinging;
    }

    @Override
    public void apply(AzPoseContext<T> pose) {
        T entity = pose.animatable();
        State state = pose.state(State::new);

        if (state.chain == null) {
            if (state.failed) {
                return;
            }

            state.chain = AzBoneChain.resolve(pose, bones);

            if (state.chain == null) {
                state.failed = true;
                return;
            }
        }

        boolean active = isSupported(entity) && isNearCamera(entity);
        float deltaTicks = (float) pose.deltaTicks();
        state.blend = pose.isDiscontinuous()
            ? active ? 1.0F : 0.0F
            : state.blend + ((active ? 1.0F : 0.0F) - state.blend) * ease(BLEND_RATE, deltaTicks);

        if (!active && state.blend < 0.01F) {
            state.blend = 0.0F;
            state.offset.set(0.0F, 0.0F, 0.0F);
            state.lastTick = Integer.MIN_VALUE;
            return;
        }

        reach(entity, pose.partialTick(), state, pose.isDiscontinuous() ? 1.0F : ease(OFFSET_RATE, deltaTicks), active);
    }

    private void reach(T entity, float partialTick, State state, float smoothing, boolean active) {
        AzBoneChain chain = state.chain;
        SurfaceFrame frame = state.frame;
        Vector3f joint = state.joint;
        Vector3f end = state.end;
        Vector3f desired = state.desired;

        chain.reset();
        frame.update(entity);
        frame.entityToFrame(SurfaceModelSpace.modelToEntity(entity, partialTick, chain.joint(0, joint)));
        effector.position(chain, end);
        state.lift = Math.max(0.0F, end.y * entity.getBodyScale());
        frame.entityToFrame(SurfaceModelSpace.modelToEntity(entity, partialTick, end));

        if (!active) {
            desired.set(0.0F, 0.0F, 0.0F);
        } else if (state.lastTick != entity.ticksExisted || state.lastAttach != frame.attach()) {
            state.lastTick = entity.ticksExisted;
            state.lastAttach = frame.attach();
            desired.set(0.0F, 0.0F, 0.0F);
            findContact(entity, VecCompat.position(entity, partialTick), state);

            if (AzVectors.length(desired) > MAX_OFFSET * scale) {
                desired.normalize();
                desired.mul(MAX_OFFSET * scale);
            }
        }

        state.offset.lerp(desired, smoothing);
        end.add(state.offset.x * state.blend, state.offset.y * state.blend, state.offset.z * state.blend);
        frame.frameToEntity(end);
        SurfaceModelSpace.entityToModel(entity, partialTick, end);
        solver.solve(chain, effector, end, Collections.emptyList());
        chain.apply();
    }

    private void findContact(T entity, Vec3d origin, State state) {
        Vector3f joint = state.joint;
        Vector3f end = state.end;
        float height = Math.max(joint.y * 0.5F, end.y + PROBE_LIFT * scale);

        if (clip(entity, origin, state, joint.x * 0.8F, height, joint.z, end.x, height, end.z)) {
            float wallX = state.hit.x;
            float wallZ = state.hit.z;

            if (clip(entity, origin, state, end.x, LEDGE_PROBE * scale, end.z, end.x, height, end.z)) {
                state.desired.set(0.0F, state.hit.y + state.lift - end.y, 0.0F);
                return;
            }

            float excess = (float) Math.hypot(end.x - wallX, end.z - wallZ);
            state.desired.set(wallX - end.x, excess * CLIMB_FACTOR, wallZ - end.z);
            return;
        }

        if (clip(entity, origin, state, end.x, end.y + PROBE_UP * scale, end.z, end.x, -PROBE_DOWN * scale, end.z)) {
            state.desired.set(0.0F, state.hit.y + state.lift - end.y, 0.0F);
            return;
        }

        float edge = -EDGE_DEPTH * scale;

        if (clip(entity, origin, state, end.x, edge, end.z, joint.x * 0.8F, edge, 0.0F)) {
            state.desired.set(state.hit.x - end.x, edge - end.y, state.hit.z - end.z);
        }
    }

    private boolean clip(
        T entity,
        Vec3d origin,
        State state,
        float fromX,
        float fromY,
        float fromZ,
        float toX,
        float toY,
        float toZ
    ) {
        Vector3f from = state.frame.frameToEntity(AzVectors.set(state.from, fromX, fromY, fromZ));
        Vector3f to = state.frame.frameToEntity(AzVectors.set(state.to, toX, toY, toZ));
        RayTraceResult result = VecCompat.clip(
            entity.world,
            origin.addVector(from.x, from.y, from.z),
            origin.addVector(to.x, to.y, to.z)
        );

        if (result == null || VecCompat.isInside(entity.world, result, origin.addVector(from.x, from.y, from.z))) {
            return false;
        }

        Vec3d location = result.hitVec.subtract(origin);
        state.frame.entityToFrame(AzVectors.set(state.hit, (float) location.x, (float) location.y, (float) location.z));
        return true;
    }

    private boolean isSupported(T entity) {
        if (entity.isRiding() || entity.isInWater() || entity.isHiding()) {
            return false;
        }

        return entity.isClinging() || !onlyWhenClinging && entity.onGround;
    }

    private boolean isNearCamera(T entity) {
        Entity viewer = Minecraft.getMinecraft().getRenderViewEntity();
        return viewer != null && viewer.getDistanceSq(entity) <= MAX_CAMERA_DISTANCE * MAX_CAMERA_DISTANCE;
    }

    private static float ease(float rate, float deltaTicks) {
        return 1.0F - (float) Math.exp(-rate * deltaTicks);
    }

    private static final class State {

        private final SurfaceFrame frame = new SurfaceFrame();

        private final Vector3f joint = new Vector3f();

        private final Vector3f end = new Vector3f();

        private final Vector3f desired = new Vector3f();

        private final Vector3f offset = new Vector3f();

        private final Vector3f from = new Vector3f();

        private final Vector3f to = new Vector3f();

        private final Vector3f hit = new Vector3f();

        private AzBoneChain chain;

        private float blend;

        private float lift;

        private int lastTick = Integer.MIN_VALUE;

        private EnumFacing lastAttach = EnumFacing.DOWN;

        private boolean failed;
    }
}
