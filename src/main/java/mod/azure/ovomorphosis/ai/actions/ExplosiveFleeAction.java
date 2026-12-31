package mod.azure.ovomorphosis.ai.actions;

import com.azure.azurecortex.api.action.Action;
import com.azure.azurecortex.api.action.ActionOutcome;
import com.azure.azurecortex.api.action.ActionStatus;
import com.azure.azurecortex.api.blackboard.Blackboard;
import com.azure.azurecortex.api.blackboard.CommonBlackboardKeys;
import com.azure.azurecortex.config.CortexConfig;
import com.azure.azurecortex.goap.PlanFailureReason;
import com.azure.azurecortex.navigation.movement.MovementController;
import com.azure.azurecortex.runtime.CooldownTracker;
import com.azure.azurecortex.runtime.CortexDebug;
import com.azure.azurecortex.runtime.InterruptCategory;
import com.azure.azurecortex.util.McCompat;
import net.minecraft.entity.Entity;
import net.minecraft.entity.EntityLiving;
import net.minecraft.entity.item.EntityTNTPrimed;
import net.minecraft.entity.monster.EntityCreeper;
import net.minecraft.util.math.AxisAlignedBB;
import net.minecraft.util.math.Vec3d;

import java.util.Comparator;

import mod.azure.ovomorphosis.util.EntityCompat;

public final class ExplosiveFleeAction<E extends EntityLiving, G> implements Action<E, G> {

    private static final double STUCK_THRESHOLD = 0.05D;

    private static final int STUCK_TICKS_THRESHOLD = 30;

    private final double speed;

    private final double detectionRadius;

    private final double safeDistanceSqr;

    private final int priority;

    private final int[] steerBias = { 0 };

    private int stuckTicks;

    private Vec3d lastPosition;

    public ExplosiveFleeAction(double speed, double detectionRadius, double safeDistance, int priority) {
        this.speed = speed;
        this.detectionRadius = detectionRadius;
        this.safeDistanceSqr = safeDistance * safeDistance;
        this.priority = priority;
    }

    @Override
    public void start(E mob, Blackboard blackboard, CooldownTracker cooldowns) {
        cooldowns.set(CommonBlackboardKeys.PASSIVE_DECISION, 1);
        this.stuckTicks = 0;
        this.lastPosition = mob.getPositionVector();
        EntityCompat.setAggressive(mob, false);
        mob.getNavigator().clearPath();
    }

    @Override
    public ActionOutcome<G> tick(E mob, Blackboard blackboard, CooldownTracker cooldowns) {
        if (mob.getHealth() <= 0) {
            return ActionOutcome.failed();
        }

        Entity explosive = nearestExplosive(mob, detectionRadius);
        if (explosive == null || mob.getDistanceSq(explosive) >= safeDistanceSqr) {
            slowDown(mob);
            return ActionOutcome.success();
        }

        Vec3d current = mob.getPositionVector();
        double displacement = current.distanceTo(lastPosition);
        lastPosition = current;

        if (displacement < STUCK_THRESHOLD) {
            stuckTicks++;
        } else {
            stuckTicks = Math.max(0, stuckTicks - 1);
        }

        if (stuckTicks >= STUCK_TICKS_THRESHOLD) {
            return ActionOutcome.failed(PlanFailureReason.FAILED_STUCK);
        }

        Vec3d awayFromExplosive = mob.getPositionVector().subtract(explosive.getPositionVector());
        Vec3d horizontal = new Vec3d(awayFromExplosive.x, 0.0D, awayFromExplosive.z);

        if (McCompat.lengthSqr(horizontal) < 0.0001D) {
            double angle = mob.getRNG().nextDouble() * Math.PI * 2.0D;
            horizontal = new Vec3d(Math.cos(angle), 0.0D, Math.sin(angle));
        }

        Vec3d desired = horizontal.normalize().scale(speed);
        Vec3d safe = MovementController.findSafeMovement(mob, desired, steerBias);

        if (safe.equals(Vec3d.ZERO)) {
            stuckTicks += 3;
            return ActionOutcome.running();
        }

        McCompat.setMotion(mob, safe.x, McCompat.motion(mob).y, safe.z);
        mob.isAirBorne = true;

        float yaw = (float) (Math.atan2(safe.z, safe.x) * (180.0D / Math.PI)) - 90.0F;
        mob.rotationYaw = yaw;
        mob.renderYawOffset = yaw;
        mob.rotationYawHead = yaw;
        EntityCompat.setAggressive(mob, false);

        Vec3d debugTarget = mob.getPositionVector().add(safe.scale(6.0D));
        if (CortexConfig.get().enablePathfindingDebug)
            CortexDebug.sendParticlePath(
                mob,
                mob.getPositionVector(),
                debugTarget
            );
        return ActionOutcome.running();
    }

    @Override
    public void stop(E mob, Blackboard blackboard, CooldownTracker cooldowns, ActionStatus reason) {
        slowDown(mob);
    }

    @Override
    public boolean isInterruptible() {
        return false;
    }

    @Override
    public InterruptCategory interruptCategory() {
        return InterruptCategory.EMERGENCY;
    }

    @Override
    public int priority() {
        return priority;
    }

    public boolean hasNearbyExplosive(E mob) {
        Entity explosive = nearestExplosive(mob, detectionRadius);
        return explosive != null;
    }

    public static boolean hasNearbyExplosive(EntityLiving mob, double radius) {
        return nearestExplosive(mob, radius) != null;
    }

    private static Entity nearestExplosive(EntityLiving mob, double radius) {
        AxisAlignedBB searchBox = mob.getEntityBoundingBox().grow(radius);

        return mob.world
            .getEntitiesInAABBexcluding(mob, searchBox, ExplosiveFleeAction::isActiveExplosive)
            .stream()
            .min(Comparator.comparingDouble(entity -> mob.getDistanceSq(entity)))
            .orElse(null);
    }

    private static boolean isActiveExplosive(Entity entity) {
        if (entity instanceof EntityTNTPrimed) {
            return entity.isEntityAlive();
        }

        if (entity instanceof EntityCreeper) {
            EntityCreeper creeper = (EntityCreeper) entity;
            return creeper.isEntityAlive() && (creeper.hasIgnited() || creeper.getCreeperState() > 0);
        }

        return false;
    }

    private void slowDown(E mob) {
        McCompat.setMotion(mob, McCompat.motion(mob).x * 0.25D, McCompat.motion(mob).y, McCompat.motion(mob).z * 0.25D);
    }
}
