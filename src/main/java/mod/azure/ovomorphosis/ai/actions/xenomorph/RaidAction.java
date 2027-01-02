package mod.azure.ovomorphosis.ai.actions.xenomorph;

import com.azure.azurecortex.api.action.Action;
import com.azure.azurecortex.api.action.ActionOutcome;
import com.azure.azurecortex.api.action.ActionStatus;
import com.azure.azurecortex.api.blackboard.Blackboard;
import com.azure.azurecortex.api.blackboard.CommonBlackboardKeys;
import com.azure.azurecortex.runtime.CooldownTracker;
import net.minecraft.entity.EntityLivingBase;
import net.minecraft.util.math.BlockPos;
import net.minecraft.world.WorldServer;

import javax.annotation.Nullable;

import mod.azure.ovomorphosis.CommonMod;
import mod.azure.ovomorphosis.ai.core.AiKeys;
import mod.azure.ovomorphosis.ai.goap.AiGoalType;
import mod.azure.ovomorphosis.ai.hive.HiveMarch;
import mod.azure.ovomorphosis.ai.hive.HiveRaid;
import mod.azure.ovomorphosis.ai.util.HiveMemory;
import mod.azure.ovomorphosis.ai.util.TargetingUtils;
import mod.azure.ovomorphosis.entities.AbstractAlienEntity;
import mod.azure.ovomorphosis.util.EntityCompat;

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
        EntityCompat.setAggressive(mob, true);
        staging = null;
        staged = false;
        march.reset();
    }

    @Override
    public ActionOutcome<AiGoalType> tick(E mob, Blackboard blackboard, CooldownTracker cooldowns) {
        HiveMemory hive = blackboard.get(AiKeys.HIVE_MEMORY);

        if (
            mob.getHealth() <= 0 || hive == null || mob.getSurfaceNavigator() == null
                || !(mob.world instanceof WorldServer)
        ) {
            return ActionOutcome.failed();
        }

        WorldServer level = (WorldServer) mob.world;

        if (march.isInVent()) {
            march.crawl(mob);
            return ActionOutcome.running();
        }

        HiveRaid raid = mob.getRaid();
        EntityLivingBase target = raid == null ? null : raid.getTarget();

        if (target == null) {
            return ActionOutcome.success();
        }

        if (!staged) {
            if (staging == null || staging.distanceSq(new BlockPos(target)) > STAGING_LEASH_SQR) {
                staging = raid.findStagingPoint(mob, level, hive);
                march.reset();
            }

            staged = staging == null || raid.isCommitted() || mob.getDistanceSq(target) <= STAGED_RANGE_SQR
                || mob.getRevengeTarget() == target;
        }

        if (staged && engage(mob, blackboard, target, ENGAGE_RANGE)) {
            return ActionOutcome.success();
        }

        HiveMarch.Progress progress = march.advance(
            mob,
            level,
            hive,
            staged ? new BlockPos(target) : staging,
            speed,
            raid.getAvoidedPlaces(hive, level.getTotalWorldTime())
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
            raid.dismiss(mob.getUniqueID());
        }

        return ActionOutcome.success();
    }

    @Override
    public void stop(E mob, Blackboard blackboard, CooldownTracker cooldowns, ActionStatus reason) {
        march.leaveVent(mob);
        EntityCompat.setAggressive(mob, false);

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

    private boolean engage(E mob, Blackboard blackboard, EntityLivingBase target, double range) {
        if (mob.getDistanceSq(target) > range * range || !TargetingUtils.validTarget(mob).test(target)) {
            return false;
        }

        blackboard.set(CommonBlackboardKeys.TARGET, target);
        return true;
    }
}
