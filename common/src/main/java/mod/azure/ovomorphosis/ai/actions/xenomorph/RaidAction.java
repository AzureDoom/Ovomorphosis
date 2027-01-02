package mod.azure.ovomorphosis.ai.actions.xenomorph;

import com.azure.azurecortex.api.action.Action;
import com.azure.azurecortex.api.action.ActionOutcome;
import com.azure.azurecortex.api.action.ActionStatus;
import com.azure.azurecortex.api.blackboard.Blackboard;
import com.azure.azurecortex.api.blackboard.CommonBlackboardKeys;
import com.azure.azurecortex.runtime.CooldownTracker;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.LivingEntity;
import org.jetbrains.annotations.Nullable;

import mod.azure.ovomorphosis.CommonMod;
import mod.azure.ovomorphosis.ai.core.AiKeys;
import mod.azure.ovomorphosis.ai.goap.AiGoalType;
import mod.azure.ovomorphosis.ai.hive.HiveMarch;
import mod.azure.ovomorphosis.ai.util.TargetingUtils;
import mod.azure.ovomorphosis.entities.AbstractAlienEntity;

public final class RaidAction<E extends AbstractAlienEntity> implements Action<E, AiGoalType> {

    private static final double ENGAGE_RANGE = 24.0D;

    private static final double STAGED_RANGE_SQR = 28.0D * 28.0D;

    private static final double STAGING_LEASH_SQR = 40.0D * 40.0D;

    private final int priority;

    private final double speed;

    private final HiveMarch march = new HiveMarch();

    private @Nullable BlockPos staging;

    private boolean staged;

    public RaidAction(int priority, double speed) {
        this.priority = priority;
        this.speed = speed;
    }

    @Override
    public void start(E mob, Blackboard blackboard, CooldownTracker cooldowns) {
        cooldowns.set(CommonBlackboardKeys.PASSIVE_DECISION, 1);
        mob.setAggressive(true);
        staging = null;
        staged = false;
        march.reset();
    }

    @Override
    public ActionOutcome<AiGoalType> tick(E mob, Blackboard blackboard, CooldownTracker cooldowns) {
        var hive = blackboard.get(AiKeys.HIVE_MEMORY);

        if (
            mob.getHealth() <= 0 || hive == null || mob.getSurfaceNavigator() == null
                || !(mob.level() instanceof ServerLevel level)
        ) {
            return ActionOutcome.failed();
        }

        if (march.isInVent()) {
            march.crawl(mob);
            return ActionOutcome.running();
        }

        var raid = mob.getRaid();
        var target = raid == null ? null : raid.getTarget();

        if (target == null) {
            return ActionOutcome.success();
        }

        if (!staged) {
            if (staging == null || staging.distSqr(target.blockPosition()) > STAGING_LEASH_SQR) {
                staging = raid.findStagingPoint(mob, level, hive);
                march.reset();
            }

            staged = staging == null || raid.isCommitted() || mob.distanceToSqr(target) <= STAGED_RANGE_SQR
                || mob.getLastHurtByMob() == target;
        }

        if (staged && engage(mob, blackboard, target, ENGAGE_RANGE)) {
            return ActionOutcome.success();
        }

        var progress = march.advance(
            mob,
            level,
            hive,
            staged ? target.blockPosition() : staging,
            speed,
            raid.getAvoidedPlaces(hive, level.getGameTime())
        );

        if (progress == HiveMarch.Progress.MOVING) {
            return ActionOutcome.running();
        }

        if (!staged) {
            staged = true;
            march.reset();
            return ActionOutcome.running();
        }

        if (
            !engage(
                mob,
                blackboard,
                target,
                CommonMod.getConfig().entityConfigs.xenomorphConfigs.xenoHostileRange
            )
        ) {
            raid.dismiss(mob.getUUID());
        }

        return ActionOutcome.success();
    }

    @Override
    public void stop(E mob, Blackboard blackboard, CooldownTracker cooldowns, ActionStatus reason) {
        march.leaveVent(mob);
        mob.setAggressive(false);

        if (mob.getSurfaceNavigator() != null) {
            mob.getSurfaceNavigator().stop();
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

    private boolean engage(E mob, Blackboard blackboard, LivingEntity target, double range) {
        if (mob.distanceToSqr(target) > range * range || !TargetingUtils.validTarget(mob).test(target)) {
            return false;
        }

        blackboard.set(CommonBlackboardKeys.TARGET, target);
        return true;
    }
}
