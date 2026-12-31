package mod.azure.ovomorphosis.ai.actions.xenomorph;

import com.azure.azurecortex.api.action.Action;
import com.azure.azurecortex.api.action.ActionOutcome;
import com.azure.azurecortex.api.action.ActionStatus;
import com.azure.azurecortex.api.blackboard.Blackboard;
import com.azure.azurecortex.api.blackboard.CommonBlackboardKeys;
import com.azure.azurecortex.runtime.CooldownTracker;
import com.azure.azurecortex.util.McCompat;
import mod.azure.azurelib.util.math.Mth;
import net.minecraft.entity.EntityLivingBase;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Vec3d;
import net.minecraft.world.WorldServer;

import java.util.HashMap;
import java.util.Map;
import java.util.Random;
import java.util.UUID;
import java.util.function.Consumer;
import javax.annotation.Nullable;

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
import mod.azure.ovomorphosis.util.EntityCompat;
import mod.azure.ovomorphosis.util.WorldCompat;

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

    private EntityLivingBase quarry;

    private boolean carrying;

    private BlockPos waypoint;

    private int age;

    private int legs;

    private int phaseTicks;

    private int routeFailures;

    private int restTicks;

    private int pauseTicks;

    private int reroutes;

    private Vec3d anchor = Vec3d.ZERO;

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
        return EntityCompat.getFirstPassenger(mob) instanceof EntityLivingBase && !(((EntityLivingBase) EntityCompat
            .getFirstPassenger(mob)) instanceof AbstractAlienEntity);
    }

    private void resumeDelivery(E mob, Blackboard blackboard) {
        if (
            !isHoldingHost(mob) || !(EntityCompat.getFirstPassenger(mob) instanceof EntityLivingBase)
                || !(mob.world instanceof WorldServer)
        ) {
            return;
        }

        WorldServer level = (WorldServer) mob.world;

        EntityLivingBase held = (EntityLivingBase) EntityCompat.getFirstPassenger(mob);

        HiveMemory hive = blackboard.get(AiKeys.HIVE_MEMORY);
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
        HiveMemory hive = blackboard.get(AiKeys.HIVE_MEMORY);

        if (
            mob.getHealth() <= 0 || hive == null || mob.getSurfaceNavigator() == null
                || !(mob.world instanceof WorldServer)
        ) {
            return ActionOutcome.failed();
        }

        WorldServer level = (WorldServer) mob.world;

        age++;
        phaseTicks++;
        long tick = level.getTotalWorldTime();

        if (carrying) {
            hive.hosts().claim(mob.getUniqueID(), delivery.use(), quarry.getUniqueID(), delivery.destination(), tick);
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
            use = hive.neededHost(mob.getUniqueID(), tick);

            if (use == null) {
                return ActionOutcome.success();
            }

            if (age == 1 && !hasSomewhereToPut(hive)) {
                restTicks = FRUITLESS_REST_TICKS;
                return ActionOutcome.success();
            }
        }

        hive.hosts().claim(mob.getUniqueID(), use, quarry == null ? null : quarry.getUniqueID(), null, tick);

        if (quarry == null) {
            chooseQuarry(mob, blackboard, hive, tick);
            EntityLivingBase target = blackboard.get(CommonBlackboardKeys.TARGET);

            if (quarry == null && target != null && avoided.containsKey(target.getUniqueID())) {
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

        HiveMemory hive = blackboard.get(AiKeys.HIVE_MEMORY);

        if (hive != null) {
            hive.hosts().release(mob.getUniqueID());
        }

        if (mob.getSurfaceNavigator() != null) {
            mob.getSurfaceNavigator().stop();
        }

        EntityCompat.setAggressive(mob, false);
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
        EntityLivingBase target = blackboard.get(CommonBlackboardKeys.TARGET);

        if (
            target != null && !avoided.containsKey(target.getUniqueID())
                && HostFinder.isSuitable(mob, hive, target, use)
        ) {
            quarry = target;
        } else if (age % SCAN_INTERVAL == 1) {
            quarry = HostFinder.findNearest(
                mob,
                hive,
                use,
                CommonMod.getConfig().hiveHostSearchRange,
                host -> !avoided.containsKey(host.getUniqueID())
            );
        }

        if (quarry != null) {
            hive.hosts().rememberHuntingGround(new BlockPos(quarry));
            waypoint = null;
            beginPhase();
        }
    }

    private ActionOutcome<AiGoalType> search(E mob, WorldServer level, HiveMemory hive) {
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

        EntityCompat.setAggressive(mob, false);

        switch (travel.moveTo(mob, hive, waypoint, 3.0D, SEARCH_SPEED, null)) {
            case ARRIVED:
            case STUCK:
                waypoint = null;
                break;
            case UNREACHABLE:
                if (++routeFailures >= MAX_ROUTE_FAILURES) {
                    waypoint = null;
                }
                break;
            case MOVING:
                if (phaseTicks > MAX_LEG_TICKS) {
                    waypoint = null;
                }
                break;
        }

        return ActionOutcome.running();
    }

    private @Nullable BlockPos pickWaypoint(E mob, WorldServer level, HiveMemory hive) {
        BlockPos known = hive.hosts().nextHuntingGround(new BlockPos(mob));

        if (known != null && level.isBlockLoaded(known)) {
            return known;
        }

        BlockPos center = hive.getDomeCenter().orElse(new BlockPos(mob));
        Random random = mob.getRNG();
        int range = Math.max(MIN_LEG_DISTANCE + 1, CommonMod.getConfig().hiveHostSearchRange);

        for (int attempt = 0; attempt < 8; attempt++) {
            double angle = random.nextDouble() * Math.PI * 2.0D;
            double distance = MIN_LEG_DISTANCE + random.nextDouble() * (range - MIN_LEG_DISTANCE);
            BlockPos column = new BlockPos(
                Mth.floor(center.getX() + Math.cos(angle) * distance),
                new BlockPos(mob).getY(),
                Mth.floor(center.getZ() + Math.sin(angle) * distance)
            );

            if (!level.isBlockLoaded(column)) {
                continue;
            }

            if (WorldCompat.hasCeiling(level)) {
                return column;
            }

            return new BlockPos(
                column.getX(),
                WorldCompat.getGroundHeight(level, column.getX(), column.getZ()),
                column.getZ()
            );
        }

        return null;
    }

    private ActionOutcome<AiGoalType> stalk(E mob, WorldServer level, HiveMemory hive, long tick) {
        if (
            quarry.isDead || !quarry.isEntityAlive()
                || phaseTicks % CHECK_INTERVAL == 0 && !HostFinder.isSuitable(mob, hive, quarry, use)
        ) {
            quarry = null;
            beginPhase();
            return ActionOutcome.running();
        }

        EntityCompat.setAggressive(mob, true);

        if (
            TargetingUtils.isInAttackRange(mob, quarry, GRAB_REACH)
                && TargetingUtils.hasMeleeLineOfSight(mob, quarry)
        ) {
            grab(mob, level, hive, tick);
            return ActionOutcome.running();
        }

        switch (travel.moveTo(mob, hive, new BlockPos(quarry), 0.5D, STALK_SPEED, null)) {
            case UNREACHABLE:
            case STUCK:
                routeFailures++;
                break;
            case ARRIVED:
            case MOVING:
                break;
        }

        if (routeFailures >= MAX_ROUTE_FAILURES || phaseTicks > MAX_STALK_TICKS) {
            giveUpOnQuarry(tick);
        }

        return ActionOutcome.running();
    }

    private void giveUpOnQuarry(long tick) {
        avoided.put(quarry.getUniqueID(), tick + AVOID_TICKS);
        quarry = null;
        beginPhase();
    }

    private void grab(E mob, WorldServer level, HiveMemory hive, long tick) {
        mob.faceTarget(quarry, 180.0F);

        if (
            mob.hasEscaped(quarry) || !delivery.choose(mob, level, hive, quarry)
                || !quarry.startRiding(mob, true)
        ) {
            giveUpOnQuarry(tick);
            return;
        }

        carrying = true;
        reroutes = 0;
        resetProgress(mob);
        mob.getSurfaceNavigator().stop();
        EntityCompat.setAggressive(mob, false);
        onGrab.accept(mob);
        beginPhase();
    }

    private ActionOutcome<AiGoalType> haul(E mob, WorldServer level, HiveMemory hive) {
        long tick = level.getTotalWorldTime();

        if (quarry.isDead || !quarry.isEntityAlive()) {
            return ActionOutcome.failed();
        }

        if (
            phaseTicks > MAX_HAUL_TICKS
                || phaseTicks % SCAN_INTERVAL == 0 && !delivery.refresh(mob, level, hive, quarry)
        ) {
            return abandonHaul(tick);
        }

        BlockPos destination = delivery.destination();

        if (travel.isInVent()) {
            travel.crawl(mob);
            resetProgress(mob);
            return ActionOutcome.running();
        }

        if (quarry.getRidingEntity() != mob && (mob.hasEscaped(quarry) || !quarry.startRiding(mob, true))) {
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
            case ARRIVED:
                deposit(mob, hive, tick);
                return ActionOutcome.success();
            case UNREACHABLE:
            case STUCK:
                if (++routeFailures >= MAX_ROUTE_FAILURES) {
                    return reroute(mob, level, hive, tick);
                }
                break;
            case MOVING:
                break;
        }

        return ActionOutcome.running();
    }

    private ActionOutcome<AiGoalType> reroute(E mob, WorldServer level, HiveMemory hive, long tick) {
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
        avoided.put(quarry.getUniqueID(), tick + AVOID_TICKS);
        pauseTicks = FAILED_PAUSE_TICKS;
        return ActionOutcome.failed();
    }

    private boolean isStalled(E mob, BlockPos destination) {
        if (mob.getPositionVector().squareDistanceTo(anchor) > STALLED_RANGE_SQR) {
            anchor = mob.getPositionVector();
            stalledTicks = 0;
        } else {
            stalledTicks++;
        }

        double distance = Math.sqrt(
            mob.getDistanceSq(
                McCompat.atBottomCenterOf(destination).x,
                McCompat.atBottomCenterOf(destination).y,
                McCompat.atBottomCenterOf(destination).z
            )
        );

        if (distance < closest - 1.0D) {
            closest = distance;
            noProgressTicks = 0;
        } else {
            noProgressTicks++;
        }

        return stalledTicks >= STALLED_TICKS || noProgressTicks >= NO_PROGRESS_TICKS;
    }

    private void resetProgress(E mob) {
        anchor = mob.getPositionVector();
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
        if (quarry == null || quarry.getRidingEntity() != mob) {
            return;
        }

        EntityCompat.dismount(quarry);
        quarry.setPosition(mob.posX, mob.posY, mob.posZ);
        McCompat.setMotion(quarry, 0.0D, -0.1D, 0.0D);
    }

    private boolean hasSomewhereToPut(HiveMemory hive) {
        return use == HostQuota.Use.IMPREGNATE || !hive.getOwnedWebCrosses().isEmpty();
    }
}
