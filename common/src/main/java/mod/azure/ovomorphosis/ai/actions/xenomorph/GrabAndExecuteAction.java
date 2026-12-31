package mod.azure.ovomorphosis.ai.actions.xenomorph;

import com.azure.azurecortex.api.action.Action;
import com.azure.azurecortex.api.action.ActionOutcome;
import com.azure.azurecortex.api.action.ActionStatus;
import com.azure.azurecortex.api.blackboard.Blackboard;
import com.azure.azurecortex.api.blackboard.CommonBlackboardKeys;
import com.azure.azurecortex.goap.PlanFailureReason;
import com.azure.azurecortex.runtime.CooldownTracker;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.phys.Vec3;

import java.util.function.Consumer;

import mod.azure.ovomorphosis.ai.core.AiKeys;
import mod.azure.ovomorphosis.ai.util.TargetingUtils;
import mod.azure.ovomorphosis.entities.xenomorph.XenomorphEntity;

public final class GrabAndExecuteAction<E extends XenomorphEntity, G> implements Action<E, G> {

    private static final int HOLD_DURATION_TICKS = 200;

    private static final int EXECUTE_START_TICK = 110;

    private static final int LIFT_TICK = EXECUTE_START_TICK + 12;

    private static final int KILL_TICK = EXECUTE_START_TICK + 78;

    private final int priority;

    private final Consumer<E> holdAnimation;

    private final Consumer<E> executeAnimation;

    private final Consumer<E> stopAnimation;

    private LivingEntity target;

    private int holdTicks = 0;

    private boolean grabbed = false;

    private boolean killed = false;

    public GrabAndExecuteAction(
        int priority,
        Consumer<E> holdAnimation,
        Consumer<E> executeAnimation,
        Consumer<E> stopAnimation
    ) {
        this.priority = priority;
        this.holdAnimation = holdAnimation;
        this.executeAnimation = executeAnimation;
        this.stopAnimation = stopAnimation;
    }

    @Override
    public void start(E mob, Blackboard blackboard, CooldownTracker cooldowns) {
        cooldowns.set(CommonBlackboardKeys.PASSIVE_DECISION, 1);
        holdTicks = 0;
        grabbed = false;
        killed = false;
        target = blackboard.get(CommonBlackboardKeys.TARGET);
        mob.setAggressive(true);
        mob.setIsExecuting(false);
    }

    @Override
    public ActionOutcome<G> tick(E mob, Blackboard blackboard, CooldownTracker cooldowns) {
        if (mob.getHealth() <= 0) {
            return ActionOutcome.failed();
        }

        if (killed) {
            holdTicks++;
            mob.setDeltaMovement(0.0D, mob.getDeltaMovement().y, 0.0D);
            return holdTicks >= HOLD_DURATION_TICKS ? ActionOutcome.success() : ActionOutcome.running();
        }

        if (target == null || !target.isAlive()) {
            return ActionOutcome.success();
        }

        if (!grabbed) {
            if (!TargetingUtils.isInAttackRange(mob, target, 1.5D)) {
                return ActionOutcome.failed(PlanFailureReason.FAILED_PRECONDITION);
            }

            if (!TargetingUtils.hasMeleeLineOfSight(mob, target)) {
                return ActionOutcome.failed(PlanFailureReason.FAILED_BLOCKED);
            }

            mob.faceTarget(target, 180.0F);
            target.startRiding(mob, true, true);
            target.setSpeed(0.0f);
            grabbed = true;
            holdAnimation.accept(mob);
        }

        holdTicks++;

        if (target.getVehicle() == mob) {
            target.setDeltaMovement(Vec3.ZERO);
        } else {
            return ActionOutcome.failed(PlanFailureReason.FAILED_PRECONDITION);
        }

        if (holdTicks == EXECUTE_START_TICK) {
            executeAnimation.accept(mob);
        }

        if (holdTicks == LIFT_TICK) {
            mob.setIsExecuting(true);
        }

        if (holdTicks >= KILL_TICK) {
            target.stopRiding();
            if (mob.level() instanceof ServerLevel serverLevel)
                target.kill(serverLevel);
            cooldowns.set(AiKeys.GRAB_COOLDOWN, 200);
            killed = true;
        }

        return ActionOutcome.running();
    }

    @Override
    public void stop(E mob, Blackboard blackboard, CooldownTracker cooldowns, ActionStatus reason) {
        if (grabbed) {
            stopAnimation.accept(mob);
        }

        holdTicks = 0;
        grabbed = false;
        killed = false;

        if (target != null && target.getVehicle() == mob) {
            target.stopRiding();
        }
        mob.setIsExecuting(false);
    }

    @Override
    public boolean isInterruptible() {
        return !grabbed;
    }

    @Override
    public int priority() {
        return priority;
    }
}
