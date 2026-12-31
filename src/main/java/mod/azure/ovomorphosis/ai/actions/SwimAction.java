package mod.azure.ovomorphosis.ai.actions;

import com.azure.azurecortex.api.action.Action;
import com.azure.azurecortex.api.action.ActionOutcome;
import com.azure.azurecortex.api.action.ActionStatus;
import com.azure.azurecortex.api.blackboard.Blackboard;
import com.azure.azurecortex.api.blackboard.CommonBlackboardKeys;
import com.azure.azurecortex.runtime.CooldownTracker;
import com.azure.azurecortex.util.McCompat;
import mod.azure.azurelib.util.math.Mth;
import net.minecraft.block.material.Material;
import net.minecraft.entity.EntityLiving;
import net.minecraft.entity.EntityLivingBase;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Vec3d;

import java.util.HashSet;
import java.util.Set;

import mod.azure.ovomorphosis.ai.util.ShoreFinder;
import mod.azure.ovomorphosis.entities.AbstractAlienEntity;
import mod.azure.ovomorphosis.util.AngleCompat;
import mod.azure.ovomorphosis.util.EntityCompat;

public final class SwimAction<E extends EntityLiving, G> implements Action<E, G> {

    private static final double SWIM_SPEED = 0.176D;

    private static final double RISE_SPEED = 0.16D;

    private static final double SINK_SPEED = 0.05D;

    private static final double HOP_SPEED = 0.5D;

    private static final double CLIMB_SPEED = 0.3D;

    private static final double SPACING = 2.0D;

    private static final double MAX_SPREAD = 0.1D;

    private static final double MIN_TURN_SPEED_SQR = 0.04D * 0.04D;

    private static final float TURN_SPEED = 14.0F;

    private static final int MAX_STALLED_TICKS = 80;

    private static final int MAX_REJECTED = 6;

    private static final int SEARCH_RETRY_TICKS = 40;

    private static final int FORGET_TICKS = 100;

    private static final int CLIMB_AFTER_TICKS = 25;

    private static final int MAX_HOP_TICKS = 25;

    private static final int MAX_CLIMB_TICKS = 300;

    private static final int MAX_CLIMB_FAILURES = 3;

    private static final double CLIMB_RANGE = 5.0D;

    private static final double CLIMBING_SPEED = 0.2D;

    private final int priority;

    private final boolean pursueTarget;

    private final Set<BlockPos> rejected = new HashSet<>();

    private ShoreFinder.Shore shore;

    private long lastTick;

    private long nextSearch;

    private int stalledTicks;

    private double closest;

    private int hopTicks;

    private int climbTicks;

    private int climbFailures;

    public SwimAction(int priority) {
        this(priority, true);
    }

    public SwimAction(int priority, boolean pursueTarget) {
        this.priority = priority;
        this.pursueTarget = pursueTarget;
    }

    public boolean needsShore(E mob) {
        boolean committed = shore != null && mob.world.getTotalWorldTime() - lastTick <= FORGET_TICKS;

        if (!mob.isInWater()) {
            return committed && (climbTicks > 0 || isHopping(mob));
        }

        return committed || mob.isInsideOfMaterial(Material.WATER);
    }

    @Override
    public void start(E mob, Blackboard blackboard, CooldownTracker cooldowns) {
        if (mob.world.getTotalWorldTime() - lastTick > FORGET_TICKS) {
            shore = null;
            rejected.clear();
            nextSearch = 0L;
        }

        resetProgress();
    }

    @Override
    public ActionOutcome<G> tick(E mob, Blackboard blackboard, CooldownTracker cooldowns) {
        if (EntityCompat.isDying(mob)) {
            return ActionOutcome.success();
        }

        lastTick = mob.world.getTotalWorldTime();

        if (shore != null && climbTicks > 0) {
            return climb(mob);
        }

        if (!mob.isInWater() && !mob.isInLava()) {
            if (shore != null && isHopping(mob)) {
                hopTicks++;
                glide(mob, shore.pos());
                return ActionOutcome.running();
            }

            shore = null;
            return ActionOutcome.success();
        }

        hopTicks = 0;
        EntityLivingBase target = pursueTarget ? blackboard.get(CommonBlackboardKeys.TARGET) : null;

        if (target != null && target.isEntityAlive()) {
            shore = null;
            swimTo(mob, target.getPositionVector().addVector(0.0D, target.height * 0.5D, 0.0D));
            return ActionOutcome.running();
        }

        BlockPos destination = blackboard.get(CommonBlackboardKeys.DESTINATION);

        if (destination != null && !mob.world.getBlockState(destination).getMaterial().isLiquid()) {
            shore = null;
            swimTo(mob, McCompat.atBottomCenterOf(destination));
            return ActionOutcome.running();
        }

        if (shore == null && lastTick >= nextSearch) {
            shore = ShoreFinder.find(mob, rejected);
            nextSearch = lastTick + SEARCH_RETRY_TICKS;
            resetProgress();

            if (shore == null) {
                rejected.clear();
            }
        }

        if (shore == null) {
            drift(mob);
            return ActionOutcome.running();
        }

        if (headAshore(mob, shore)) {
            shore = null;
            rejected.clear();
            return ActionOutcome.success();
        }

        return ActionOutcome.running();
    }

    @Override
    public void stop(E mob, Blackboard blackboard, CooldownTracker cooldowns, ActionStatus reason) {
        if (
            climbTicks > 0 && mob instanceof AbstractAlienEntity && ((AbstractAlienEntity) mob)
                .getSurfaceNavigator() != null
        ) {
            AbstractAlienEntity alien = (AbstractAlienEntity) mob;
            alien.getSurfaceNavigator().stop();
        }

        climbTicks = 0;
        hopTicks = 0;
    }

    @Override
    public boolean isInterruptible() {
        return true;
    }

    @Override
    public int priority() {
        return priority;
    }

    private void resetProgress() {
        stalledTicks = 0;
        climbTicks = 0;
        climbFailures = 0;
        closest = Double.MAX_VALUE;
    }

    private boolean isHopping(E mob) {
        return !mob.onGround && hopTicks < MAX_HOP_TICKS;
    }

    private void glide(E mob, BlockPos landing) {
        double offsetX = landing.getX() + 0.5D - mob.posX;
        double offsetZ = landing.getZ() + 0.5D - mob.posZ;
        double distance = Math.sqrt(offsetX * offsetX + offsetZ * offsetZ);

        if (distance > 0.1D) {
            double scale = Math.min(SWIM_SPEED, distance) / distance;
            McCompat.setMotion(mob, offsetX * scale, McCompat.motion(mob).y, offsetZ * scale);
        }
    }

    private boolean canClimbOut(E mob, ShoreFinder.Shore landing, double distance) {
        return distance <= CLIMB_RANGE
            && (landing.pos().getY() > landing.surface() + 1 || stalledTicks > CLIMB_AFTER_TICKS)
            && mob instanceof AbstractAlienEntity && ((AbstractAlienEntity) mob).getSurfaceNavigator() != null;
    }

    private ActionOutcome<G> climb(E mob) {
        if (!(mob instanceof AbstractAlienEntity) || ((AbstractAlienEntity) mob).getSurfaceNavigator() == null) {
            climbTicks = 0;
            return ActionOutcome.running();
        }

        AbstractAlienEntity alien = (AbstractAlienEntity) mob;

        switch (alien.getSurfaceNavigator().moveTo(shore.pos(), 0.4D, CLIMBING_SPEED)) {
            case ARRIVED:
                climbTicks = 0;
                shore = null;
                rejected.clear();
                return ActionOutcome.success();
            case UNREACHABLE:
            case STUCK:
                climbFailures++;
                break;
            case MOVING:
                break;
        }

        if (climbFailures >= MAX_CLIMB_FAILURES || ++climbTicks > MAX_CLIMB_TICKS) {
            alien.getSurfaceNavigator().stop();
            reject(shore);
        }

        return ActionOutcome.running();
    }

    private void reject(ShoreFinder.Shore landing) {
        if (rejected.size() >= MAX_REJECTED) {
            rejected.clear();
        }

        rejected.add(landing.pos());
        shore = null;
        nextSearch = 0L;
        resetProgress();
    }

    private void swimTo(E mob, Vec3d goal) {
        Vec3d offset = goal.subtract(mob.getPositionVector());
        double distance = offset.lengthVector();
        Vec3d movement = distance <= 0.5D ? Vec3d.ZERO : offset.scale(SWIM_SPEED / distance);
        move(mob, movement.add(spread(mob)));
    }

    private boolean headAshore(E mob, ShoreFinder.Shore landing) {
        Vec3d offset = McCompat.atBottomCenterOf(landing.pos()).subtract(mob.getPositionVector());
        double distance = Math.sqrt(offset.x * offset.x + offset.z * offset.z);

        if (distance <= 0.8D && !mob.isInsideOfMaterial(Material.WATER)) {
            return true;
        }

        if (distance < closest - 0.25D) {
            closest = distance;
            stalledTicks = 0;
        } else if (++stalledTicks > MAX_STALLED_TICKS) {
            reject(landing);
            return false;
        }

        if (canClimbOut(mob, landing, distance)) {
            climbTicks = 1;
            return false;
        }

        double scale = distance < 0.05D ? 0.0D : Math.min(SWIM_SPEED, distance) / distance;
        double floating = landing.surface() - mob.height * 0.4D;
        double rise = Mth.clamp((floating - mob.posY) * 0.2D, -SINK_SPEED, RISE_SPEED);
        move(mob, new Vec3d(offset.x * scale, rise, offset.z * scale).add(spread(mob)));
        return false;
    }

    private void drift(E mob) {
        Vec3d current = McCompat.motion(mob);
        Vec3d spread = spread(mob);
        McCompat.setMotion(mob, current.x * 0.5D + spread.x, 0.04D, current.z * 0.5D + spread.z);
    }

    private void move(E mob, Vec3d movement) {
        Vec3d velocity = movement;

        if (mob.collidedHorizontally) {
            if (mob.world.getCollisionBoxes(mob, mob.getEntityBoundingBox().offset(0.0D, 0.6D, 0.0D)).isEmpty()) {
                velocity = new Vec3d(movement.x, HOP_SPEED, movement.z);
            } else if (
                mob.world.getCollisionBoxes(mob, mob.getEntityBoundingBox().offset(0.0D, 0.2D, 0.0D)).isEmpty()
            ) {
                velocity = new Vec3d(movement.x, CLIMB_SPEED, movement.z);
            }
        }

        McCompat.setMotion(mob, velocity);
        mob.isAirBorne = true;
        turnTowards(mob, movement);
    }

    private Vec3d spread(E mob) {
        double pushX = 0.0D;
        double pushZ = 0.0D;

        for (
            AbstractAlienEntity other : mob.world.getEntitiesWithinAABB(
                AbstractAlienEntity.class,
                mob.getEntityBoundingBox().grow(SPACING),
                alien -> alien != mob && alien.isEntityAlive() && alien.isInWater()
            )
        ) {
            double awayX = mob.posX - other.posX;
            double awayZ = mob.posZ - other.posZ;
            double distance = Math.sqrt(awayX * awayX + awayZ * awayZ);

            if (distance < 0.1D) {
                double angle = mob.getEntityId() * 2.4D;
                awayX = Math.cos(angle);
                awayZ = Math.sin(angle);
                distance = 1.0D;
            }

            double strength = MAX_SPREAD * Math.max(0.0D, 1.0D - distance / (SPACING + mob.width)) / distance;
            pushX += awayX * strength;
            pushZ += awayZ * strength;
        }

        double length = Math.sqrt(pushX * pushX + pushZ * pushZ);
        double limit = length > MAX_SPREAD ? MAX_SPREAD / length : 1.0D;
        return new Vec3d(pushX * limit, 0.0D, pushZ * limit);
    }

    private void turnTowards(E mob, Vec3d movement) {
        if (movement.x * movement.x + movement.z * movement.z < MIN_TURN_SPEED_SQR) {
            return;
        }

        float wanted = (float) (Math.atan2(movement.z, movement.x) * Mth.RAD_TO_DEG) - 90.0F;
        float yaw = AngleCompat.approachDegrees(mob.rotationYaw, wanted, TURN_SPEED);
        mob.rotationYaw = yaw;
        mob.renderYawOffset = yaw;
        mob.rotationYawHead = yaw;
        mob.getLookHelper()
            .setLookPosition(
                mob.posX + movement.x * 8.0D,
                (mob.posY + mob.getEyeHeight()),
                mob.posZ + movement.z * 8.0D,
                30.0F,
                30.0F
            );
    }
}
