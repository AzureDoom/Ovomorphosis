package mod.azure.ovomorphosis.ai.actions.xenomorph;

import com.azure.azurecortex.api.action.Action;
import com.azure.azurecortex.api.action.ActionOutcome;
import com.azure.azurecortex.api.action.ActionStatus;
import com.azure.azurecortex.api.blackboard.Blackboard;
import com.azure.azurecortex.api.blackboard.CommonBlackboardKeys;
import com.azure.azurecortex.goap.PlanFailureReason;
import com.azure.azurecortex.runtime.CooldownTracker;
import com.azure.azurecortex.util.McCompat;
import mod.azure.azurelib.util.math.Mth;
import net.minecraft.init.SoundEvents;
import net.minecraft.inventory.InventoryBasic;
import net.minecraft.util.SoundCategory;
import net.minecraft.util.math.BlockPos;
import net.minecraft.world.WorldServer;

import java.util.List;
import java.util.function.Consumer;
import javax.annotation.Nullable;

import mod.azure.ovomorphosis.CommonMod;
import mod.azure.ovomorphosis.ai.core.AiKeys;
import mod.azure.ovomorphosis.ai.crawl.SurfaceNavigator;
import mod.azure.ovomorphosis.ai.goap.AiGoalType;
import mod.azure.ovomorphosis.ai.hive.HiveBuilder;
import mod.azure.ovomorphosis.ai.hive.HiveSection;
import mod.azure.ovomorphosis.ai.hive.HiveStorage;
import mod.azure.ovomorphosis.ai.hive.HiveTravel;
import mod.azure.ovomorphosis.ai.util.HiveMemory;
import mod.azure.ovomorphosis.data.OvomorphosisSavedData;
import mod.azure.ovomorphosis.entities.AbstractAlienEntity;
import mod.azure.ovomorphosis.entities.CargoCarrier;
import mod.azure.ovomorphosis.util.AngleCompat;
import mod.azure.ovomorphosis.util.EntityCompat;
import mod.azure.ovomorphosis.util.GriefingRules;
import mod.azure.ovomorphosis.util.VecCompat;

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
        EntityCompat.setAggressive(mob, false);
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

        if (!GriefingRules.canEntityGrief(level, mob)) {
            return ActionOutcome.failed();
        }

        InventoryBasic cargo = mob instanceof CargoCarrier ? ((CargoCarrier) mob).getCargo() : null;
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

        BlockPos breach = hive.findNearestPendingBreach(level, new BlockPos(mob), BREACH_RANGE).orElse(null);

        if (breach != null) {
            return repair(mob, level, hive, breach);
        }

        if (cargo != null && shouldStore(level, hive, cargo)) {
            ActionOutcome<AiGoalType> outcome = store(mob, level, hive, cargo);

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
        SurfaceNavigator navigator = mob.getSurfaceNavigator();

        if (navigator != null) {
            navigator.stop();
        }

        if (swingTicks > 0) {
            onStop.accept(mob);
            swingTicks = 0;
        }

        if (reason == ActionStatus.SUCCESS) {
            HiveMemory hive = blackboard.get(AiKeys.HIVE_MEMORY);
            cooldowns.set(
                AiKeys.HIVE_BUILD_COOLDOWN,
                hive != null && hive.isDomeComplete() ? TUNNEL_REST_TICKS : NEST_REST_TICKS
            );
        }

        if (mob.world instanceof WorldServer) {
            WorldServer level = (WorldServer) mob.world;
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

    private ActionOutcome<AiGoalType> build(E mob, WorldServer level, HiveMemory hive) {
        if (!hive.hasRoomForStructure()) {
            return failed(PlanFailureReason.FAILED_NO_VALID_PLACEMENT, mob);
        }

        HiveBuilder builder = hive.claimBuilder(level, new BlockPos(mob), mob.getRNG());

        if (builder == null) {
            return failed(PlanFailureReason.FAILED_NO_VALID_PLACEMENT, mob);
        }

        HiveSection section = builder.section();

        if (target == null) {
            target = builder.findTarget(level, hive, mob, new BlockPos(mob), previousTarget);

            if (target == null) {
                hive.finishSection(section);
                OvomorphosisSavedData.markHiveDirty(level);
                return ActionOutcome.running();
            }
        }

        ActionOutcome<AiGoalType> outcome = approach(mob, hive, target);

        if (outcome != null) {
            if (outcome instanceof ActionOutcome.Failed) {
                builder.giveUpOn(target);
                target = null;
            }
            return outcome;
        }

        boolean breaking = builder.isBreaking(level, target);

        if (!swing(mob, level, target, breaking)) {
            return ActionOutcome.running();
        }

        List<BlockPos> changed = builder.work(level, hive, mob, target, CommonMod.getConfig().hiveBlocksPerSwing);

        if (!changed.isEmpty()) {
            finishWork(level, target);
        }

        previousTarget = target;
        target = null;
        return ActionOutcome.running();
    }

    private ActionOutcome<AiGoalType> repair(E mob, WorldServer level, HiveMemory hive, BlockPos breach) {
        target = null;
        ActionOutcome<AiGoalType> outcome = approach(mob, hive, breach);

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

    private boolean shouldStore(WorldServer level, HiveMemory hive, InventoryBasic cargo) {
        if (!hive.canPlaceCache() || hive.isStorageFull(level.getTotalWorldTime())) {
            return false;
        }

        if (!cargo.isEmpty() && (shiftTicks > SHIFT_TICKS || HiveStorage.isNearlyFull(cargo))) {
            return true;
        }

        return hive.isDomeComplete() && (!HiveStorage.hasCache(level, hive)
            || !cargo.isEmpty() && !hive.hasBuildWork(level.getTotalWorldTime()));
    }

    private @Nullable ActionOutcome<AiGoalType> store(
        E mob,
        WorldServer level,
        HiveMemory hive,
        InventoryBasic cargo
    ) {
        BlockPos spot = HiveStorage.findSpot(level, hive, cargo);

        if (spot == null) {
            hive.markStorageFull(level.getTotalWorldTime());
            return null;
        }

        target = null;
        ActionOutcome<AiGoalType> outcome = approach(mob, hive, spot);

        if (outcome != null) {
            return outcome;
        }

        if (!swing(mob, level, spot, false)) {
            return ActionOutcome.running();
        }

        if (HiveStorage.store(level, spot, cargo)) {
            finishWork(level, spot);
        } else {
            hive.markStorageFull(level.getTotalWorldTime());
        }

        return ActionOutcome.running();
    }

    private @Nullable ActionOutcome<AiGoalType> approach(E mob, HiveMemory hive, BlockPos spot) {
        double distance = Math.sqrt(
            spot.distanceSqToCenter(
                VecCompat.centerOf(mob.getEntityBoundingBox()).x,
                VecCompat.centerOf(mob.getEntityBoundingBox()).y,
                VecCompat.centerOf(mob.getEntityBoundingBox()).z
            )
        );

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

        switch (travel.moveTo(mob, hive, spot, WORK_RADIUS, speed, null)) {
            case MOVING:
                return ActionOutcome.running();
            case ARRIVED:
                settledFor = spot;
                return ActionOutcome.running();
            case UNREACHABLE:
            case STUCK:
                if (distance <= STRETCHED_REACH) {
                    settledFor = spot;
                    return ActionOutcome.running();
                }

                return ++routeFailures >= MAX_ROUTE_FAILURES
                    ? failed(PlanFailureReason.FAILED_NO_PATH, mob)
                    : ActionOutcome.running();
            default:
                throw new IllegalStateException();
        }
    }

    private void resetTravel() {
        travelTicks = 0;
        routeFailures = 0;
    }

    private boolean swing(E mob, WorldServer level, BlockPos pos, boolean breaking) {
        boolean aimed = turnTowards(mob, pos);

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

    private void showCracks(E mob, WorldServer level, BlockPos pos) {
        if (cracked != null && !cracked.equals(pos)) {
            clearCracks(mob, level);
        }

        cracked = pos;
        level.sendBlockBreakProgress(
            mob.getEntityId(),
            pos,
            Math.min(CRACK_STAGES, swingTicks * CRACK_STAGES / STRIKE_TICK)
        );
    }

    private void clearCracks(E mob, WorldServer level) {
        if (cracked != null) {
            level.sendBlockBreakProgress(mob.getEntityId(), cracked, -1);
            cracked = null;
        }
    }

    private boolean turnTowards(E mob, BlockPos pos) {
        mob.getLookHelper()
            .setLookPosition(
                McCompat.atCenterOf(pos).x,
                McCompat.atCenterOf(pos).y,
                McCompat.atCenterOf(pos).z,
                30.0F,
                30.0F
            );

        if (mob.isClinging()) {
            return true;
        }

        double offsetX = pos.getX() + 0.5D - mob.posX;
        double offsetZ = pos.getZ() + 0.5D - mob.posZ;

        if (offsetX * offsetX + offsetZ * offsetZ < 1.0D) {
            return true;
        }

        float wanted = (float) (Math.atan2(offsetZ, offsetX) * Mth.RAD_TO_DEG) - 90.0F;
        float yaw = AngleCompat.approachDegrees(mob.rotationYaw, wanted, TURN_SPEED);
        mob.rotationYaw = yaw;
        mob.renderYawOffset = yaw;
        return Math.abs(Mth.wrapDegrees(wanted - yaw)) <= AIM_TOLERANCE;
    }

    private static void finishWork(WorldServer level, BlockPos pos) {
        OvomorphosisSavedData.markHiveDirty(level);
        level.playSound(
            null,
            pos,
            SoundEvents.BLOCK_SLIME_PLACE,
            SoundCategory.HOSTILE,
            0.6F,
            0.7F
        );
    }

    private ActionOutcome<AiGoalType> failed(PlanFailureReason reason, E mob) {
        return ActionOutcome.failed(reason, new BlockPos(mob), AiGoalType.EXPAND_HIVE);
    }
}
