package mod.azure.ovomorphosis.ai.actions.xenomorph;

import com.azure.azurecortex.api.action.Action;
import com.azure.azurecortex.api.action.ActionOutcome;
import com.azure.azurecortex.api.action.ActionStatus;
import com.azure.azurecortex.api.blackboard.Blackboard;
import com.azure.azurecortex.api.blackboard.CommonBlackboardKeys;
import com.azure.azurecortex.runtime.CooldownTracker;
import net.minecraft.server.level.ServerLevel;

import java.util.List;

import mod.azure.ovomorphosis.ai.core.AiKeys;
import mod.azure.ovomorphosis.ai.goap.AiGoalType;
import mod.azure.ovomorphosis.ai.hive.HiveMarch;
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

        var center = hive.getDomeCenter().orElse(null);

        if (center == null || !hive.migration().isMigrant(mob, hive, level.getGameTime())) {
            return ActionOutcome.success();
        }

        var former = OvomorphosisSavedData.findRecord(level, hive.migration().getFormer());
        var leaving = former != null && former.getDomeCenter()
            .filter(nest -> nest.distSqr(mob.blockPosition()) <= FORMER_RANGE_SQR)
            .isPresent();
        var progress = march.advance(
            mob,
            level,
            leaving ? former : hive,
            center,
            speed,
            former == null ? List.of() : former.losses().getKillZones(level.getGameTime())
        );

        if (progress == HiveMarch.Progress.MOVING) {
            return ActionOutcome.running();
        }

        if (progress == HiveMarch.Progress.LOST) {
            hive.migration().leaveBehind(mob.getUUID());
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
