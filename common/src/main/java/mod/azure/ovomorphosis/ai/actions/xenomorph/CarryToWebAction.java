package mod.azure.ovomorphosis.ai.actions.xenomorph;

import com.azure.azurecortex.api.action.Action;
import com.azure.azurecortex.api.action.ActionOutcome;
import com.azure.azurecortex.api.action.ActionStatus;
import com.azure.azurecortex.api.blackboard.Blackboard;
import com.azure.azurecortex.api.blackboard.CommonBlackboardKeys;
import com.azure.azurecortex.goap.PlanFailureReason;
import com.azure.azurecortex.runtime.CooldownTracker;
import net.minecraft.core.BlockPos;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

import java.util.function.Consumer;

import mod.azure.ovomorphosis.ai.core.AiKeys;
import mod.azure.ovomorphosis.ai.crawl.SurfaceRouteStyle;
import mod.azure.ovomorphosis.ai.util.HiveMemory;
import mod.azure.ovomorphosis.entities.AbstractAlienEntity;
import mod.azure.ovomorphosis.level.ResinWebRegistry;
import mod.azure.ovomorphosis.registry.BlockRegistry;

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
     * obstacle) before giving up. ~8 seconds.
     */
    private static final int NO_PROGRESS_TICKS_MAX = 160;

    /** Soft threshold: once noProgressTicks crosses this, report BLOCKED(FAILED_STUCK) every tick until it clears. */
    private static final int NO_PROGRESS_TICKS_SOFT = 40;

    /**
     * Absolute hard cap on how long a single carry attempt may run, regardless of whether stuck/no-progress counters
     * ever individually trip. Guarantees termination even against pathological cases neither counter catches. ~30
     * seconds.
     */
    private static final int MAX_DURATION_TICKS = 600;

    /** Consecutive empty-path results from the pathfinder before giving up as FAILED_NO_PATH. */
    private static final int MAX_PATH_FAILURES = 5;

    private final int priority;

    private final Consumer<E> onStartCallback;

    private final Consumer<E> onStopCallback;

    private BlockPos webTarget = null;

    private int revalidateCooldown = 0;

    private Vec3 lastPos = Vec3.ZERO;

    private int stuckTicks = 0;

    private int noProgressTicks = 0;

    private double lastDistSqToWeb = Double.MAX_VALUE;

    private int pathFailureCount = 0;

    private int ticksActive = 0;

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
        webTarget = null;
        revalidateCooldown = 0;
        lastPos = mob.position();
        stuckTicks = 0;
        noProgressTicks = 0;
        lastDistSqToWeb = Double.MAX_VALUE;
        pathFailureCount = 0;
        ticksActive = 0;
        pathAttemptFailedThisTick = false;

        syncMemoryFromRegistry(mob, blackboard, cooldowns);
        webTarget = resolveWebTarget(mob, blackboard);

        onStartCallback.accept(mob);
    }

    @Override
    public ActionOutcome<G> tick(E mob, Blackboard blackboard, CooldownTracker cooldowns) {
        if (mob.getHealth() <= 0)
            return ActionOutcome.failed();

        var victim = blackboard.get(CommonBlackboardKeys.TARGET);
        if (victim == null || !victim.isAlive()) {
            return ActionOutcome.failed(PlanFailureReason.FAILED_TARGET_LOST);
        }

        if (webTarget == null) {
            if (cooldowns.ready(AiKeys.HIVE_SYNC_COOLDOWN)) {
                syncMemoryFromRegistry(mob, blackboard, cooldowns);
            }
            webTarget = resolveWebTarget(mob, blackboard);
            if (webTarget == null) {
                dropPassengerSafely(mob, victim);
                return ActionOutcome.failed(PlanFailureReason.FAILED_MISSING_INFRASTRUCTURE);
            }
            lastDistSqToWeb = Double.MAX_VALUE;
        } else if (revalidateCooldown <= 0) {
            var chunkLoaded = mob.level().isLoaded(webTarget);
            if (chunkLoaded && !mob.level().getBlockState(webTarget).is(BlockRegistry.RESIN_WEB_CROSS.get())) {
                webTarget = null;

                webTarget = resolveWebTarget(mob, blackboard);
                if (webTarget == null) {
                    dropPassengerSafely(mob, victim);
                    return ActionOutcome.failed(PlanFailureReason.FAILED_MISSING_INFRASTRUCTURE);
                }
                lastDistSqToWeb = Double.MAX_VALUE;
            }
            revalidateCooldown = 40;
        } else {
            revalidateCooldown--;
        }

        ticksActive++;
        if (ticksActive >= MAX_DURATION_TICKS) {
            dropPassengerSafely(mob, victim);
            return ActionOutcome.failed(PlanFailureReason.FAILED_STUCK);
        }

        var movedSqr = mob.position().distanceToSqr(lastPos);
        lastPos = mob.position();
        stuckTicks = movedSqr < 0.0025D ? stuckTicks + 1 : 0;

        if (webTarget != null) {
            var distSqToWebNow = mob.distanceToSqr(Vec3.atBottomCenterOf(webTarget));
            if (distSqToWebNow < lastDistSqToWeb - 0.1D) {
                lastDistSqToWeb = distSqToWebNow;
                noProgressTicks = 0;
            } else {
                noProgressTicks++;
            }
        }

        if (stuckTicks >= STUCK_TICKS_MAX || noProgressTicks >= NO_PROGRESS_TICKS_MAX) {
            dropPassengerSafely(mob, victim);
            return ActionOutcome.failed(PlanFailureReason.FAILED_STUCK);
        }

        if (pathFailureCount >= MAX_PATH_FAILURES) {
            dropPassengerSafely(mob, victim);
            return ActionOutcome.failed(PlanFailureReason.FAILED_NO_PATH);
        }

        victim.startRiding(mob, true, true);

        var webVec = Vec3.atBottomCenterOf(webTarget);
        if (mob.distanceToSqr(webVec) <= 1.8D * 1.8D) {
            deposit(mob, victim, blackboard, cooldowns);
            return ActionOutcome.success();
        }

        pathAttemptFailedThisTick = false;
        navigate(mob);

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
        onStopCallback.accept(mob);

        if (mob.getSurfaceNavigator() != null) {
            mob.getSurfaceNavigator().stop();
        }

        if (reason == ActionStatus.INTERRUPTED || reason == ActionStatus.FAILURE) {
            var victim = blackboard.get(CommonBlackboardKeys.TARGET);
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
     * Returns the nearest valid web cross from {@link HiveMemory} (which may have just been synced from
     * {@link ResinWebRegistry}). No world scan is performed here.
     */
    private BlockPos resolveWebTarget(E mob, Blackboard blackboard) {
        var memory = blackboard.get(AiKeys.HIVE_MEMORY);
        if (memory == null)
            return null;

        var level = mob.level();
        var origin = mob.blockPosition();
        var maxRange = 80D;
        var maxRangeSqr = maxRange * maxRange;

        BlockPos best = null;
        var bestDistSq = Double.MAX_VALUE;

        for (var pos : memory.getOwnedWebCrosses()) {
            if (origin.distSqr(pos) > maxRangeSqr)
                continue;
            if (!level.isLoaded(pos))
                continue;
            if (!level.getBlockState(pos).is(BlockRegistry.RESIN_WEB_CROSS.get()))
                continue;
            if (isBlockOccupied(level, pos))
                continue;

            var dSq = origin.distSqr(pos);
            if (dSq < bestDistSq) {
                bestDistSq = dSq;
                best = pos;
            }
        }

        return best;
    }

    private static boolean isBlockOccupied(Level level, BlockPos pos) {
        var cx = pos.getX() + 0.5;
        var cy = pos.getY() + 0.5;
        var cz = pos.getZ() + 0.5;
        var aabb = new AABB(
            cx - 0.5,
            cy - 0.5,
            cz - 0.5,
            cx + 0.5,
            cy + 0.5,
            cz + 0.5
        );
        return !level.getEntitiesOfClass(
            LivingEntity.class,
            aabb,
            e -> e.isAlive() && !e.isSpectator()
        ).isEmpty();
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

        memory.findNearestOwnedWebCross(mob.level(), mob.blockPosition(), 80D);
        cooldowns.set(AiKeys.HIVE_SYNC_COOLDOWN, 60);
    }

    private void deposit(E mob, LivingEntity victim, Blackboard blackboard, CooldownTracker cooldowns) {
        victim.stopRiding();
        var centre = Vec3.atBottomCenterOf(webTarget);
        victim.setPos(centre.x, webTarget.getY(), centre.z);
        victim.setDeltaMovement(Vec3.ZERO);
        victim.setNoGravity(false);

        blackboard.set(CommonBlackboardKeys.TARGET, null);
        mob.setTarget(null);

        cooldowns.set(AiKeys.CARRY_COOLDOWN, 200);
    }

    private boolean navigatorIsIdle(E mob) {
        var navigator = mob.getSurfaceNavigator();
        return navigator == null || navigator.remainingNodes() == 0;
    }

    private void navigate(E mob) {
        var navigator = mob.getSurfaceNavigator();

        if (navigator == null) {
            pathAttemptFailedThisTick = true;
            pathFailureCount++;
            return;
        }

        switch (navigator.moveTo(webTarget, 1.0D, 0.28D, SurfaceRouteStyle.CARRYING)) {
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
