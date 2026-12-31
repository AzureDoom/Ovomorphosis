package mod.azure.ovomorphosis.ai.actions.facehugger;

import com.azure.azurecortex.api.action.Action;
import com.azure.azurecortex.api.action.ActionOutcome;
import com.azure.azurecortex.api.action.ActionStatus;
import com.azure.azurecortex.api.blackboard.Blackboard;
import com.azure.azurecortex.api.blackboard.CommonBlackboardKeys;
import com.azure.azurecortex.goap.PlanFailureReason;
import com.azure.azurecortex.runtime.CooldownTracker;
import com.azure.azurecortex.util.McCompat;
import mod.azure.azurelib.util.math.Mth;
import net.minecraft.entity.EntityLivingBase;
import net.minecraft.init.SoundEvents;
import net.minecraft.util.math.Vec3d;
import net.minecraft.world.WorldServer;

import mod.azure.ovomorphosis.CommonMod;
import mod.azure.ovomorphosis.ai.crawl.SurfaceNavigator;
import mod.azure.ovomorphosis.ai.util.TargetingUtils;
import mod.azure.ovomorphosis.entities.facehugger.FacehuggerEntity;
import mod.azure.ovomorphosis.infection.InfectionManager;
import mod.azure.ovomorphosis.util.EntityCompat;
import mod.azure.ovomorphosis.util.MobUtils;

public final class LeapAndAttachAction<E extends FacehuggerEntity, G> implements Action<E, G> {

    private static final double GRAVITY = 0.08D;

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
        inAir = !mob.onGround && !mob.isClinging() && !mob.isInWater() && !mob.isAttachedToHost();
        flightTicks = 0;
        EntityCompat.setAggressive(mob, true);
    }

    @Override
    public ActionOutcome<G> tick(E mob, Blackboard blackboard, CooldownTracker cooldowns) {
        if (mob.getHealth() <= 0) {
            return ActionOutcome.failed();
        }

        if (mob.isAttachedToHost()) {
            attachedTicks++;

            if (attachedTicks >= CommonMod.getConfig().entityConfigs.facehuggerConfigs.facehuggerAttachMaxTicks) {
                EntityCompat.dismount(mob);
                mob.setIsInfertile(true);
                mob.onKillCommand();
                return ActionOutcome.success();
            }

            McCompat.setMotion(mob, Vec3d.ZERO);
            mob.isAirBorne = false;
            return ActionOutcome.running();
        }

        EntityLivingBase target = blackboard.get(CommonBlackboardKeys.TARGET);
        if (target == null || !target.isEntityAlive()) {
            return ActionOutcome.failed(PlanFailureReason.FAILED_TARGET_LOST);
        }

        if (!TargetingUtils.faceHuggerTest(mob, target)) {
            blackboard.set(CommonBlackboardKeys.TARGET, null);
            return ActionOutcome.failed(PlanFailureReason.FAILED_PRECONDITION);
        }

        mob.faceTarget(target, 30.0F);

        if (
            mob.getDistanceSq(target) <= 0.15D * 0.15D
                || mob.getEntityBoundingBox()
                    .grow(mob.isInWater() || inAir ? 0.3D : 0.05D)
                    .intersects(target.getEntityBoundingBox())
        ) {
            if (target.isActiveItemStackBlocking() || MobUtils.hasBlockingHelmet(target)) {
                detach(mob);
                Vec3d knockback = mob.getPositionVector().subtract(target.getPositionVector()).normalize().scale(0.4D);
                McCompat.setMotion(mob, knockback.x, 0.3D, knockback.z);
                mob.isAirBorne = true;
                endWindUp(mob);
                inAir = false;

                boolean helmetBlocked = MobUtils.hasBlockingHelmet(target);
                leapCooldown = helmetBlocked ? 40 : 30;
                mob.playSound(
                    helmetBlocked ? SoundEvents.ENTITY_ITEM_BREAK : SoundEvents.ITEM_SHIELD_BLOCK,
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

            if (mob.world instanceof WorldServer) {
                InfectionManager.infect(target, target.getRNG().nextInt());
            }

            return ActionOutcome.running();
        }

        if (inAir) {
            flightTicks++;
        }

        if (inAir && (mob.onGround || hasGrabbedWall(mob))) {
            inAir = false;
            windUpTicks = -1;
            leapCooldown = 10;
            blackboard.set(CommonBlackboardKeys.TARGET, target);
            return mob.getDistanceSq(target) <= 1.5D * 1.5D
                ? ActionOutcome.running()
                : ActionOutcome.failed(PlanFailureReason.FAILED_PRECONDITION);
        }

        if (leapCooldown > 0) {
            leapCooldown--;
        }

        double distSqr = mob.getDistanceSq(target);

        if (windUpTicks >= 0 && distSqr > 4.0D * 4.0D) {
            endWindUp(mob);
            blackboard.set(CommonBlackboardKeys.TARGET, target);
            return ActionOutcome.failed(PlanFailureReason.FAILED_PRECONDITION);
        }

        if (mob.isInWater() && distSqr <= 4.0D * 4.0D) {
            Vec3d toTarget = target.getPositionVector().subtract(mob.getPositionVector());
            if (McCompat.lengthSqr(toTarget) > 0.001D) {
                Vec3d movement = toTarget.normalize().scale(0.25D);
                McCompat.setMotion(mob, movement);
                mob.isAirBorne = true;
            }
            return ActionOutcome.running();
        }

        if (inAir) {
            return ActionOutcome.running();
        }

        if ((mob.onGround || mob.isClinging()) && distSqr <= 4.0D * 4.0D) {
            if (leapCooldown > 0) {
                return ActionOutcome.running();
            }

            if (!TargetingUtils.hasMeleeLineOfSight(mob, target)) {
                return ActionOutcome.failed(PlanFailureReason.FAILED_PRECONDITION);
            }

            holdStill(mob);

            if (windUpTicks < 0) {
                windUpTicks = 0;
                mob.setWindingUp(true);
                mob.animationDispatcher.serverWindUp();
                return ActionOutcome.running();
            }

            if (++windUpTicks >= WIND_UP_TICKS) {
                endWindUp(mob);
                mob.faceTarget(target, 180.0F);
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

    private void launch(E mob, EntityLivingBase target) {
        boolean grounded = mob.onGround && !mob.isClinging();
        detach(mob);

        Vec3d offset = new Vec3d(target.posX, (target.posY + target.height * 0.6D), target.posZ).subtract(
            mob.getPositionVector()
        );
        double distance = offset.lengthVector();
        int ticks = Mth.clamp(
            (int) Math.round(distance * 2.0D) + (grounded ? 3 : 1),
            MIN_FLIGHT_TICKS,
            MAX_FLIGHT_TICKS
        );
        double horizontalReach = 0.0D;
        double verticalReach = 0.0D;
        double drop = 0.0D;
        double horizontalSpeed = 1.0D;
        double verticalSpeed = 1.0D;
        double fallSpeed = 0.0D;

        for (int tick = 0; tick < ticks; tick++) {
            horizontalReach += horizontalSpeed;
            verticalReach += verticalSpeed;
            drop -= fallSpeed;
            horizontalSpeed *= grounded && tick == 0 ? GROUND_FRICTION : AIR_FRICTION;
            verticalSpeed *= VERTICAL_DRAG;
            fallSpeed = (fallSpeed - GRAVITY) * VERTICAL_DRAG;
        }

        McCompat.setMotion(
            mob,
            offset.x / horizontalReach,
            (offset.y + drop) / verticalReach,
            offset.z / horizontalReach
        );
        mob.isAirBorne = true;
        inAir = true;
        flightTicks = 0;
        leapCooldown = 15;
    }

    private boolean hasGrabbedWall(E mob) {
        if (flightTicks < MIN_FLIGHT_TICKS || !mob.collidedHorizontally && !mob.collidedVertically) {
            return false;
        }

        SurfaceNavigator navigator = mob.getSurfaceNavigator();
        return navigator != null && navigator.grabSurface();
    }

    private void holdStill(E mob) {
        if (!mob.isClinging()) {
            McCompat.setMotion(mob, 0.0D, McCompat.motion(mob).y, 0.0D);
        }
    }

    private void detach(E mob) {
        SurfaceNavigator navigator = mob.getSurfaceNavigator();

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
