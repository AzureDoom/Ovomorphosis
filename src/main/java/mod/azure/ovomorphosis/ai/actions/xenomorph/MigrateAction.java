package mod.azure.ovomorphosis.ai.actions.xenomorph;

import com.azure.azurecortex.api.action.Action;
import com.azure.azurecortex.api.action.ActionOutcome;
import com.azure.azurecortex.api.action.ActionStatus;
import com.azure.azurecortex.api.blackboard.Blackboard;
import com.azure.azurecortex.api.blackboard.CommonBlackboardKeys;
import com.azure.azurecortex.runtime.CooldownTracker;
import com.google.common.collect.ImmutableList;
import net.minecraft.util.math.BlockPos;
import net.minecraft.world.WorldServer;

import mod.azure.ovomorphosis.ai.core.AiKeys;
import mod.azure.ovomorphosis.ai.goap.AiGoalType;
import mod.azure.ovomorphosis.ai.hive.HiveMarch;
import mod.azure.ovomorphosis.ai.util.HiveMemory;
import mod.azure.ovomorphosis.data.OvomorphosisSavedData;
import mod.azure.ovomorphosis.entities.AbstractAlienEntity;

public final class MigrateAction<E extends AbstractAlienEntity> implements Action<E, AiGoalType> {

    private static final double FORMER_RANGE_SQR = 80.0D * 80.0D;

    private final int priority;

    private final double speed;

    private final HiveMarch march = new HiveMarch();

    public MigrateAction(int priority, double speed) {
        this.priority = priority;
        this.speed = speed;
    }

    @Override
    public void start(E mob, Blackboard blackboard, CooldownTracker cooldowns) {
        cooldowns.set(CommonBlackboardKeys.PASSIVE_DECISION, 1);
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

        BlockPos center = hive.getDomeCenter().orElse(null);

        if (center == null || !hive.migration().isMigrant(mob, hive, level.getTotalWorldTime())) {
            return ActionOutcome.success();
        }

        HiveMemory former = OvomorphosisSavedData.findRecord(level, hive.migration().getFormer());
        boolean leaving = former != null && former.getDomeCenter()
            .filter(nest -> nest.distanceSq(new BlockPos(mob)) <= FORMER_RANGE_SQR)
            .isPresent();
        HiveMarch.Progress progress = march.advance(
            mob,
            level,
            leaving ? former : hive,
            center,
            speed,
            former == null ? ImmutableList.of() : former.losses().getKillZones(level.getTotalWorldTime())
        );

        if (progress == HiveMarch.Progress.MOVING) {
            return ActionOutcome.running();
        }

        if (progress == HiveMarch.Progress.LOST) {
            hive.migration().leaveBehind(mob.getUniqueID());
        }

        return ActionOutcome.success();
    }

    @Override
    public void stop(E mob, Blackboard blackboard, CooldownTracker cooldowns, ActionStatus reason) {
        march.leaveVent(mob);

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
}
