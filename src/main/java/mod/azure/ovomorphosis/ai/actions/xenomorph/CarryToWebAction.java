package mod.azure.ovomorphosis.ai.actions.xenomorph;

import com.azure.azurecortex.api.action.Action;
import com.azure.azurecortex.api.action.ActionOutcome;
import com.azure.azurecortex.api.action.ActionStatus;
import com.azure.azurecortex.api.blackboard.Blackboard;
import com.azure.azurecortex.api.blackboard.CommonBlackboardKeys;
import com.azure.azurecortex.goap.PlanFailureReason;
import com.azure.azurecortex.runtime.CooldownTracker;
import com.azure.azurecortex.util.McCompat;
import net.minecraft.entity.EntityLivingBase;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Vec3d;
import net.minecraft.world.WorldServer;

import java.util.function.Consumer;

import mod.azure.ovomorphosis.ai.core.AiKeys;
import mod.azure.ovomorphosis.ai.crawl.SurfaceNavigator;
import mod.azure.ovomorphosis.ai.crawl.SurfaceRouteStyle;
import mod.azure.ovomorphosis.ai.hive.HiveTravel;
import mod.azure.ovomorphosis.ai.hive.HostDelivery;
import mod.azure.ovomorphosis.ai.util.HiveMemory;
import mod.azure.ovomorphosis.entities.AbstractAlienEntity;
import mod.azure.ovomorphosis.util.EntityCompat;

public final class CarryToWebAction<E extends AbstractAlienEntity, G> implements Action<E, G> {

    private static final int STUCK_TICKS_MAX = 100;

    private static final int STUCK_TICKS_SOFT = 25;

    private static final int NO_PROGRESS_TICKS_MAX = 600;

    private static final int NO_PROGRESS_TICKS_SOFT = 400;

    private static final int MAX_DURATION_TICKS = 2400;

    private static final int MAX_PATH_FAILURES = 5;

    private final int priority;

    private final Consumer<E> onStartCallback;

    private final Consumer<E> onStopCallback;

    private static final int FAILED_REST_TICKS = 200;

    private static final int MAX_REROUTES = 3;

    private final HiveTravel travel = new HiveTravel();

    private final HostDelivery delivery = new HostDelivery();

    private EntityLivingBase victim;

    private int revalidateCooldown = 0;

    private Vec3d lastPos = Vec3d.ZERO;

    private int stuckTicks = 0;

    private int noProgressTicks = 0;

    private double lastDistSqToWeb = Double.MAX_VALUE;

    private int pathFailureCount = 0;

    private int ticksActive = 0;

    private int reroutes = 0;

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
        lastPos = mob.getPositionVector();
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

        if (victim == null || !victim.isEntityAlive()) {
            return ActionOutcome.failed(PlanFailureReason.FAILED_TARGET_LOST);
        }

        HiveMemory hive = blackboard.get(AiKeys.HIVE_MEMORY);

        if (hive == null || !(mob.world instanceof WorldServer)) {
            dropPassengerSafely(mob, victim);
            return ActionOutcome.failed(PlanFailureReason.FAILED_MISSING_INFRASTRUCTURE);
        }

        WorldServer level = (WorldServer) mob.world;

        if (revalidateCooldown-- <= 0) {
            revalidateCooldown = 40;
            BlockPos previous = delivery.destination();

            if (!delivery.refresh(mob, level, hive, victim)) {
                dropPassengerSafely(mob, victim);
                return ActionOutcome.failed(PlanFailureReason.FAILED_MISSING_INFRASTRUCTURE);
            }

            if (!delivery.destination().equals(previous)) {
                lastDistSqToWeb = Double.MAX_VALUE;
            }
        }

        BlockPos destination = delivery.destination();
        hive.hosts()
            .claim(mob.getUniqueID(), delivery.use(), victim.getUniqueID(), destination, level.getTotalWorldTime());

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

        double movedSqr = mob.getPositionVector().squareDistanceTo(lastPos);
        lastPos = mob.getPositionVector();
        stuckTicks = movedSqr < 0.0025D ? stuckTicks + 1 : 0;

        double distSqToWebNow = mob.getDistanceSq(
            McCompat.atBottomCenterOf(destination).x,
            McCompat.atBottomCenterOf(destination).y,
            McCompat.atBottomCenterOf(destination).z
        );
        if (distSqToWebNow < lastDistSqToWeb - 0.1D) {
            lastDistSqToWeb = distSqToWebNow;
            noProgressTicks = 0;
        } else {
            noProgressTicks++;
        }

        boolean blocked = stuckTicks >= STUCK_TICKS_MAX || noProgressTicks >= NO_PROGRESS_TICKS_MAX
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

        if (victim.getRidingEntity() != mob) {
            mob.faceTarget(victim, 180.0F);
        }

        victim.startRiding(mob, true);

        Vec3d webVec = McCompat.atBottomCenterOf(destination);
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
            return ActionOutcome.blocked(PlanFailureReason.FAILED_NO_PATH, new BlockPos(mob));
        }
        if (stuckTicks >= STUCK_TICKS_SOFT || noProgressTicks >= NO_PROGRESS_TICKS_SOFT) {
            return ActionOutcome.blocked(PlanFailureReason.FAILED_STUCK, new BlockPos(mob));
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

        HiveMemory hive = blackboard.get(AiKeys.HIVE_MEMORY);

        if (hive != null) {
            hive.hosts().release(mob.getUniqueID());
        }

        if (mob.getSurfaceNavigator() != null) {
            mob.getSurfaceNavigator().stop();
        }

        if (reason == ActionStatus.INTERRUPTED || reason == ActionStatus.FAILURE) {
            if (victim != null && victim.isRiding() && victim.getRidingEntity() == mob) {
                dropPassengerSafely(mob, victim);
            }
        }
        McCompat.setMotion(mob, McCompat.motion(mob).x * 0.25, McCompat.motion(mob).y, McCompat.motion(mob).z * 0.25);
    }

    @Override
    public boolean isInterruptible() {
        return false;
    }

    @Override
    public int priority() {
        return priority;
    }

    private void dropPassengerSafely(E mob, EntityLivingBase victim) {
        if (!victim.isRiding() || victim.getRidingEntity() != mob) {
            return;
        }
        EntityCompat.dismount(victim);
        Vec3d mobPos = mob.getPositionVector();
        victim.setPosition(mobPos.x, mob.posY, mobPos.z);
        McCompat.setMotion(victim, 0, -0.1, 0);
        victim.setNoGravity(false);
    }

    private void syncMemoryFromRegistry(E mob, Blackboard blackboard, CooldownTracker cooldowns) {
        HiveMemory memory = blackboard.get(AiKeys.HIVE_MEMORY);
        if (memory == null)
            return;

        memory.findNearestOwnedWebCross(mob.world, new BlockPos(mob), 128D);
        cooldowns.set(AiKeys.HIVE_SYNC_COOLDOWN, 60);
    }

    private void deposit(
        E mob,
        HiveMemory hive,
        EntityLivingBase victim,
        Blackboard blackboard,
        CooldownTracker cooldowns
    ) {
        delivery.complete(mob, hive, victim, mob.world.getTotalWorldTime());
        victim.setNoGravity(false);

        blackboard.set(CommonBlackboardKeys.TARGET, null);
        mob.setAttackTarget(null);

        cooldowns.set(AiKeys.CARRY_COOLDOWN, 200);
    }

    private boolean navigatorIsIdle(E mob) {
        SurfaceNavigator navigator = mob.getSurfaceNavigator();
        return navigator == null || navigator.remainingNodes() == 0;
    }

    private void navigate(E mob, HiveMemory hive) {
        SurfaceNavigator navigator = mob.getSurfaceNavigator();

        if (navigator == null) {
            pathAttemptFailedThisTick = true;
            pathFailureCount++;
            return;
        }

        switch (travel.moveTo(mob, hive, delivery.destination(), 1.0D, 0.28D, SurfaceRouteStyle.CARRYING)) {
            case UNREACHABLE:
            case STUCK:
                pathAttemptFailedThisTick = true;
                pathFailureCount++;
                break;
            default:
                break;
        }
    }

    private void faceToward(E mob, Vec3d target) {
        double dx = target.x - mob.posX;
        double dz = target.z - mob.posZ;
        float yaw = (float) (Math.atan2(dz, dx) * (180.0 / Math.PI)) - 90.0F;
        mob.rotationYaw = yaw;
        mob.renderYawOffset = yaw;
        mob.rotationYawHead = yaw;
    }
}
