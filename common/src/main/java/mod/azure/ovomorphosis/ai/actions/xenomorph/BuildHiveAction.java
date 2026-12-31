package mod.azure.ovomorphosis.ai.actions.xenomorph;

import com.azure.azurecortex.api.action.Action;
import com.azure.azurecortex.api.action.ActionOutcome;
import com.azure.azurecortex.api.action.ActionStatus;
import com.azure.azurecortex.api.blackboard.Blackboard;
import com.azure.azurecortex.api.blackboard.CommonBlackboardKeys;
import com.azure.azurecortex.goap.PlanFailureReason;
import com.azure.azurecortex.runtime.CooldownTracker;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.util.Mth;
import net.minecraft.world.SimpleContainer;
import net.minecraft.world.phys.Vec3;
import org.jetbrains.annotations.Nullable;

import java.util.function.Consumer;

import mod.azure.ovomorphosis.CommonMod;
import mod.azure.ovomorphosis.ai.core.AiKeys;
import mod.azure.ovomorphosis.ai.goap.AiGoalType;
import mod.azure.ovomorphosis.ai.hive.HiveBuilder;
import mod.azure.ovomorphosis.ai.hive.HiveStorage;
import mod.azure.ovomorphosis.ai.hive.HiveTravel;
import mod.azure.ovomorphosis.ai.util.HiveMemory;
import mod.azure.ovomorphosis.data.OvomorphosisSavedData;
import mod.azure.ovomorphosis.entities.AbstractAlienEntity;
import mod.azure.ovomorphosis.entities.CargoCarrier;
import mod.azure.ovomorphosis.services.XenoServices;

public final class BuildHiveAction<E extends AbstractAlienEntity> implements Action<E, AiGoalType> {

    private static final int SHIFT_TICKS = 1200;

    private static final int NEST_REST_TICKS = 40;

    private static final int TUNNEL_REST_TICKS = 300;

    private static final int MAX_TRAVEL_TICKS = 1200;

    private static final int MAX_ROUTE_FAILURES = 3;

    private static final int SWING_TICKS = 20;

    private static final int STRIKE_TICK = 7;

    private static final int MAX_TURN_TICKS = 20;

    private static final int CRACK_STAGES = 9;

    private static final float TURN_SPEED = 18.0F;

    private static final float AIM_TOLERANCE = 30.0F;

    private static final double REACH = 4.25D;

    private static final double STRETCHED_REACH = 7.0D;

    private static final double WORK_RADIUS = 3.0D;

    private static final double BREACH_RANGE = 64.0D;

    private final int priority;

    private final double speed;

    private final Consumer<E> onSwing;

    private final Consumer<E> onStop;

    private final HiveTravel travel = new HiveTravel();

    private int shiftTicks;

    private int travelTicks;

    private int routeFailures;

    private int turnTicks;

    private int swingTicks;

    private boolean struck;

    private BlockPos target;

    private BlockPos previousTarget;

    private BlockPos settledFor;

    private BlockPos cracked;

    public BuildHiveAction(int priority, double speed, Consumer<E> onSwing, Consumer<E> onStop) {
        this.priority = priority;
        this.speed = speed;
        this.onSwing = onSwing;
        this.onStop = onStop;
    }

    @Override
    public void start(E mob, Blackboard blackboard, CooldownTracker cooldowns) {
        cooldowns.set(CommonBlackboardKeys.PASSIVE_DECISION, 1);
        shiftTicks = 0;
        swingTicks = 0;
        turnTicks = 0;
        struck = false;
        target = null;
        previousTarget = null;
        settledFor = null;
        cracked = null;
        travel.reset();
        resetTravel();
        mob.setAggressive(false);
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

        if (!XenoServices.COMMON_REGISTRY.canEntityGrief(level, mob)) {
            return ActionOutcome.failed();
        }

        var cargo = mob instanceof CargoCarrier carrier ? carrier.getCargo() : null;
        shiftTicks++;

        if (travel.isInVent()) {
            travel.crawl(mob);
            return ActionOutcome.running();
        }

        if (struck) {
            finishSwing();
            return ActionOutcome.running();
        }

        if (
            swingTicks == 0 && shiftTicks > SHIFT_TICKS
                && (cargo == null || cargo.isEmpty() || shiftTicks > SHIFT_TICKS * 2)
        ) {
            return ActionOutcome.success();
        }

        var breach = hive.findNearestPendingBreach(level, mob.blockPosition(), BREACH_RANGE).orElse(null);

        if (breach != null) {
            return repair(mob, level, hive, breach);
        }

        if (cargo != null && shouldStore(level, hive, cargo)) {
            var outcome = store(mob, level, hive, cargo);

            if (outcome != null) {
                return outcome;
            }
        }

        if (swingTicks == 0 && shiftTicks > SHIFT_TICKS) {
            return ActionOutcome.success();
        }

        return build(mob, level, hive);
    }

    @Override
    public void stop(E mob, Blackboard blackboard, CooldownTracker cooldowns, ActionStatus reason) {
        travel.leaveVent(mob);
        var navigator = mob.getSurfaceNavigator();

        if (navigator != null) {
            navigator.stop();
        }

        if (swingTicks > 0) {
            onStop.accept(mob);
            swingTicks = 0;
        }

        if (reason == ActionStatus.SUCCESS) {
            var hive = blackboard.get(AiKeys.HIVE_MEMORY);
            cooldowns.set(
                AiKeys.HIVE_BUILD_COOLDOWN,
                hive != null && hive.isDomeComplete() ? TUNNEL_REST_TICKS : NEST_REST_TICKS
            );
        }

        if (mob.level() instanceof ServerLevel level) {
            clearCracks(mob, level);
            OvomorphosisSavedData.markHiveDirty(level);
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

    private ActionOutcome<AiGoalType> build(E mob, ServerLevel level, HiveMemory hive) {
        if (!hive.hasRoomForStructure()) {
            return failed(PlanFailureReason.FAILED_NO_VALID_PLACEMENT, mob);
        }

        var builder = hive.claimBuilder(level, mob.blockPosition(), mob.getRandom());

        if (builder == null) {
            return failed(PlanFailureReason.FAILED_NO_VALID_PLACEMENT, mob);
        }

        var section = builder.section();

        if (target == null) {
            target = builder.findTarget(level, hive, mob, mob.blockPosition(), previousTarget);

            if (target == null) {
                hive.finishSection(section);
                OvomorphosisSavedData.markHiveDirty(level);
                return ActionOutcome.running();
            }
        }

        var outcome = approach(mob, hive, target);

        if (outcome != null) {
            if (outcome instanceof ActionOutcome.Failed) {
                builder.giveUpOn(target);
                target = null;
            }
            return outcome;
        }

        var breaking = builder.isBreaking(level, target);

        if (!swing(mob, level, target, breaking)) {
            return ActionOutcome.running();
        }

        var changed = builder.work(level, hive, mob, target, CommonMod.getConfig().hiveBlocksPerSwing);

        if (!changed.isEmpty()) {
            finishWork(level, target);
        }

        previousTarget = target;
        target = null;
        return ActionOutcome.running();
    }

    private ActionOutcome<AiGoalType> repair(E mob, ServerLevel level, HiveMemory hive, BlockPos breach) {
        target = null;
        var outcome = approach(mob, hive, breach);

        if (outcome != null) {
            if (outcome instanceof ActionOutcome.Failed) {
                hive.forgetBreach(breach);
            }
            return outcome;
        }

        if (swing(mob, level, breach, false) && HiveBuilder.repair(level, hive, breach)) {
            finishWork(level, breach);
        }

        return ActionOutcome.running();
    }

    private boolean shouldStore(ServerLevel level, HiveMemory hive, SimpleContainer cargo) {
        if (!hive.canPlaceCache() || hive.isStorageFull(level.getGameTime())) {
            return false;
        }

        if (!cargo.isEmpty() && (shiftTicks > SHIFT_TICKS || HiveStorage.isNearlyFull(cargo))) {
            return true;
        }

        return hive.isDomeComplete() && (!HiveStorage.hasCache(level, hive)
            || !cargo.isEmpty() && !hive.hasBuildWork(level.getGameTime()));
    }

    private @Nullable ActionOutcome<AiGoalType> store(
        E mob,
        ServerLevel level,
        HiveMemory hive,
        SimpleContainer cargo
    ) {
        var spot = HiveStorage.findSpot(level, hive, cargo);

        if (spot == null) {
            hive.markStorageFull(level.getGameTime());
            return null;
        }

        target = null;
        var outcome = approach(mob, hive, spot);

        if (outcome != null) {
            return outcome;
        }

        if (!swing(mob, level, spot, false)) {
            return ActionOutcome.running();
        }

        if (HiveStorage.store(level, spot, cargo)) {
            finishWork(level, spot);
        } else {
            hive.markStorageFull(level.getGameTime());
        }

        return ActionOutcome.running();
    }

    private @Nullable ActionOutcome<AiGoalType> approach(E mob, HiveMemory hive, BlockPos spot) {
        var distance = Math.sqrt(spot.distToCenterSqr(mob.getBoundingBox().getCenter()));

        if (swingTicks > 0 || distance <= REACH || spot.equals(settledFor)) {
            if (travelTicks > 0) {
                mob.getSurfaceNavigator().stop();
                resetTravel();
            }
            return null;
        }

        if (++travelTicks > MAX_TRAVEL_TICKS) {
            return failed(PlanFailureReason.FAILED_STUCK, mob);
        }

        return switch (travel.moveTo(mob, hive, spot, WORK_RADIUS, speed, null)) {
            case MOVING -> ActionOutcome.running();
            case ARRIVED -> {
                settledFor = spot;
                yield ActionOutcome.running();
            }
            case UNREACHABLE, STUCK -> {
                if (distance <= STRETCHED_REACH) {
                    settledFor = spot;
                    yield ActionOutcome.running();
                }

                yield ++routeFailures >= MAX_ROUTE_FAILURES
                    ? failed(PlanFailureReason.FAILED_NO_PATH, mob)
                    : ActionOutcome.running();
            }
        };
    }

    private void resetTravel() {
        travelTicks = 0;
        routeFailures = 0;
    }

    private boolean swing(E mob, ServerLevel level, BlockPos pos, boolean breaking) {
        var aimed = turnTowards(mob, pos);

        if (swingTicks == 0) {
            if (!aimed && ++turnTicks < MAX_TURN_TICKS) {
                return false;
            }

            turnTicks = 0;
            onSwing.accept(mob);
        }

        swingTicks++;

        if (breaking) {
            showCracks(mob, level, pos);
        }

        if (swingTicks < STRIKE_TICK) {
            return false;
        }

        clearCracks(mob, level);
        settledFor = null;
        struck = true;
        return true;
    }

    private void finishSwing() {
        if (++swingTicks >= SWING_TICKS + CommonMod.getConfig().hiveTicksBetweenSwings) {
            swingTicks = 0;
            struck = false;
        }
    }

    private void showCracks(E mob, ServerLevel level, BlockPos pos) {
        if (cracked != null && !cracked.equals(pos)) {
            clearCracks(mob, level);
        }

        cracked = pos;
        level.destroyBlockProgress(mob.getId(), pos, Math.min(CRACK_STAGES, swingTicks * CRACK_STAGES / STRIKE_TICK));
    }

    private void clearCracks(E mob, ServerLevel level) {
        if (cracked != null) {
            level.destroyBlockProgress(mob.getId(), cracked, -1);
            cracked = null;
        }
    }

    private boolean turnTowards(E mob, BlockPos pos) {
        mob.getLookControl().setLookAt(Vec3.atCenterOf(pos));

        if (mob.isClinging()) {
            return true;
        }

        var offsetX = pos.getX() + 0.5D - mob.getX();
        var offsetZ = pos.getZ() + 0.5D - mob.getZ();

        if (offsetX * offsetX + offsetZ * offsetZ < 1.0D) {
            return true;
        }

        var wanted = (float) (Mth.atan2(offsetZ, offsetX) * Mth.RAD_TO_DEG) - 90.0F;
        var yaw = Mth.approachDegrees(mob.getYRot(), wanted, TURN_SPEED);
        mob.setYRot(yaw);
        mob.yBodyRot = yaw;
        return Math.abs(Mth.wrapDegrees(wanted - yaw)) <= AIM_TOLERANCE;
    }

    private static void finishWork(ServerLevel level, BlockPos pos) {
        OvomorphosisSavedData.markHiveDirty(level);
        level.playSound(
            null,
            pos,
            SoundEvents.SLIME_BLOCK.placeSound().orElseThrow().value(),
            SoundSource.HOSTILE,
            0.6F,
            0.7F
        );
    }

    private ActionOutcome<AiGoalType> failed(PlanFailureReason reason, E mob) {
        return ActionOutcome.failed(reason, mob.blockPosition(), AiGoalType.EXPAND_HIVE);
    }
}
