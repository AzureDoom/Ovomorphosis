package mod.azure.ovomorphosis.ai.actions.xenomorph;

import com.azure.azurecortex.api.action.Action;
import com.azure.azurecortex.api.action.ActionOutcome;
import com.azure.azurecortex.api.action.ActionStatus;
import com.azure.azurecortex.api.blackboard.Blackboard;
import com.azure.azurecortex.api.blackboard.CommonBlackboardKeys;
import com.azure.azurecortex.runtime.CooldownTracker;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.phys.Vec3;
import org.jetbrains.annotations.Nullable;

import java.util.HashMap;
import java.util.Map;
import java.util.UUID;
import java.util.function.Consumer;

import mod.azure.ovomorphosis.CommonMod;
import mod.azure.ovomorphosis.ai.core.AiKeys;
import mod.azure.ovomorphosis.ai.crawl.SurfaceRouteStyle;
import mod.azure.ovomorphosis.ai.goap.AiGoalType;
import mod.azure.ovomorphosis.ai.hive.HiveTravel;
import mod.azure.ovomorphosis.ai.hive.HostDelivery;
import mod.azure.ovomorphosis.ai.hive.HostFinder;
import mod.azure.ovomorphosis.ai.hive.HostQuota;
import mod.azure.ovomorphosis.ai.util.HiveMemory;
import mod.azure.ovomorphosis.ai.util.TargetingUtils;
import mod.azure.ovomorphosis.entities.AbstractAlienEntity;

public final class CaptureHostAction<E extends AbstractAlienEntity> implements Action<E, AiGoalType> {

    private static final int SCAN_INTERVAL = 40;

    private static final int CHECK_INTERVAL = 10;

    private static final int MAX_LEGS = 4;

    private static final int MAX_LEG_TICKS = 1200;

    private static final int MIN_LEG_DISTANCE = 24;

    private static final int MAX_STALK_TICKS = 1200;

    private static final int MAX_HAUL_TICKS = 3600;

    private static final int MAX_ROUTE_FAILURES = 6;

    private static final int AVOID_TICKS = 1200;

    private static final int FRUITLESS_REST_TICKS = 600;

    private static final int DELIVERED_REST_TICKS = 100;

    private static final int LOST_REST_TICKS = 200;

    private static final int PAUSE_TICKS = 60;

    private static final int FAILED_PAUSE_TICKS = 200;

    private static final int FAILED_CARRY_TICKS = 600;

    private static final int MAX_REROUTES = 3;

    private static final int STALLED_TICKS = 80;

    private static final int NO_PROGRESS_TICKS = 600;

    private static final double STALLED_RANGE_SQR = 2.0D * 2.0D;

    private static final double GRAB_REACH = 1.0D;

    private static final double SEARCH_SPEED = 0.3D;

    private static final double STALK_SPEED = 0.34D;

    private static final double HAUL_SPEED = 0.28D;

    private final int priority;

    private final Consumer<E> onGrab;

    private final Consumer<E> onRelease;

    private final HostDelivery delivery = new HostDelivery();

    private final HiveTravel travel = new HiveTravel();

    private final Map<UUID, Long> avoided = new HashMap<>();

    private HostQuota.Use use;

    private LivingEntity quarry;

    private boolean carrying;

    private BlockPos waypoint;

    private int age;

    private int legs;

    private int phaseTicks;

    private int routeFailures;

    private int restTicks;

    private int pauseTicks;

    private int reroutes;

    private Vec3 anchor = Vec3.ZERO;

    private int stalledTicks;

    private double closest;

    private int noProgressTicks;

    public CaptureHostAction(int priority, Consumer<E> onGrab, Consumer<E> onRelease) {
        this.priority = priority;
        this.onGrab = onGrab;
        this.onRelease = onRelease;
    }

    @Override
    public void start(E mob, Blackboard blackboard, CooldownTracker cooldowns) {
        cooldowns.set(CommonBlackboardKeys.PASSIVE_DECISION, 1);
        use = null;
        quarry = null;
        carrying = false;
        waypoint = null;
        delivery.clear();
        age = 0;
        legs = 0;
        restTicks = LOST_REST_TICKS;
        pauseTicks = PAUSE_TICKS;
        reroutes = 0;
        resetProgress(mob);
        beginPhase();
        resumeDelivery(mob, blackboard);
    }

    public static boolean isHoldingHost(AbstractAlienEntity mob) {
        return mob.getFirstPassenger() instanceof LivingEntity held && !(held instanceof AbstractAlienEntity);
    }

    private void resumeDelivery(E mob, Blackboard blackboard) {
        if (
            !isHoldingHost(mob) || !(mob.getFirstPassenger() instanceof LivingEntity held)
                || !(mob.level() instanceof ServerLevel level)
        ) {
            return;
        }

        var hive = blackboard.get(AiKeys.HIVE_MEMORY);
        quarry = held;

        if (hive != null && mob.getSurfaceNavigator() != null && delivery.choose(mob, level, hive, held)) {
            use = delivery.use();
            carrying = true;
            onGrab.accept(mob);
            return;
        }

        letGo(mob);
        quarry = null;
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

        age++;
        phaseTicks++;
        var tick = level.getGameTime();

        if (carrying) {
            hive.hosts().claim(mob.getUUID(), delivery.use(), quarry.getUUID(), delivery.destination(), tick);
            return haul(mob, level, hive);
        }

        if (travel.isInVent()) {
            travel.crawl(mob);
            return ActionOutcome.running();
        }

        if (blackboard.get(CommonBlackboardKeys.ACTIVE_GOAL_TYPE) != AiGoalType.CAPTURE_HOST) {
            restTicks = 0;
            return ActionOutcome.success();
        }

        if (quarry == null) {
            use = hive.neededHost(mob.getUUID(), tick);

            if (use == null) {
                return ActionOutcome.success();
            }

            if (age == 1 && !hasSomewhereToPut(hive)) {
                restTicks = FRUITLESS_REST_TICKS;
                return ActionOutcome.success();
            }
        }

        hive.hosts().claim(mob.getUUID(), use, quarry == null ? null : quarry.getUUID(), null, tick);

        if (quarry == null) {
            chooseQuarry(mob, blackboard, hive, tick);
            var target = blackboard.get(CommonBlackboardKeys.TARGET);

            if (quarry == null && target != null && avoided.containsKey(target.getUUID())) {
                pauseTicks = FAILED_PAUSE_TICKS;
                return ActionOutcome.success();
            }
        }

        return quarry == null ? search(mob, level, hive) : stalk(mob, level, hive, tick);
    }

    @Override
    public void stop(E mob, Blackboard blackboard, CooldownTracker cooldowns, ActionStatus reason) {
        travel.leaveVent(mob);

        if (carrying) {
            letGo(mob);
            onRelease.accept(mob);
        }

        var hive = blackboard.get(AiKeys.HIVE_MEMORY);

        if (hive != null) {
            hive.hosts().release(mob.getUUID());
        }

        if (mob.getSurfaceNavigator() != null) {
            mob.getSurfaceNavigator().stop();
        }

        mob.setAggressive(false);
        quarry = null;
        carrying = false;
        cooldowns.set(AiKeys.HOST_CAPTURE_PAUSE, pauseTicks);

        if (pauseTicks > PAUSE_TICKS) {
            cooldowns.set(AiKeys.CARRY_FAILED_COOLDOWN, FAILED_CARRY_TICKS);
        }

        cooldowns.set(AiKeys.HOST_SEARCH_COOLDOWN, restTicks);
    }

    @Override
    public boolean isInterruptible() {
        return !carrying;
    }

    @Override
    public int priority() {
        return priority;
    }

    private void beginPhase() {
        travel.reset();
        phaseTicks = 0;
        routeFailures = 0;
    }

    private void chooseQuarry(E mob, Blackboard blackboard, HiveMemory hive, long tick) {
        avoided.values().removeIf(expiry -> expiry <= tick);
        var target = blackboard.get(CommonBlackboardKeys.TARGET);

        if (
            target != null && !avoided.containsKey(target.getUUID())
                && HostFinder.isSuitable(mob, hive, target, use)
        ) {
            quarry = target;
        } else if (age % SCAN_INTERVAL == 1) {
            quarry = HostFinder.findNearest(
                mob,
                hive,
                use,
                CommonMod.getConfig().hiveHostSearchRange,
                host -> !avoided.containsKey(host.getUUID())
            );
        }

        if (quarry != null) {
            hive.hosts().rememberHuntingGround(quarry.blockPosition());
            waypoint = null;
            beginPhase();
        }
    }

    private ActionOutcome<AiGoalType> search(E mob, ServerLevel level, HiveMemory hive) {
        if (waypoint == null) {
            if (++legs > MAX_LEGS) {
                restTicks = FRUITLESS_REST_TICKS;
                return ActionOutcome.success();
            }

            waypoint = pickWaypoint(mob, level, hive);
            beginPhase();

            if (waypoint == null) {
                return ActionOutcome.running();
            }
        }

        mob.setAggressive(false);

        switch (travel.moveTo(mob, hive, waypoint, 3.0D, SEARCH_SPEED, null)) {
            case ARRIVED, STUCK -> waypoint = null;
            case UNREACHABLE -> {
                if (++routeFailures >= MAX_ROUTE_FAILURES) {
                    waypoint = null;
                }
            }
            case MOVING -> {
                if (phaseTicks > MAX_LEG_TICKS) {
                    waypoint = null;
                }
            }
        }

        return ActionOutcome.running();
    }

    private @Nullable BlockPos pickWaypoint(E mob, ServerLevel level, HiveMemory hive) {
        var known = hive.hosts().nextHuntingGround(mob.blockPosition());

        if (known != null && level.isLoaded(known)) {
            return known;
        }

        var center = hive.getDomeCenter().orElse(mob.blockPosition());
        var random = mob.getRandom();
        var range = Math.max(MIN_LEG_DISTANCE + 1, CommonMod.getConfig().hiveHostSearchRange);

        for (var attempt = 0; attempt < 8; attempt++) {
            var angle = random.nextDouble() * Math.PI * 2.0D;
            var distance = MIN_LEG_DISTANCE + random.nextDouble() * (range - MIN_LEG_DISTANCE);
            var column = new BlockPos(
                Mth.floor(center.getX() + Math.cos(angle) * distance),
                mob.blockPosition().getY(),
                Mth.floor(center.getZ() + Math.sin(angle) * distance)
            );

            if (!level.isLoaded(column)) {
                continue;
            }

            if (level.dimensionType().hasCeiling()) {
                return column;
            }

            return column.atY(
                level.getHeight(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, column.getX(), column.getZ())
            );
        }

        return null;
    }

    private ActionOutcome<AiGoalType> stalk(E mob, ServerLevel level, HiveMemory hive, long tick) {
        if (
            quarry.isRemoved() || !quarry.isAlive()
                || phaseTicks % CHECK_INTERVAL == 0 && !HostFinder.isSuitable(mob, hive, quarry, use)
        ) {
            quarry = null;
            beginPhase();
            return ActionOutcome.running();
        }

        mob.setAggressive(true);

        if (
            TargetingUtils.isInAttackRange(mob, quarry, GRAB_REACH)
                && TargetingUtils.hasMeleeLineOfSight(mob, quarry)
        ) {
            grab(mob, level, hive, tick);
            return ActionOutcome.running();
        }

        switch (travel.moveTo(mob, hive, quarry.blockPosition(), 0.5D, STALK_SPEED, null)) {
            case UNREACHABLE, STUCK -> routeFailures++;
            case ARRIVED, MOVING -> {}
        }

        if (routeFailures >= MAX_ROUTE_FAILURES || phaseTicks > MAX_STALK_TICKS) {
            giveUpOnQuarry(tick);
        }

        return ActionOutcome.running();
    }

    private void giveUpOnQuarry(long tick) {
        avoided.put(quarry.getUUID(), tick + AVOID_TICKS);
        quarry = null;
        beginPhase();
    }

    private void grab(E mob, ServerLevel level, HiveMemory hive, long tick) {
        mob.faceTarget(quarry, 180.0F);

        if (
            mob.hasEscaped(quarry) || !delivery.choose(mob, level, hive, quarry)
                || !quarry.startRiding(mob, true, true)
        ) {
            giveUpOnQuarry(tick);
            return;
        }

        carrying = true;
        reroutes = 0;
        resetProgress(mob);
        mob.getSurfaceNavigator().stop();
        mob.setAggressive(false);
        onGrab.accept(mob);
        beginPhase();
    }

    private ActionOutcome<AiGoalType> haul(E mob, ServerLevel level, HiveMemory hive) {
        var tick = level.getGameTime();

        if (quarry.isRemoved() || !quarry.isAlive()) {
            return ActionOutcome.failed();
        }

        if (
            phaseTicks > MAX_HAUL_TICKS
                || phaseTicks % SCAN_INTERVAL == 0 && !delivery.refresh(mob, level, hive, quarry)
        ) {
            return abandonHaul(tick);
        }

        var destination = delivery.destination();

        if (travel.isInVent()) {
            travel.crawl(mob);
            resetProgress(mob);
            return ActionOutcome.running();
        }

        if (quarry.getVehicle() != mob && (mob.hasEscaped(quarry) || !quarry.startRiding(mob, true, true))) {
            return ActionOutcome.failed();
        }

        if (delivery.isAtDrop(mob)) {
            deposit(mob, hive, tick);
            return ActionOutcome.success();
        }

        if (isStalled(mob, destination)) {
            return reroute(mob, level, hive, tick);
        }

        switch (travel.moveTo(mob, hive, destination, 1.0D, HAUL_SPEED, SurfaceRouteStyle.CARRYING)) {
            case ARRIVED -> {
                deposit(mob, hive, tick);
                return ActionOutcome.success();
            }
            case UNREACHABLE, STUCK -> {
                if (++routeFailures >= MAX_ROUTE_FAILURES) {
                    return reroute(mob, level, hive, tick);
                }
            }
            case MOVING -> {}
        }

        return ActionOutcome.running();
    }

    private ActionOutcome<AiGoalType> reroute(E mob, ServerLevel level, HiveMemory hive, long tick) {
        if (++reroutes > MAX_REROUTES || !delivery.reroute(mob, level, hive, quarry)) {
            return abandonHaul(tick);
        }

        travel.reset();
        mob.getSurfaceNavigator().stop();
        routeFailures = 0;
        resetProgress(mob);
        return ActionOutcome.running();
    }

    private ActionOutcome<AiGoalType> abandonHaul(long tick) {
        avoided.put(quarry.getUUID(), tick + AVOID_TICKS);
        pauseTicks = FAILED_PAUSE_TICKS;
        return ActionOutcome.failed();
    }

    private boolean isStalled(E mob, BlockPos destination) {
        if (mob.position().distanceToSqr(anchor) > STALLED_RANGE_SQR) {
            anchor = mob.position();
            stalledTicks = 0;
        } else {
            stalledTicks++;
        }

        var distance = Math.sqrt(mob.distanceToSqr(Vec3.atBottomCenterOf(destination)));

        if (distance < closest - 1.0D) {
            closest = distance;
            noProgressTicks = 0;
        } else {
            noProgressTicks++;
        }

        return stalledTicks >= STALLED_TICKS || noProgressTicks >= NO_PROGRESS_TICKS;
    }

    private void resetProgress(E mob) {
        anchor = mob.position();
        stalledTicks = 0;
        closest = Double.MAX_VALUE;
        noProgressTicks = 0;
    }

    private void deposit(E mob, HiveMemory hive, long tick) {
        delivery.complete(mob, hive, quarry, tick);
        carrying = false;
        restTicks = DELIVERED_REST_TICKS;
        onRelease.accept(mob);
    }

    private void letGo(E mob) {
        if (quarry == null || quarry.getVehicle() != mob) {
            return;
        }

        quarry.stopRiding();
        quarry.setPos(mob.getX(), mob.getY(), mob.getZ());
        quarry.setDeltaMovement(0.0D, -0.1D, 0.0D);
    }

    private boolean hasSomewhereToPut(HiveMemory hive) {
        return use == HostQuota.Use.IMPREGNATE || !hive.getOwnedWebCrosses().isEmpty();
    }
}
