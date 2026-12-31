package mod.azure.ovomorphosis.ai.actions;

import com.azure.azurecortex.api.action.Action;
import com.azure.azurecortex.api.action.ActionOutcome;
import com.azure.azurecortex.api.action.ActionStatus;
import com.azure.azurecortex.api.blackboard.Blackboard;
import com.azure.azurecortex.api.blackboard.CommonBlackboardKeys;
import com.azure.azurecortex.goap.PlanFailureReason;
import com.azure.azurecortex.runtime.CooldownTracker;
import com.azure.azurecortex.util.McCompat;
import net.minecraft.block.state.IBlockState;
import net.minecraft.entity.EntityLivingBase;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.RayTraceResult;
import net.minecraft.util.math.Vec3d;
import net.minecraft.world.WorldServer;

import java.util.List;

import mod.azure.ovomorphosis.CommonMod;
import mod.azure.ovomorphosis.ai.core.AiKeys;
import mod.azure.ovomorphosis.ai.crawl.SurfaceNavigator;
import mod.azure.ovomorphosis.ai.util.TargetingUtils;
import mod.azure.ovomorphosis.compat.block.ProtectedBlocks;
import mod.azure.ovomorphosis.entities.AbstractAlienEntity;
import mod.azure.ovomorphosis.util.EntityCompat;
import mod.azure.ovomorphosis.util.GriefingRules;
import mod.azure.ovomorphosis.util.ModTags;
import mod.azure.ovomorphosis.util.VecCompat;

public final class MoveToTargetAction<E extends AbstractAlienEntity, G> implements Action<E, G> {

    private static final int HARD_NO_PROGRESS_TICKS = 200;

    private static final int SOFT_NO_PROGRESS_TICKS = HARD_NO_PROGRESS_TICKS / 2;

    private static final int CROWD_PUSH_TICKS = 15;

    private static final int MAX_CHASE_TICKS = 600;

    private static final int MAX_FAILURES = 4;

    private static final double GOAL_RADIUS = 1.0D;

    private static final double BREAK_RANGE_SQR = 16.0D * 16.0D;

    private static final double WINDOW_RANGE_SQR = 16.0D * 16.0D;

    private static final int WINDOW_CHECK_TICKS = 10;

    private static final int WINDOW_GIVE_UP_TICKS = 100;

    private static final double MIN_DETOUR_NODES = 8.0D;

    private static final double DETOUR_RATIO = 3.0D;

    private final double stopDistanceSqr;

    private final double speed;

    private final int priority;

    private int ticks;

    private int noProgressTicks;

    private int failures;

    private int crowdPushCooldown;

    private int detourCheckCooldown;

    private double closestDistance;

    private int lastRemaining;

    private int windowCooldown;

    private BlockPos window;

    public MoveToTargetAction(double stopDistance, double speed, int priority) {
        this.stopDistanceSqr = stopDistance * stopDistance;
        this.speed = speed;
        this.priority = priority;
    }

    @Override
    public void start(E mob, Blackboard blackboard, CooldownTracker cooldowns) {
        cooldowns.set(CommonBlackboardKeys.PASSIVE_DECISION, 1);
        EntityCompat.setAggressive(mob, true);
        ticks = 0;
        noProgressTicks = 0;
        failures = 0;
        crowdPushCooldown = 0;
        detourCheckCooldown = 0;
        closestDistance = Double.MAX_VALUE;
        lastRemaining = 0;
        windowCooldown = 0;
        window = null;
    }

    @Override
    public ActionOutcome<G> tick(E mob, Blackboard blackboard, CooldownTracker cooldowns) {
        ticks++;

        SurfaceNavigator navigator = mob.getSurfaceNavigator();

        if (mob.getHealth() <= 0 || navigator == null) {
            EntityCompat.setAggressive(mob, false);
            return ActionOutcome.failed();
        }

        EntityLivingBase target = blackboard.get(CommonBlackboardKeys.TARGET);

        if (target == null || !target.isEntityAlive()) {
            return ActionOutcome.failed(PlanFailureReason.FAILED_TARGET_LOST);
        }

        if (mob.getDistanceSq(target) <= stopDistanceSqr && TargetingUtils.hasMeleeLineOfSight(mob, target)) {
            navigator.stop();
            mob.faceTarget(target, 30.0F);
            return ActionOutcome.success();
        }

        updateWindow(mob, target);

        if (window != null) {
            return smashThrough(mob, blackboard, target, navigator);
        }

        switch (navigator.moveTo(new BlockPos(target), GOAL_RADIUS, speed)) {
            case ARRIVED:
                closeIn(mob, target);
                break;
            case UNREACHABLE:
                if (requestBreak(mob, blackboard, target)) {
                    return ActionOutcome.success();
                }

                if (++failures >= MAX_FAILURES) {
                    return ActionOutcome.failed(PlanFailureReason.FAILED_NO_PATH, new BlockPos(mob));
                }

                return ActionOutcome.blocked(PlanFailureReason.FAILED_NO_PATH, new BlockPos(mob));
            case STUCK:
                if (requestBreak(mob, blackboard, target)) {
                    return ActionOutcome.success();
                }

                return ActionOutcome.failed(PlanFailureReason.FAILED_STUCK, new BlockPos(mob));
            case MOVING:
                if (isLongDetour(mob, target, navigator) && requestBreak(mob, blackboard, target)) {
                    return ActionOutcome.success();
                }
                break;
        }

        trackProgress(mob, target, navigator);

        if (crowdPushCooldown > 0) {
            crowdPushCooldown--;
        } else if (noProgressTicks > CROWD_PUSH_TICKS) {
            crowdPushCooldown = CROWD_PUSH_TICKS;
            pushThroughCrowd(mob, target);
        }

        if (noProgressTicks >= HARD_NO_PROGRESS_TICKS || ticks >= MAX_CHASE_TICKS) {
            return ActionOutcome.failed(PlanFailureReason.FAILED_STUCK, new BlockPos(mob));
        }

        return noProgressTicks >= SOFT_NO_PROGRESS_TICKS
            ? ActionOutcome.blocked(PlanFailureReason.FAILED_STUCK, new BlockPos(mob))
            : ActionOutcome.running();
    }

    @Override
    public void stop(E mob, Blackboard blackboard, CooldownTracker cooldowns, ActionStatus reason) {
        SurfaceNavigator navigator = mob.getSurfaceNavigator();

        if (navigator != null) {
            navigator.stop();
        }

        if (!mob.isClinging()) {
            McCompat.setMotion(
                mob,
                new Vec3d(McCompat.motion(mob).x * 0.25D, McCompat.motion(mob).y * 1.0D, McCompat.motion(mob).z * 0.25D)
            );
        }
    }

    @Override
    public boolean isInterruptible() {
        return true;
    }

    @Override
    public int priority() {
        return priority;
    }

    private void updateWindow(E mob, EntityLivingBase target) {
        if (windowCooldown > 0) {
            windowCooldown--;
            return;
        }

        windowCooldown = WINDOW_CHECK_TICKS;
        window = null;

        if (
            !CommonMod.getConfig().aliensSeeThroughGlass || mob.getDistanceSq(target) > WINDOW_RANGE_SQR
                || !(mob.world instanceof WorldServer)
                || !GriefingRules.canEntityGrief(((WorldServer) mob.world), mob)
        ) {
            return;
        }

        WorldServer level = (WorldServer) mob.world;

        BlockPos glass = TargetingUtils.findGlassBetween(mob, target);

        if (glass == null) {
            return;
        }

        IBlockState state = level.getBlockState(glass);
        float hardness = ProtectedBlocks.hardness(state, level, glass);

        if (ModTags.WEAK_BLOCKS.contains(state) && hardness >= 0.0F && hardness <= 50.0F) {
            window = glass;
        }
    }

    private ActionOutcome<G> smashThrough(
        E mob,
        Blackboard blackboard,
        EntityLivingBase target,
        SurfaceNavigator navigator
    ) {
        double reach = mob.width * 0.5D + 2.0D;

        if (
            McCompat.atCenterOf(window)
                .squareDistanceTo(new Vec3d(mob.posX, (mob.posY + mob.height * 0.5D), mob.posZ)) <= reach * reach
        ) {
            blackboard.set(AiKeys.BREAK_TO_TARGET_SCAN, window);
            blackboard.set(AiKeys.BREAK_TO_TARGET_TRIGGER, Boolean.TRUE);
            return ActionOutcome.success();
        }

        SurfaceNavigator.Result progress = navigator.moveTo(inFrontOf(mob, window), GOAL_RADIUS, speed);
        trackProgress(mob, target, navigator);

        if (progress != SurfaceNavigator.Result.MOVING || noProgressTicks >= SOFT_NO_PROGRESS_TICKS) {
            window = null;
            windowCooldown = WINDOW_GIVE_UP_TICKS;
            noProgressTicks = 0;
        }

        return ActionOutcome.running();
    }

    private static BlockPos inFrontOf(AbstractAlienEntity mob, BlockPos window) {
        Vec3d offset = McCompat.eyePosition(mob).subtract(McCompat.atCenterOf(window));
        double x = Math.abs(offset.x);
        double y = Math.abs(offset.y);
        double z = Math.abs(offset.z);

        if (y > x && y > z) {
            return window.add(0, (int) Math.signum(offset.y), 0);
        }

        return x >= z
            ? window.add((int) Math.signum(offset.x), 0, 0)
            : window.add(0, 0, (int) Math.signum(offset.z));
    }

    private void closeIn(E mob, EntityLivingBase target) {
        mob.faceTarget(target, 30.0F);

        if (mob.isClinging() || !mob.onGround || !TargetingUtils.hasMeleeLineOfSight(mob, target)) {
            return;
        }

        Vec3d offset = target.getPositionVector().subtract(mob.getPositionVector());
        Vec3d horizontal = new Vec3d(offset.x, 0.0D, offset.z);
        double distance = horizontal.lengthVector();

        if (distance > 0.4D) {
            Vec3d step = horizontal.scale(Math.min(speed, distance - 0.4D) / distance);
            McCompat.setMotion(mob, step.x, McCompat.motion(mob).y, step.z);
            mob.isAirBorne = true;
        }
    }

    private void trackProgress(E mob, EntityLivingBase target, SurfaceNavigator navigator) {
        float distance = mob.getDistance(target);
        int remaining = navigator.remainingNodes();

        if (distance < closestDistance - 0.25D || remaining > 0 && remaining < lastRemaining) {
            closestDistance = Math.min(closestDistance, distance);
            noProgressTicks = 0;
        } else {
            noProgressTicks++;
        }

        lastRemaining = remaining;
    }

    private boolean isLongDetour(E mob, EntityLivingBase target, SurfaceNavigator navigator) {
        if (detourCheckCooldown > 0) {
            detourCheckCooldown--;
            return false;
        }

        detourCheckCooldown = 10;
        return navigator.remainingNodes() > mob.getDistance(target) * DETOUR_RATIO + MIN_DETOUR_NODES;
    }

    private boolean requestBreak(E mob, Blackboard blackboard, EntityLivingBase target) {
        if (blackboard.has(AiKeys.BREAK_TO_TARGET_TRIGGER)) {
            return true;
        }

        if (mob.getDistanceSq(target) > BREAK_RANGE_SQR) {
            return false;
        }

        BlockPos obstruction = findObstruction(mob, target);

        if (obstruction == null) {
            return false;
        }

        blackboard.set(AiKeys.BREAK_TO_TARGET_SCAN, obstruction);
        blackboard.set(AiKeys.BREAK_TO_TARGET_TRIGGER, Boolean.TRUE);
        return true;
    }

    private BlockPos findObstruction(E mob, EntityLivingBase target) {
        RayTraceResult hit = VecCompat.clip(mob.world, McCompat.eyePosition(mob), McCompat.eyePosition(target));

        if (hit == null) {
            return null;
        }

        BlockPos pos = hit.getBlockPos();
        IBlockState state = mob.world.getBlockState(pos);
        double reach = mob.width * 0.5D + 2.0D;

        return ModTags.WEAK_BLOCKS.contains(state)
            && ProtectedBlocks.hardness(state, mob.world, pos) >= 0.0F
            && McCompat.atCenterOf(pos)
                .squareDistanceTo(new Vec3d(mob.posX, (mob.posY + mob.height * 0.5D), mob.posZ)) <= reach * reach
                    ? pos
                    : null;
    }

    private void pushThroughCrowd(E mob, EntityLivingBase target) {
        Vec3d movement = McCompat.motion(mob);
        List<EntityLivingBase> blockers = mob.world.getEntitiesWithinAABB(
            EntityLivingBase.class,
            mob.getEntityBoundingBox().grow(0.2D).offset(movement.x, 0.0D, movement.z),
            entity -> entity != mob && entity != target && entity.isEntityAlive()
                && !TargetingUtils.isHiveAlly(entity)
        );

        for (EntityLivingBase blocker : blockers) {
            Vec3d away = blocker.getPositionVector().subtract(mob.getPositionVector());
            Vec3d horizontal = new Vec3d(away.x, 0.0D, away.z);

            if (McCompat.lengthSqr(horizontal) > 0.0001D) {
                Vec3d push = horizontal.normalize().scale(0.4D);
                blocker.addVelocity(push.x, 0.05D, push.z);
            }
        }
    }
}
