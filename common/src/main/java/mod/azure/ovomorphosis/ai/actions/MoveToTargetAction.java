package mod.azure.ovomorphosis.ai.actions;

import com.azure.azurecortex.api.action.Action;
import com.azure.azurecortex.api.action.ActionOutcome;
import com.azure.azurecortex.api.action.ActionStatus;
import com.azure.azurecortex.api.blackboard.Blackboard;
import com.azure.azurecortex.api.blackboard.CommonBlackboardKeys;
import com.azure.azurecortex.goap.PlanFailureReason;
import com.azure.azurecortex.runtime.CooldownTracker;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;

import mod.azure.ovomorphosis.CommonMod;
import mod.azure.ovomorphosis.ai.core.AiKeys;
import mod.azure.ovomorphosis.ai.crawl.SurfaceNavigator;
import mod.azure.ovomorphosis.ai.util.TargetingUtils;
import mod.azure.ovomorphosis.entities.AbstractAlienEntity;
import mod.azure.ovomorphosis.services.XenoServices;
import mod.azure.ovomorphosis.util.ModTags;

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
        mob.setAggressive(true);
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

        var navigator = mob.getSurfaceNavigator();

        if (mob.getHealth() <= 0 || navigator == null) {
            mob.setAggressive(false);
            return ActionOutcome.failed();
        }

        var target = blackboard.get(CommonBlackboardKeys.TARGET);

        if (target == null || !target.isAlive()) {
            return ActionOutcome.failed(PlanFailureReason.FAILED_TARGET_LOST);
        }

        if (mob.distanceToSqr(target) <= stopDistanceSqr && TargetingUtils.hasMeleeLineOfSight(mob, target)) {
            navigator.stop();
            mob.faceTarget(target, 30.0F);
            return ActionOutcome.success();
        }

        updateWindow(mob, target);

        if (window != null) {
            return smashThrough(mob, blackboard, target, navigator);
        }

        switch (navigator.moveTo(target.blockPosition(), GOAL_RADIUS, speed)) {
            case ARRIVED -> closeIn(mob, target);
            case UNREACHABLE -> {
                if (requestBreak(mob, blackboard, target)) {
                    return ActionOutcome.success();
                }

                if (++failures >= MAX_FAILURES) {
                    return ActionOutcome.failed(PlanFailureReason.FAILED_NO_PATH, mob.blockPosition());
                }

                return ActionOutcome.blocked(PlanFailureReason.FAILED_NO_PATH, mob.blockPosition());
            }
            case STUCK -> {
                if (requestBreak(mob, blackboard, target)) {
                    return ActionOutcome.success();
                }

                return ActionOutcome.failed(PlanFailureReason.FAILED_STUCK, mob.blockPosition());
            }
            case MOVING -> {
                if (isLongDetour(mob, target, navigator) && requestBreak(mob, blackboard, target)) {
                    return ActionOutcome.success();
                }
            }
        }

        trackProgress(mob, target, navigator);

        if (crowdPushCooldown > 0) {
            crowdPushCooldown--;
        } else if (noProgressTicks > CROWD_PUSH_TICKS) {
            crowdPushCooldown = CROWD_PUSH_TICKS;
            pushThroughCrowd(mob, target);
        }

        if (noProgressTicks >= HARD_NO_PROGRESS_TICKS || ticks >= MAX_CHASE_TICKS) {
            return ActionOutcome.failed(PlanFailureReason.FAILED_STUCK, mob.blockPosition());
        }

        return noProgressTicks >= SOFT_NO_PROGRESS_TICKS
            ? ActionOutcome.blocked(PlanFailureReason.FAILED_STUCK, mob.blockPosition())
            : ActionOutcome.running();
    }

    @Override
    public void stop(E mob, Blackboard blackboard, CooldownTracker cooldowns, ActionStatus reason) {
        var navigator = mob.getSurfaceNavigator();

        if (navigator != null) {
            navigator.stop();
        }

        if (!mob.isClinging()) {
            mob.setDeltaMovement(mob.getDeltaMovement().multiply(0.25D, 1.0D, 0.25D));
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

    private void updateWindow(E mob, LivingEntity target) {
        if (windowCooldown > 0) {
            windowCooldown--;
            return;
        }

        windowCooldown = WINDOW_CHECK_TICKS;
        window = null;

        if (
            !CommonMod.getConfig().aliensSeeThroughGlass || mob.distanceToSqr(target) > WINDOW_RANGE_SQR
                || !(mob.level() instanceof ServerLevel level)
                || !XenoServices.COMMON_REGISTRY.canEntityGrief(level, mob)
        ) {
            return;
        }

        var glass = TargetingUtils.findGlassBetween(mob, target);

        if (glass == null) {
            return;
        }

        var state = level.getBlockState(glass);
        var hardness = state.getDestroySpeed(level, glass);

        if (state.is(ModTags.WEAK_BLOCKS) && hardness >= 0.0F && hardness <= 50.0F) {
            window = glass;
        }
    }

    private ActionOutcome<G> smashThrough(
        E mob,
        Blackboard blackboard,
        LivingEntity target,
        SurfaceNavigator navigator
    ) {
        var reach = mob.getBbWidth() * 0.5D + 2.0D;

        if (Vec3.atCenterOf(window).distanceToSqr(mob.getX(), mob.getY(0.5D), mob.getZ()) <= reach * reach) {
            blackboard.set(AiKeys.BREAK_TO_TARGET_SCAN, window);
            blackboard.set(AiKeys.BREAK_TO_TARGET_TRIGGER, Boolean.TRUE);
            return ActionOutcome.success();
        }

        var progress = navigator.moveTo(inFrontOf(mob, window), GOAL_RADIUS, speed);
        trackProgress(mob, target, navigator);

        if (progress != SurfaceNavigator.Result.MOVING || noProgressTicks >= SOFT_NO_PROGRESS_TICKS) {
            window = null;
            windowCooldown = WINDOW_GIVE_UP_TICKS;
            noProgressTicks = 0;
        }

        return ActionOutcome.running();
    }

    private static BlockPos inFrontOf(AbstractAlienEntity mob, BlockPos window) {
        var offset = mob.getEyePosition().subtract(Vec3.atCenterOf(window));
        var x = Math.abs(offset.x);
        var y = Math.abs(offset.y);
        var z = Math.abs(offset.z);

        if (y > x && y > z) {
            return window.offset(0, (int) Math.signum(offset.y), 0);
        }

        return x >= z
            ? window.offset((int) Math.signum(offset.x), 0, 0)
            : window.offset(0, 0, (int) Math.signum(offset.z));
    }

    private void closeIn(E mob, LivingEntity target) {
        mob.faceTarget(target, 30.0F);

        if (mob.isClinging() || !mob.onGround() || !TargetingUtils.hasMeleeLineOfSight(mob, target)) {
            return;
        }

        var offset = target.position().subtract(mob.position());
        var horizontal = new Vec3(offset.x, 0.0D, offset.z);
        var distance = horizontal.length();

        if (distance > 0.4D) {
            var step = horizontal.scale(Math.min(speed, distance - 0.4D) / distance);
            mob.setDeltaMovement(step.x, mob.getDeltaMovement().y, step.z);
            mob.hasImpulse = true;
        }
    }

    private void trackProgress(E mob, LivingEntity target, SurfaceNavigator navigator) {
        var distance = mob.distanceTo(target);
        var remaining = navigator.remainingNodes();

        if (distance < closestDistance - 0.25D || remaining > 0 && remaining < lastRemaining) {
            closestDistance = Math.min(closestDistance, distance);
            noProgressTicks = 0;
        } else {
            noProgressTicks++;
        }

        lastRemaining = remaining;
    }

    private boolean isLongDetour(E mob, LivingEntity target, SurfaceNavigator navigator) {
        if (detourCheckCooldown > 0) {
            detourCheckCooldown--;
            return false;
        }

        detourCheckCooldown = 10;
        return navigator.remainingNodes() > mob.distanceTo(target) * DETOUR_RATIO + MIN_DETOUR_NODES;
    }

    private boolean requestBreak(E mob, Blackboard blackboard, LivingEntity target) {
        if (blackboard.has(AiKeys.BREAK_TO_TARGET_TRIGGER)) {
            return true;
        }

        if (mob.distanceToSqr(target) > BREAK_RANGE_SQR) {
            return false;
        }

        var obstruction = findObstruction(mob, target);

        if (obstruction == null) {
            return false;
        }

        blackboard.set(AiKeys.BREAK_TO_TARGET_SCAN, obstruction);
        blackboard.set(AiKeys.BREAK_TO_TARGET_TRIGGER, Boolean.TRUE);
        return true;
    }

    private BlockPos findObstruction(E mob, LivingEntity target) {
        var hit = mob.level()
            .clip(
                new ClipContext(
                    mob.getEyePosition(),
                    target.getEyePosition(),
                    ClipContext.Block.COLLIDER,
                    ClipContext.Fluid.NONE,
                    mob
                )
            );

        if (hit.getType() != HitResult.Type.BLOCK) {
            return null;
        }

        var pos = hit.getBlockPos();
        var state = mob.level().getBlockState(pos);
        var reach = mob.getBbWidth() * 0.5D + 2.0D;

        return state.is(ModTags.WEAK_BLOCKS)
            && state.getDestroySpeed(mob.level(), pos) >= 0.0F
            && Vec3.atCenterOf(pos).distanceToSqr(mob.getX(), mob.getY(0.5D), mob.getZ()) <= reach * reach
                ? pos
                : null;
    }

    private void pushThroughCrowd(E mob, LivingEntity target) {
        var movement = mob.getDeltaMovement();
        var blockers = mob.level()
            .getEntitiesOfClass(
                LivingEntity.class,
                mob.getBoundingBox().inflate(0.2D).move(movement.x, 0.0D, movement.z),
                entity -> entity != mob && entity != target && entity.isAlive()
                    && !TargetingUtils.isHiveAlly(entity)
            );

        for (var blocker : blockers) {
            var away = blocker.position().subtract(mob.position());
            var horizontal = new Vec3(away.x, 0.0D, away.z);

            if (horizontal.lengthSqr() > 0.0001D) {
                var push = horizontal.normalize().scale(0.4D);
                blocker.push(push.x, 0.05D, push.z);
            }
        }
    }
}
