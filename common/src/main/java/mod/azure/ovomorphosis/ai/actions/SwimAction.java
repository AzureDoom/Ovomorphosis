package mod.azure.ovomorphosis.ai.actions;

import com.azure.azurecortex.api.action.Action;
import com.azure.azurecortex.api.action.ActionOutcome;
import com.azure.azurecortex.api.action.ActionStatus;
import com.azure.azurecortex.api.blackboard.Blackboard;
import com.azure.azurecortex.api.blackboard.CommonBlackboardKeys;
import com.azure.azurecortex.runtime.CooldownTracker;
import net.minecraft.core.BlockPos;
import net.minecraft.tags.FluidTags;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.phys.Vec3;

import java.util.HashSet;
import java.util.Set;

import mod.azure.ovomorphosis.ai.util.ShoreFinder;
import mod.azure.ovomorphosis.entities.AbstractAlienEntity;

public final class SwimAction<E extends Mob, G> implements Action<E, G> {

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
        var committed = shore != null && mob.level().getGameTime() - lastTick <= FORGET_TICKS;

        if (!mob.isInWater()) {
            return committed && (climbTicks > 0 || isHopping(mob));
        }

        return committed || mob.isEyeInFluid(FluidTags.WATER);
    }

    @Override
    public void start(E mob, Blackboard blackboard, CooldownTracker cooldowns) {
        if (mob.level().getGameTime() - lastTick > FORGET_TICKS) {
            shore = null;
            rejected.clear();
            nextSearch = 0L;
        }

        resetProgress();
    }

    @Override
    public ActionOutcome<G> tick(E mob, Blackboard blackboard, CooldownTracker cooldowns) {
        if (mob.isDeadOrDying()) {
            return ActionOutcome.success();
        }

        lastTick = mob.level().getGameTime();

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
        var target = pursueTarget ? blackboard.get(CommonBlackboardKeys.TARGET) : null;

        if (target != null && target.isAlive()) {
            shore = null;
            swimTo(mob, target.position().add(0.0D, target.getBbHeight() * 0.5D, 0.0D));
            return ActionOutcome.running();
        }

        var destination = blackboard.get(CommonBlackboardKeys.DESTINATION);

        if (destination != null && mob.level().getFluidState(destination).isEmpty()) {
            shore = null;
            swimTo(mob, Vec3.atBottomCenterOf(destination));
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
        if (climbTicks > 0 && mob instanceof AbstractAlienEntity alien && alien.getSurfaceNavigator() != null) {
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
        return !mob.onGround() && hopTicks < MAX_HOP_TICKS;
    }

    private void glide(E mob, BlockPos landing) {
        var offsetX = landing.getX() + 0.5D - mob.getX();
        var offsetZ = landing.getZ() + 0.5D - mob.getZ();
        var distance = Math.sqrt(offsetX * offsetX + offsetZ * offsetZ);

        if (distance > 0.1D) {
            var scale = Math.min(SWIM_SPEED, distance) / distance;
            mob.setDeltaMovement(offsetX * scale, mob.getDeltaMovement().y, offsetZ * scale);
        }
    }

    private boolean canClimbOut(E mob, ShoreFinder.Shore landing, double distance) {
        return distance <= CLIMB_RANGE
            && (landing.pos().getY() > landing.surface() + 1 || stalledTicks > CLIMB_AFTER_TICKS)
            && mob instanceof AbstractAlienEntity alien && alien.getSurfaceNavigator() != null;
    }

    private ActionOutcome<G> climb(E mob) {
        if (!(mob instanceof AbstractAlienEntity alien) || alien.getSurfaceNavigator() == null) {
            climbTicks = 0;
            return ActionOutcome.running();
        }

        switch (alien.getSurfaceNavigator().moveTo(shore.pos(), 0.4D, CLIMBING_SPEED)) {
            case ARRIVED -> {
                climbTicks = 0;
                shore = null;
                rejected.clear();
                return ActionOutcome.success();
            }
            case UNREACHABLE, STUCK -> climbFailures++;
            case MOVING -> {}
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

    private void swimTo(E mob, Vec3 goal) {
        var offset = goal.subtract(mob.position());
        var distance = offset.length();
        var movement = distance <= 0.5D ? Vec3.ZERO : offset.scale(SWIM_SPEED / distance);
        move(mob, movement.add(spread(mob)));
    }

    private boolean headAshore(E mob, ShoreFinder.Shore landing) {
        var offset = Vec3.atBottomCenterOf(landing.pos()).subtract(mob.position());
        var distance = Math.sqrt(offset.x * offset.x + offset.z * offset.z);

        if (distance <= 0.8D && !mob.isEyeInFluid(FluidTags.WATER)) {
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

        var scale = distance < 0.05D ? 0.0D : Math.min(SWIM_SPEED, distance) / distance;
        var floating = landing.surface() - mob.getBbHeight() * 0.4D;
        var rise = Mth.clamp((floating - mob.getY()) * 0.2D, -SINK_SPEED, RISE_SPEED);
        move(mob, new Vec3(offset.x * scale, rise, offset.z * scale).add(spread(mob)));
        return false;
    }

    private void drift(E mob) {
        var current = mob.getDeltaMovement();
        var spread = spread(mob);
        mob.setDeltaMovement(current.x * 0.5D + spread.x, 0.04D, current.z * 0.5D + spread.z);
    }

    private void move(E mob, Vec3 movement) {
        var velocity = movement;

        if (mob.horizontalCollision) {
            if (mob.level().noCollision(mob, mob.getBoundingBox().move(0.0D, 0.6D, 0.0D))) {
                velocity = new Vec3(movement.x, HOP_SPEED, movement.z);
            } else if (mob.level().noCollision(mob, mob.getBoundingBox().move(0.0D, 0.2D, 0.0D))) {
                velocity = new Vec3(movement.x, CLIMB_SPEED, movement.z);
            }
        }

        mob.setDeltaMovement(velocity);
        mob.hasImpulse = true;
        turnTowards(mob, movement);
    }

    private Vec3 spread(E mob) {
        var pushX = 0.0D;
        var pushZ = 0.0D;

        for (
            var other : mob.level()
                .getEntitiesOfClass(
                    AbstractAlienEntity.class,
                    mob.getBoundingBox().inflate(SPACING),
                    alien -> alien != mob && alien.isAlive() && alien.isInWater()
                )
        ) {
            var awayX = mob.getX() - other.getX();
            var awayZ = mob.getZ() - other.getZ();
            var distance = Math.sqrt(awayX * awayX + awayZ * awayZ);

            if (distance < 0.1D) {
                var angle = mob.getId() * 2.4D;
                awayX = Math.cos(angle);
                awayZ = Math.sin(angle);
                distance = 1.0D;
            }

            var strength = MAX_SPREAD * Math.max(0.0D, 1.0D - distance / (SPACING + mob.getBbWidth())) / distance;
            pushX += awayX * strength;
            pushZ += awayZ * strength;
        }

        var length = Math.sqrt(pushX * pushX + pushZ * pushZ);
        var limit = length > MAX_SPREAD ? MAX_SPREAD / length : 1.0D;
        return new Vec3(pushX * limit, 0.0D, pushZ * limit);
    }

    private void turnTowards(E mob, Vec3 movement) {
        if (movement.x * movement.x + movement.z * movement.z < MIN_TURN_SPEED_SQR) {
            return;
        }

        var wanted = (float) (Mth.atan2(movement.z, movement.x) * Mth.RAD_TO_DEG) - 90.0F;
        var yaw = Mth.approachDegrees(mob.getYRot(), wanted, TURN_SPEED);
        mob.setYRot(yaw);
        mob.yBodyRot = yaw;
        mob.yHeadRot = yaw;
        mob.getLookControl().setLookAt(mob.getX() + movement.x * 8.0D, mob.getEyeY(), mob.getZ() + movement.z * 8.0D);
    }
}
