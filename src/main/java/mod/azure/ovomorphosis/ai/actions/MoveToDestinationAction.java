package mod.azure.ovomorphosis.ai.actions;

import com.azure.azurecortex.api.action.Action;
import com.azure.azurecortex.api.action.ActionOutcome;
import com.azure.azurecortex.api.action.ActionStatus;
import com.azure.azurecortex.api.blackboard.Blackboard;
import com.azure.azurecortex.api.blackboard.CommonBlackboardKeys;
import com.azure.azurecortex.goap.PlanFailureReason;
import com.azure.azurecortex.runtime.CooldownTracker;
import com.azure.azurecortex.util.McCompat;
import mod.azure.azurelib.util.math.Mth;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Vec3d;

import mod.azure.ovomorphosis.ai.crawl.SurfaceNavigator;
import mod.azure.ovomorphosis.entities.AbstractAlienEntity;
import mod.azure.ovomorphosis.util.EntityCompat;

public final class MoveToDestinationAction<E extends AbstractAlienEntity, G> implements Action<E, G> {

    private static final int HARD_NO_PROGRESS_TICKS = 300;

    private static final int SOFT_NO_PROGRESS_TICKS = HARD_NO_PROGRESS_TICKS / 2;

    private static final int MAX_FAILURES = 3;

    private static final double GOAL_RADIUS = 1.0D;

    private final double stopDistanceSqr;

    private final double speed;

    private final int priority;

    private int bestRemaining;

    private int noProgressTicks;

    private int failures;

    private BlockPos lastDestination;

    public MoveToDestinationAction(double stopDistance, double speed, int priority) {
        this.stopDistanceSqr = stopDistance * stopDistance;
        this.speed = speed;
        this.priority = priority;
    }

    @Override
    public void start(E mob, Blackboard blackboard, CooldownTracker cooldowns) {
        cooldowns.set(CommonBlackboardKeys.PASSIVE_DECISION, 1);
        EntityCompat.setAggressive(mob, true);
        lastDestination = null;
        resetProgress();
    }

    @Override
    public ActionOutcome<G> tick(E mob, Blackboard blackboard, CooldownTracker cooldowns) {
        BlockPos destination = blackboard.get(CommonBlackboardKeys.DESTINATION);
        SurfaceNavigator navigator = mob.getSurfaceNavigator();

        if (mob.getHealth() <= 0 || destination == null || navigator == null) {
            EntityCompat.setAggressive(mob, false);
            return ActionOutcome.failed();
        }

        if (!destination.equals(lastDestination)) {
            lastDestination = destination;
            resetProgress();
        }

        if (
            mob.getDistanceSq(
                McCompat.atBottomCenterOf(destination).x,
                McCompat.atBottomCenterOf(destination).y,
                McCompat.atBottomCenterOf(destination).z
            ) <= stopDistanceSqr
        ) {
            navigator.stop();
            return ActionOutcome.success();
        }

        switch (navigator.moveTo(destination, GOAL_RADIUS, speed)) {
            case ARRIVED:
                faceDestination(mob, destination);
                return ActionOutcome.success();
            case UNREACHABLE:
                if (++failures >= MAX_FAILURES) {
                    return ActionOutcome.failed(PlanFailureReason.FAILED_NO_PATH, new BlockPos(mob));
                }
                break;
            case STUCK:
                return ActionOutcome.failed(PlanFailureReason.FAILED_STUCK, new BlockPos(mob));
            case MOVING:
                trackProgress(navigator);
                break;
        }

        if (noProgressTicks >= HARD_NO_PROGRESS_TICKS) {
            return ActionOutcome.failed(PlanFailureReason.FAILED_STUCK, new BlockPos(mob));
        }

        return noProgressTicks >= SOFT_NO_PROGRESS_TICKS
            ? ActionOutcome.blocked(PlanFailureReason.FAILED_STUCK, new BlockPos(mob))
            : ActionOutcome.running();
    }

    @Override
    public void stop(E mob, Blackboard blackboard, CooldownTracker cooldowns, ActionStatus reason) {
        if (reason == ActionStatus.SUCCESS || reason == ActionStatus.FAILURE) {
            blackboard.remove(CommonBlackboardKeys.DESTINATION);
        }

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

    private void resetProgress() {
        bestRemaining = Integer.MAX_VALUE;
        noProgressTicks = 0;
        failures = 0;
    }

    private void trackProgress(SurfaceNavigator navigator) {
        int remaining = navigator.remainingNodes();

        if (remaining > 0 && remaining != bestRemaining) {
            bestRemaining = remaining;
            noProgressTicks = 0;
        } else {
            noProgressTicks++;
        }
    }

    private void faceDestination(E mob, BlockPos destination) {
        double dx = destination.getX() + 0.5D - mob.posX;
        double dz = destination.getZ() + 0.5D - mob.posZ;

        if (dx * dx + dz * dz < 0.01D) {
            return;
        }

        float yaw = (float) (Math.atan2(dz, dx) * Mth.RAD_TO_DEG) - 90.0F;
        mob.rotationYaw = yaw;
        mob.renderYawOffset = yaw;
        mob.rotationYawHead = yaw;
    }
}
