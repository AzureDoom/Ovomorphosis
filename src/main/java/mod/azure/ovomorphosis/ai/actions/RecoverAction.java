package mod.azure.ovomorphosis.ai.actions;

import com.azure.azurecortex.api.action.Action;
import com.azure.azurecortex.api.action.ActionOutcome;
import com.azure.azurecortex.api.action.ActionStatus;
import com.azure.azurecortex.api.blackboard.Blackboard;
import com.azure.azurecortex.api.blackboard.CommonBlackboardKeys;
import com.azure.azurecortex.runtime.CooldownTracker;
import net.minecraft.entity.EntityLivingBase;
import net.minecraft.util.math.BlockPos;
import net.minecraft.world.World;

import javax.annotation.Nullable;

import mod.azure.ovomorphosis.ai.core.AiKeys;
import mod.azure.ovomorphosis.ai.goap.AiGoalType;
import mod.azure.ovomorphosis.ai.hive.HiveTravel;
import mod.azure.ovomorphosis.ai.util.HiveMemory;
import mod.azure.ovomorphosis.entities.AbstractAlienEntity;
import mod.azure.ovomorphosis.util.EntityCompat;

public final class RecoverAction<E extends AbstractAlienEntity> implements Action<E, AiGoalType> {

    public static final float RECOVERED_HEALTH_FRACTION = 0.7F;

    private static final float CRITICAL_HEALTH_FRACTION = 0.15F;

    private static final float HEAL_FRACTION = 0.01F;

    private static final int HEAL_INTERVAL = 20;

    private static final int MAX_HAVEN_LIGHT = 4;

    private static final double HAVEN_RANGE = 128.0D;

    private static final double REST_RADIUS = 2.0D;

    private static final double THREAT_RANGE_SQR = 6.0D * 6.0D;

    private static final int RECENT_HURT_TICKS = 40;

    private static final int CORNERED_TICKS = 200;

    private static final int MAX_FAILURES = 4;

    private static final int MAX_TRAVEL_TICKS = 2400;

    private final int priority;

    private final double speed;

    private final HiveTravel travel = new HiveTravel();

    private @Nullable BlockPos haven;

    private boolean settled;

    private int ticks;

    private int failures;

    public RecoverAction(int priority, double speed) {
        this.priority = priority;
        this.speed = speed;
    }

    public static boolean isCritical(EntityLivingBase mob) {
        return mob.getHealth() <= mob.getMaxHealth() * CRITICAL_HEALTH_FRACTION;
    }

    public static boolean isRecovered(EntityLivingBase mob) {
        return mob.getHealth() >= mob.getMaxHealth() * RECOVERED_HEALTH_FRACTION;
    }

    public static boolean canRest(EntityLivingBase mob, CooldownTracker cooldowns) {
        return !isRecovered(mob) && cooldowns.ready(AiKeys.CORNERED_COOLDOWN);
    }

    @Override
    public void start(E mob, Blackboard blackboard, CooldownTracker cooldowns) {
        cooldowns.set(CommonBlackboardKeys.PASSIVE_DECISION, 1);
        blackboard.remove(CommonBlackboardKeys.DESTINATION);
        EntityCompat.setAggressive(mob, false);
        travel.reset();
        ticks = 0;
        failures = 0;
        haven = findHaven(mob, blackboard.get(AiKeys.HIVE_MEMORY));
        settled = haven == null;
    }

    @Override
    public ActionOutcome<AiGoalType> tick(E mob, Blackboard blackboard, CooldownTracker cooldowns) {
        if (mob.getHealth() <= 0 || mob.getSurfaceNavigator() == null) {
            return ActionOutcome.failed();
        }

        ticks++;

        if (travel.isInVent()) {
            travel.crawl(mob);
            return ActionOutcome.running();
        }

        Object goal = blackboard.get(CommonBlackboardKeys.ACTIVE_GOAL_TYPE);

        if (isRecovered(mob) || goal != AiGoalType.RETREAT_TO_RESIN && !isCritical(mob)) {
            return ActionOutcome.success();
        }

        if (settled) {
            if (isCornered(mob, blackboard.get(CommonBlackboardKeys.TARGET))) {
                cooldowns.set(AiKeys.CORNERED_COOLDOWN, CORNERED_TICKS);
                return ActionOutcome.success();
            }

            if (ticks % HEAL_INTERVAL == 0) {
                mob.heal(mob.getMaxHealth() * HEAL_FRACTION);
            }

            return ActionOutcome.running();
        }

        HiveMemory hive = blackboard.get(AiKeys.HIVE_MEMORY);

        if (hive == null || haven == null || ticks > MAX_TRAVEL_TICKS) {
            settle(mob);
            return ActionOutcome.running();
        }

        switch (travel.moveTo(mob, hive, haven, REST_RADIUS, speed, null)) {
            case ARRIVED:
                settle(mob);
                break;
            case UNREACHABLE:
            case STUCK:
                if (++failures >= MAX_FAILURES) {
                    settle(mob);
                }
                break;
            case MOVING:
                break;
        }

        return ActionOutcome.running();
    }

    @Override
    public void stop(E mob, Blackboard blackboard, CooldownTracker cooldowns, ActionStatus reason) {
        travel.leaveVent(mob);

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

    private void settle(E mob) {
        settled = true;
        mob.getSurfaceNavigator().stop();
    }

    private static boolean isCornered(AbstractAlienEntity mob, @Nullable EntityLivingBase target) {
        if (
            target != null && target.isEntityAlive() && mob.getDistanceSq(target) <= THREAT_RANGE_SQR
                && mob.canEntityBeSeen(target)
        ) {
            return true;
        }

        EntityLivingBase attacker = mob.getRevengeTarget();
        return attacker != null && attacker.isEntityAlive()
            && mob.ticksExisted - mob.getRevengeTimer() < RECENT_HURT_TICKS;
    }

    private static @Nullable BlockPos findHaven(AbstractAlienEntity mob, @Nullable HiveMemory hive) {
        if (hive == null) {
            return null;
        }

        World level = mob.world;
        BlockPos position = new BlockPos(mob);
        return hive.findNearestDarkOwnedWebCross(level, position, HAVEN_RANGE, MAX_HAVEN_LIGHT)
            .orElseGet(() -> hive.findNearestOwnedWebCross(level, position, HAVEN_RANGE).orElse(null));
    }
}
