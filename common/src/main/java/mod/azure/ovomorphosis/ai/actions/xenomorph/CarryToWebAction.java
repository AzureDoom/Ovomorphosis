package mod.azure.ovomorphosis.ai.actions.xenomorph;

import com.azure.azurecortex.api.action.Action;
import com.azure.azurecortex.api.action.ActionOutcome;
import com.azure.azurecortex.api.action.ActionStatus;
import com.azure.azurecortex.api.blackboard.Blackboard;
import com.azure.azurecortex.api.blackboard.CommonBlackboardKeys;
import com.azure.azurecortex.goap.PlanFailureReason;
import com.azure.azurecortex.runtime.CooldownTracker;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.phys.Vec3;

import java.util.function.Consumer;

import mod.azure.ovomorphosis.ai.core.AiKeys;
import mod.azure.ovomorphosis.ai.crawl.SurfaceRouteStyle;
import mod.azure.ovomorphosis.ai.hive.HiveTravel;
import mod.azure.ovomorphosis.ai.hive.HostDelivery;
import mod.azure.ovomorphosis.ai.util.HiveMemory;
import mod.azure.ovomorphosis.entities.AbstractAlienEntity;
import mod.azure.ovomorphosis.level.ResinWebRegistry;

public final class CarryToWebAction<E extends AbstractAlienEntity, G> implements Action<E, G> {

    /**
     * Ticks without meaningful positional displacement (despite an active path) before the action gives up and drops
     * the passenger. ~5 seconds.
     */
    private static final int STUCK_TICKS_MAX = 100;

    /** Soft threshold: once stuckTicks crosses this, report BLOCKED(FAILED_STUCK) every tick until it clears. */
    private static final int STUCK_TICKS_SOFT = 25;

    /**
     * Ticks without the distance-to-web actually shrinking (even if the mob is technically moving, e.g. circling an
     * obstacle) before giving up. ~30 seconds.
     */
    private static final int NO_PROGRESS_TICKS_MAX = 600;

    /** Soft threshold: once noProgressTicks crosses this, report BLOCKED(FAILED_STUCK) every tick until it clears. */
    private static final int NO_PROGRESS_TICKS_SOFT = 400;

    /**
     * Absolute hard cap on how long a single carry attempt may run, regardless of whether stuck/no-progress counters
     * ever individually trip. Guarantees termination even against pathological cases neither counter catches. ~2
     * minutes.
     */
    private static final int MAX_DURATION_TICKS = 2400;

    /** Consecutive empty-path results from the pathfinder before giving up as FAILED_NO_PATH. */
    private static final int MAX_PATH_FAILURES = 5;

    private final int priority;

    private final Consumer<E> onStartCallback;

    private final Consumer<E> onStopCallback;

    private static final int FAILED_REST_TICKS = 200;

    private static final int MAX_REROUTES = 3;

    private final HiveTravel travel = new HiveTravel();

    private final HostDelivery delivery = new HostDelivery();

    private LivingEntity victim;

    private int revalidateCooldown = 0;

    private Vec3 lastPos = Vec3.ZERO;

    private int stuckTicks = 0;

    private int noProgressTicks = 0;

    private double lastDistSqToWeb = Double.MAX_VALUE;

    private int pathFailureCount = 0;

    private int ticksActive = 0;

    private int reroutes = 0;

    /** Set by {@link #navigate} when the repath attempt taken this tick came back empty. */
    private boolean pathAttemptFailedThisTick = false;

    public CarryToWebAction(
        int priority,
        Consumer<E> onStartCallback,
        Consumer<E> onStopCallback
    ) {
        this.priority = priority;
        this.onStartCallback = onStartCallback;
        this.onStopCallback = onStopCallback;
    }

    @Override
    public void start(E mob, Blackboard blackboard, CooldownTracker cooldowns) {
        cooldowns.set(CommonBlackboardKeys.PASSIVE_DECISION, 1);
        travel.reset();
        delivery.clear();
        victim = blackboard.get(CommonBlackboardKeys.TARGET);
        revalidateCooldown = 0;
        lastPos = mob.position();
        stuckTicks = 0;
        noProgressTicks = 0;
        lastDistSqToWeb = Double.MAX_VALUE;
        pathFailureCount = 0;
        ticksActive = 0;
        reroutes = 0;
        pathAttemptFailedThisTick = false;

        syncMemoryFromRegistry(mob, blackboard, cooldowns);
        onStartCallback.accept(mob);
    }

    @Override
    public ActionOutcome<G> tick(E mob, Blackboard blackboard, CooldownTracker cooldowns) {
        if (mob.getHealth() <= 0)
            return ActionOutcome.failed();

        if (victim == null || !victim.isAlive()) {
            return ActionOutcome.failed(PlanFailureReason.FAILED_TARGET_LOST);
        }

        var hive = blackboard.get(AiKeys.HIVE_MEMORY);

        if (hive == null || !(mob.level() instanceof ServerLevel level)) {
            dropPassengerSafely(mob, victim);
            return ActionOutcome.failed(PlanFailureReason.FAILED_MISSING_INFRASTRUCTURE);
        }

        if (revalidateCooldown-- <= 0) {
            revalidateCooldown = 40;
            var previous = delivery.destination();

            if (!delivery.refresh(mob, level, hive, victim)) {
                dropPassengerSafely(mob, victim);
                return ActionOutcome.failed(PlanFailureReason.FAILED_MISSING_INFRASTRUCTURE);
            }

            if (!delivery.destination().equals(previous)) {
                lastDistSqToWeb = Double.MAX_VALUE;
            }
        }

        var destination = delivery.destination();
        hive.hosts().claim(mob.getUUID(), delivery.use(), victim.getUUID(), destination, level.getGameTime());

        if (travel.isInVent()) {
            travel.crawl(mob);
            stuckTicks = 0;
            lastDistSqToWeb = Double.MAX_VALUE;
            return ActionOutcome.running();
        }

        ticksActive++;
        if (ticksActive >= MAX_DURATION_TICKS) {
            dropPassengerSafely(mob, victim);
            return ActionOutcome.failed(PlanFailureReason.FAILED_STUCK);
        }

        var movedSqr = mob.position().distanceToSqr(lastPos);
        lastPos = mob.position();
        stuckTicks = movedSqr < 0.0025D ? stuckTicks + 1 : 0;

        var distSqToWebNow = mob.distanceToSqr(Vec3.atBottomCenterOf(destination));
        if (distSqToWebNow < lastDistSqToWeb - 0.1D) {
            lastDistSqToWeb = distSqToWebNow;
            noProgressTicks = 0;
        } else {
            noProgressTicks++;
        }

        var blocked = stuckTicks >= STUCK_TICKS_MAX || noProgressTicks >= NO_PROGRESS_TICKS_MAX
            || pathFailureCount >= MAX_PATH_FAILURES;

        if (blocked && reroutes < MAX_REROUTES && delivery.reroute(mob, level, hive, victim)) {
            reroutes++;
            stuckTicks = 0;
            noProgressTicks = 0;
            pathFailureCount = 0;
            lastDistSqToWeb = Double.MAX_VALUE;
            travel.reset();

            if (mob.getSurfaceNavigator() != null) {
                mob.getSurfaceNavigator().stop();
            }

            return ActionOutcome.running();
        }

        if (stuckTicks >= STUCK_TICKS_MAX || noProgressTicks >= NO_PROGRESS_TICKS_MAX) {
            dropPassengerSafely(mob, victim);
            return ActionOutcome.failed(PlanFailureReason.FAILED_STUCK);
        }

        if (pathFailureCount >= MAX_PATH_FAILURES) {
            dropPassengerSafely(mob, victim);
            return ActionOutcome.failed(PlanFailureReason.FAILED_NO_PATH);
        }

        if (mob.hasEscaped(victim)) {
            return ActionOutcome.failed();
        }

        if (victim.getVehicle() != mob) {
            mob.faceTarget(victim, 180.0F);
        }

        victim.startRiding(mob, true, true);

        var webVec = Vec3.atBottomCenterOf(destination);
        if (delivery.isAtDrop(mob)) {
            deposit(mob, hive, victim, blackboard, cooldowns);
            return ActionOutcome.success();
        }

        pathAttemptFailedThisTick = false;
        navigate(mob, hive);

        if (!mob.isClinging() && navigatorIsIdle(mob)) {
            faceToward(mob, webVec);
        }

        if (pathAttemptFailedThisTick) {
            return ActionOutcome.blocked(PlanFailureReason.FAILED_NO_PATH, mob.blockPosition());
        }
        if (stuckTicks >= STUCK_TICKS_SOFT || noProgressTicks >= NO_PROGRESS_TICKS_SOFT) {
            return ActionOutcome.blocked(PlanFailureReason.FAILED_STUCK, mob.blockPosition());
        }

        return ActionOutcome.running();
    }

    @Override
    public void stop(E mob, Blackboard blackboard, CooldownTracker cooldowns, ActionStatus reason) {
        travel.leaveVent(mob);
        onStopCallback.accept(mob);

        if (reason == ActionStatus.FAILURE) {
            cooldowns.set(AiKeys.CARRY_FAILED_COOLDOWN, FAILED_REST_TICKS);
        }

        var hive = blackboard.get(AiKeys.HIVE_MEMORY);

        if (hive != null) {
            hive.hosts().release(mob.getUUID());
        }

        if (mob.getSurfaceNavigator() != null) {
            mob.getSurfaceNavigator().stop();
        }

        if (reason == ActionStatus.INTERRUPTED || reason == ActionStatus.FAILURE) {
            if (victim != null && victim.isPassenger() && victim.getVehicle() == mob) {
                dropPassengerSafely(mob, victim);
            }
        }
        mob.setDeltaMovement(
            mob.getDeltaMovement().x * 0.25,
            mob.getDeltaMovement().y,
            mob.getDeltaMovement().z * 0.25
        );
    }

    @Override
    public boolean isInterruptible() {
        return false;
    }

    @Override
    public int priority() {
        return priority;
    }

    /**
     * Safely detaches {@code victim} from {@code mob}, placing it at the mob's current position with a small downward
     * nudge instead of leaving it riding a mob that has given up carrying it. Called from every hard termination path
     * (stuck, no-path, no-web, max-duration) as well as the {@link #stop} safety net.
     */
    private void dropPassengerSafely(E mob, LivingEntity victim) {
        if (!victim.isPassenger() || victim.getVehicle() != mob) {
            return;
        }
        victim.stopRiding();
        var mobPos = mob.position();
        victim.setPos(mobPos.x, mob.getY(), mobPos.z);
        victim.setDeltaMovement(0, -0.1, 0);
        victim.setNoGravity(false);
    }

    /**
     * Pulls fresh cross-block positions from {@link ResinWebRegistry} into {@link HiveMemory} and resets the sync
     * cooldown.
     * <p>
     * This is cheap: the registry iterates at most a small grid of chunk buckets rather than every block in a cube.
     * Still, callers should gate it behind {@link AiKeys#HIVE_SYNC_COOLDOWN} to avoid even that small overhead running
     * every tick.
     */
    private void syncMemoryFromRegistry(E mob, Blackboard blackboard, CooldownTracker cooldowns) {
        var memory = blackboard.get(AiKeys.HIVE_MEMORY);
        if (memory == null)
            return;

        memory.findNearestOwnedWebCross(mob.level(), mob.blockPosition(), 128D);
        cooldowns.set(AiKeys.HIVE_SYNC_COOLDOWN, 60);
    }

    private void deposit(
        E mob,
        HiveMemory hive,
        LivingEntity victim,
        Blackboard blackboard,
        CooldownTracker cooldowns
    ) {
        delivery.complete(mob, hive, victim, mob.level().getGameTime());
        victim.setNoGravity(false);

        blackboard.set(CommonBlackboardKeys.TARGET, null);
        mob.setTarget(null);

        cooldowns.set(AiKeys.CARRY_COOLDOWN, 200);
    }

    private boolean navigatorIsIdle(E mob) {
        var navigator = mob.getSurfaceNavigator();
        return navigator == null || navigator.remainingNodes() == 0;
    }

    private void navigate(E mob, HiveMemory hive) {
        var navigator = mob.getSurfaceNavigator();

        if (navigator == null) {
            pathAttemptFailedThisTick = true;
            pathFailureCount++;
            return;
        }

        switch (travel.moveTo(mob, hive, delivery.destination(), 1.0D, 0.28D, SurfaceRouteStyle.CARRYING)) {
            case UNREACHABLE, STUCK -> {
                pathAttemptFailedThisTick = true;
                pathFailureCount++;
            }
            default -> {}
        }
    }

    private void faceToward(E mob, Vec3 target) {
        var dx = target.x - mob.getX();
        var dz = target.z - mob.getZ();
        var yaw = (float) (Math.atan2(dz, dx) * (180.0 / Math.PI)) - 90.0F;
        mob.setYRot(yaw);
        mob.yBodyRot = yaw;
        mob.yHeadRot = yaw;
    }
}
