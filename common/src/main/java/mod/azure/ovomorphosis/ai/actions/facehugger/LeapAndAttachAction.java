package mod.azure.ovomorphosis.ai.actions.facehugger;

import com.azure.azurecortex.api.action.Action;
import com.azure.azurecortex.api.action.ActionOutcome;
import com.azure.azurecortex.api.action.ActionStatus;
import com.azure.azurecortex.api.blackboard.Blackboard;
import com.azure.azurecortex.api.blackboard.CommonBlackboardKeys;
import com.azure.azurecortex.goap.PlanFailureReason;
import com.azure.azurecortex.runtime.CooldownTracker;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.phys.Vec3;

import mod.azure.ovomorphosis.CommonMod;
import mod.azure.ovomorphosis.ai.util.TargetingUtils;
import mod.azure.ovomorphosis.entities.facehugger.FacehuggerEntity;
import mod.azure.ovomorphosis.infection.InfectionManager;
import mod.azure.ovomorphosis.util.MobUtils;

public final class LeapAndAttachAction<E extends FacehuggerEntity, G> implements Action<E, G> {

    private static final int WIND_UP_TICKS = 22;

    private static final int MIN_FLIGHT_TICKS = 4;

    private static final int MAX_FLIGHT_TICKS = 12;

    private static final double AIR_FRICTION = 0.91D;

    private static final double GROUND_FRICTION = 0.546D;

    private static final double VERTICAL_DRAG = 0.98D;

    private int attachedTicks = 0;

    private int leapCooldown = 0;

    private int windUpTicks = -1;

    private boolean inAir = false;

    private int flightTicks = 0;

    public LeapAndAttachAction() {}

    @Override
    public void start(E mob, Blackboard blackboard, CooldownTracker cooldowns) {
        cooldowns.set(CommonBlackboardKeys.PASSIVE_DECISION, 1);
        attachedTicks = 0;
        leapCooldown = 0;
        windUpTicks = -1;
        inAir = !mob.onGround() && !mob.isClinging() && !mob.isInWater() && !mob.isAttachedToHost();
        flightTicks = 0;
        mob.setAggressive(true);
    }

    @Override
    public ActionOutcome<G> tick(E mob, Blackboard blackboard, CooldownTracker cooldowns) {
        if (mob.getHealth() <= 0) {
            return ActionOutcome.failed();
        }

        if (mob.isAttachedToHost()) {
            attachedTicks++;

            if (attachedTicks >= CommonMod.getConfig().entityConfigs.facehuggerConfigs.facehuggerAttachMaxTicks) {
                mob.stopRiding();
                mob.setIsInfertile(true);
                if (mob.level() instanceof ServerLevel serverLevel)
                    mob.kill(serverLevel);
                return ActionOutcome.success();
            }

            mob.setDeltaMovement(Vec3.ZERO);
            mob.needsSync = false;
            return ActionOutcome.running();
        }

        var target = blackboard.get(CommonBlackboardKeys.TARGET);
        if (target == null || !target.isAlive()) {
            return ActionOutcome.failed(PlanFailureReason.FAILED_TARGET_LOST);
        }

        if (!TargetingUtils.faceHuggerTest(mob, target)) {
            blackboard.set(CommonBlackboardKeys.TARGET, null);
            return ActionOutcome.failed(PlanFailureReason.FAILED_PRECONDITION);
        }

        if (
            mob.distanceToSqr(target) <= 0.15D * 0.15D
                || mob.getBoundingBox()
                    .inflate(mob.isInWater() || inAir ? 0.3D : 0.05D)
                    .intersects(target.getBoundingBox())
        ) {
            if (target.isBlocking() || MobUtils.hasBlockingHelmet(target)) {
                detach(mob);
                var knockback = mob.position().subtract(target.position()).normalize().scale(0.4D);
                mob.setDeltaMovement(knockback.x, 0.3D, knockback.z);
                mob.needsSync = true;
                endWindUp(mob);
                inAir = false;

                var helmetBlocked = MobUtils.hasBlockingHelmet(target);
                leapCooldown = helmetBlocked ? 40 : 30;
                mob.playSound(
                    helmetBlocked ? SoundEvents.ITEM_BREAK.value() : SoundEvents.SHIELD_BLOCK.value(),
                    1.0F,
                    1.0F
                );

                if (helmetBlocked) {
                    MobUtils.punishBlockingHelmet(target);
                }

                return ActionOutcome.running();
            }
            if (!TargetingUtils.faceHuggerTest(mob, target)) {
                blackboard.set(CommonBlackboardKeys.TARGET, null);
                return ActionOutcome.failed(PlanFailureReason.FAILED_PRECONDITION);
            }
            endWindUp(mob);
            mob.grabTarget(target);
            attachedTicks = 0;
            inAir = false;

            if (mob.level() instanceof ServerLevel) {
                InfectionManager.infect(target, target.getRandom().nextInt());
            }

            return ActionOutcome.running();
        }

        if (inAir) {
            flightTicks++;
        }

        if (inAir && (mob.onGround() || hasGrabbedWall(mob))) {
            inAir = false;
            windUpTicks = -1;
            leapCooldown = 10;
            blackboard.set(CommonBlackboardKeys.TARGET, target);
            return mob.distanceToSqr(target) <= 1.5D * 1.5D
                ? ActionOutcome.running()
                : ActionOutcome.failed(PlanFailureReason.FAILED_PRECONDITION);
        }

        if (leapCooldown > 0) {
            leapCooldown--;
        }

        var distSqr = mob.distanceToSqr(target);

        if (windUpTicks >= 0 && distSqr > 4.0D * 4.0D) {
            endWindUp(mob);
            blackboard.set(CommonBlackboardKeys.TARGET, target);
            return ActionOutcome.failed(PlanFailureReason.FAILED_PRECONDITION);
        }

        if (mob.isInWater() && distSqr <= 4.0D * 4.0D) {
            var toTarget = target.position().subtract(mob.position());
            if (toTarget.lengthSqr() > 0.001D) {
                var movement = toTarget.normalize().scale(0.25D);
                mob.setDeltaMovement(movement);
                mob.needsSync = true;
            }
            return ActionOutcome.running();
        }

        if (inAir) {
            return ActionOutcome.running();
        }

        if ((mob.onGround() || mob.isClinging()) && distSqr <= 4.0D * 4.0D) {
            if (leapCooldown > 0) {
                return ActionOutcome.running();
            }

            if (!TargetingUtils.hasMeleeLineOfSight(mob, target)) {
                return ActionOutcome.failed(PlanFailureReason.FAILED_PRECONDITION);
            }

            holdStill(mob);
            faceTarget(mob, target);

            if (windUpTicks < 0) {
                windUpTicks = 0;
                mob.setWindingUp(true);
                mob.animationDispatcher.serverWindUp();
                return ActionOutcome.running();
            }

            if (++windUpTicks >= WIND_UP_TICKS) {
                endWindUp(mob);
                launch(mob, target);
            }

            return ActionOutcome.running();
        }

        return ActionOutcome.failed(PlanFailureReason.FAILED_PRECONDITION);
    }

    @Override
    public void stop(E mob, Blackboard blackboard, CooldownTracker cooldowns, ActionStatus reason) {
        attachedTicks = 0;
        leapCooldown = 0;
        endWindUp(mob);
        inAir = false;

        if (!mob.isAttachedToHost()) {
            mob.resetAnimationState();
        }
    }

    private void launch(E mob, LivingEntity target) {
        var grounded = mob.onGround() && !mob.isClinging();
        detach(mob);

        var offset = new Vec3(target.getX(), target.getY(0.6D), target.getZ()).subtract(mob.position());
        var distance = offset.length();
        var ticks = Math.clamp(Math.round(distance * 2.0D) + (grounded ? 3 : 1), MIN_FLIGHT_TICKS, MAX_FLIGHT_TICKS);
        var horizontalReach = 0.0D;
        var verticalReach = 0.0D;
        var drop = 0.0D;
        var horizontalSpeed = 1.0D;
        var verticalSpeed = 1.0D;
        var fallSpeed = 0.0D;

        for (var tick = 0; tick < ticks; tick++) {
            horizontalReach += horizontalSpeed;
            verticalReach += verticalSpeed;
            drop -= fallSpeed;
            horizontalSpeed *= grounded && tick == 0 ? GROUND_FRICTION : AIR_FRICTION;
            verticalSpeed *= VERTICAL_DRAG;
            fallSpeed = (fallSpeed - mob.getGravity()) * VERTICAL_DRAG;
        }

        mob.setDeltaMovement(
            offset.x / horizontalReach,
            (offset.y + drop) / verticalReach,
            offset.z / horizontalReach
        );
        mob.needsSync = true;
        inAir = true;
        flightTicks = 0;
        leapCooldown = 15;
    }

    private boolean hasGrabbedWall(E mob) {
        if (flightTicks < MIN_FLIGHT_TICKS || !mob.horizontalCollision && !mob.verticalCollision) {
            return false;
        }

        var navigator = mob.getSurfaceNavigator();
        return navigator != null && navigator.grabSurface();
    }

    private void holdStill(E mob) {
        if (!mob.isClinging()) {
            mob.setDeltaMovement(0.0D, mob.getDeltaMovement().y, 0.0D);
        }
    }

    private void faceTarget(E mob, LivingEntity target) {
        var offset = target.position().subtract(mob.position());

        if (offset.horizontalDistanceSqr() > 0.0001D) {
            var yaw = (float) (Mth.atan2(offset.z, offset.x) * Mth.RAD_TO_DEG) - 90.0F;
            mob.setYRot(yaw);
            mob.yBodyRot = yaw;
            mob.yHeadRot = yaw;
        }

        if (mob.isClinging()) {
            var normal = Vec3.atLowerCornerOf(mob.getAttachFace().getUnitVec3i());
            var along = offset.subtract(normal.scale(offset.dot(normal)));

            if (along.lengthSqr() > 0.01D) {
                mob.setCrawlForward(along.normalize());
            }
        }
    }

    private void detach(E mob) {
        var navigator = mob.getSurfaceNavigator();

        if (navigator != null) {
            navigator.release();
        }
    }

    private void endWindUp(E mob) {
        if (windUpTicks >= 0) {
            mob.setWindingUp(false);
            mob.animationDispatcher.serverStopWindUp();
        }
        windUpTicks = -1;
    }

    @Override
    public boolean isInterruptible() {
        return true;
    }

    @Override
    public int priority() {
        return 30;
    }
}
