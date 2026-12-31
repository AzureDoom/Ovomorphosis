package mod.azure.ovomorphosis.ai.actions.xenomorph;

import com.azure.azurecortex.action.combat.MeleeHitResolver;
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
import net.minecraft.util.math.Vec3d;

import java.util.function.Consumer;

import mod.azure.ovomorphosis.ai.crawl.SurfaceNavigator;
import mod.azure.ovomorphosis.ai.util.TargetingUtils;
import mod.azure.ovomorphosis.entities.AbstractAlienEntity;
import mod.azure.ovomorphosis.util.AngleCompat;
import mod.azure.ovomorphosis.util.EntityCompat;

public final class LungeAction<E extends AbstractAlienEntity, G> implements Action<E, G> {

    private enum Phase {
        WIND_UP,
        AIRBORNE
    }

    private static final double GRAVITY = 0.08D;

    private static final double KITING_DOT_THRESHOLD = 0.25D;

    private static final double MIN_KITING_SPEED = 0.05D;

    private static final float NON_KITE_LUNGE_CHANCE = 0.25f;

    private static final double STRIKE_REACH = 1.2D;

    private static final double LANDING_REACH = 2.8D;

    private static final double LAUNCH_VELOCITY = 0.42D;

    private static final double MIN_SPEED = 0.5D;

    private static final double MAX_SPEED = 1.15D;

    private static final double STRUCK_SPEED_FACTOR = 0.5D;

    private static final int MAX_FLIGHT_TICKS = 30;

    private static final int MAX_BLOCKED_TICKS = 3;

    private static final int LUNGE_COOLDOWN_TICKS = 80;

    private static final int INTERRUPTED_COOLDOWN_TICKS = 20;

    private Phase phase;

    private int phaseAge;

    private Vec3d lungeDir;

    private double lungeSpeed;

    private int flightTicks;

    private int blockedTicks;

    private boolean struck;

    private final int priority;

    private final int launchTick;

    private final int inAirTick;

    private final Consumer<E> windUpAnimation;

    private final Consumer<E> lungeAnimation;

    private final Consumer<E> stopAnimation;

    public LungeAction(
        int priority,
        int launchTick,
        int inAirTick,
        Consumer<E> windUpAnimation,
        Consumer<E> lungeAnimation,
        Consumer<E> stopAnimation
    ) {
        this.priority = priority;
        this.launchTick = launchTick;
        this.inAirTick = inAirTick;
        this.windUpAnimation = windUpAnimation;
        this.lungeAnimation = lungeAnimation;
        this.stopAnimation = stopAnimation;
    }

    public static boolean canLunge(AbstractAlienEntity mob, EntityLivingBase target, CooldownTracker cooldowns) {
        if (cooldowns.isOnCooldown(CommonBlackboardKeys.LUNGE_COOLDOWN))
            return false;

        double distSq = mob.getDistanceSq(target);
        if (distSq < 3.0 * 3.0 || distSq > 14.0 * 14.0)
            return false;

        if (!mob.onGround || mob.isClinging())
            return false;

        if (!isTargetKiting(mob, target) && mob.getRNG().nextFloat() >= NON_KITE_LUNGE_CHANCE)
            return false;

        return hasClearFlightPath(mob, target);
    }

    private static boolean hasClearFlightPath(AbstractAlienEntity mob, EntityLivingBase target) {
        if (!MeleeHitResolver.hasMeleeLineOfSight(mob, target))
            return false;

        Vec3d direction = horizontalDirection(mob, target);
        return mob.world.getCollisionBoxes(mob, mob.getEntityBoundingBox().offset(0.0D, 1.0D, 0.0D)).isEmpty()
            && mob.world.getCollisionBoxes(mob, mob.getEntityBoundingBox().offset(direction.x, 1.0D, direction.z))
                .isEmpty();
    }

    private static Vec3d horizontalDirection(AbstractAlienEntity mob, EntityLivingBase target) {
        Vec3d toTarget = target.getPositionVector().subtract(mob.getPositionVector());
        Vec3d horizontal = new Vec3d(toTarget.x, 0.0D, toTarget.z);

        if (McCompat.lengthSqr(horizontal) <= 0.0001D) {
            horizontal = AngleCompat.direction(0.0F, mob.rotationYaw);
        }

        return horizontal.normalize();
    }

    private static boolean isTargetKiting(AbstractAlienEntity mob, EntityLivingBase target) {
        Vec3d targetVel = McCompat.motion(target);
        Vec3d horizontal = new Vec3d(targetVel.x, 0, targetVel.z);

        if (horizontal.lengthVector() < MIN_KITING_SPEED)
            return false;

        Vec3d awayFromMob = target.getPositionVector().subtract(mob.getPositionVector());
        Vec3d awayHorizontal = new Vec3d(awayFromMob.x, 0, awayFromMob.z);
        if (McCompat.lengthSqr(awayHorizontal) < 0.0001D)
            return false;

        double dot = horizontal.normalize().dotProduct(awayHorizontal.normalize());
        return dot > KITING_DOT_THRESHOLD;
    }

    @Override
    public void start(E mob, Blackboard blackboard, CooldownTracker cooldowns) {
        cooldowns.set(CommonBlackboardKeys.PASSIVE_DECISION, 1);
        phase = Phase.WIND_UP;
        phaseAge = 0;
        flightTicks = 0;
        blockedTicks = 0;
        struck = false;
        lungeDir = null;
        EntityCompat.setAggressive(mob, true);
        stopCrawling(mob);
        windUpAnimation.accept(mob);
    }

    @Override
    public ActionOutcome<G> tick(E mob, Blackboard blackboard, CooldownTracker cooldowns) {
        if (mob.getHealth() <= 0)
            return ActionOutcome.failed();

        EntityLivingBase target = blackboard.get(CommonBlackboardKeys.TARGET);
        boolean hasTarget = target != null && target.isEntityAlive();

        if (!hasTarget && phase == Phase.WIND_UP) {
            return ActionOutcome.failed(PlanFailureReason.FAILED_TARGET_LOST);
        }

        phaseAge++;

        return phase == Phase.WIND_UP
            ? tickWindUp(mob, target)
            : tickAirborne(mob, hasTarget ? target : null, blackboard);
    }

    @Override
    public void stop(E mob, Blackboard blackboard, CooldownTracker cooldowns, ActionStatus reason) {
        if (phase == Phase.WIND_UP) {
            cooldowns.set(CommonBlackboardKeys.LUNGE_COOLDOWN, INTERRUPTED_COOLDOWN_TICKS);
        } else {
            cooldowns.set(
                CommonBlackboardKeys.LUNGE_COOLDOWN,
                struck ? LUNGE_COOLDOWN_TICKS : LUNGE_COOLDOWN_TICKS / 2
            );
        }

        EntityCompat.setAggressive(mob, false);
        lungeDir = null;
        stopAnimation.accept(mob);
    }

    @Override
    public boolean isInterruptible() {
        return phase == Phase.WIND_UP;
    }

    @Override
    public int priority() {
        return priority;
    }

    private ActionOutcome<G> tickWindUp(E mob, EntityLivingBase target) {
        Vec3d direction = horizontalDirection(mob, target);

        McCompat.setMotion(mob, 0, McCompat.motion(mob).y, 0);
        mob.faceTarget(target, 25.0F);

        if (phaseAge >= launchTick) {
            launch(mob, target, direction);
        }

        return ActionOutcome.running();
    }

    private void launch(E mob, EntityLivingBase target, Vec3d direction) {
        Vec3d offset = target.getPositionVector().subtract(mob.getPositionVector());
        double gap = Math.sqrt(offset.x * offset.x + offset.z * offset.z)
            - (mob.width + target.width) * 0.5D;
        double rise = Mth.clamp(offset.y, -2.5D, 2.5D);
        double upward = LAUNCH_VELOCITY + Math.max(0.0D, rise) * 0.12D;

        lungeDir = direction;
        lungeSpeed = Mth.clamp(gap / estimateFlightTicks(mob, upward, rise), MIN_SPEED, MAX_SPEED);

        stopCrawling(mob);
        mob.faceTarget(target, 180.0F);
        fly(mob, upward, lungeSpeed);

        phase = Phase.AIRBORNE;
        phaseAge = 0;
    }

    private int estimateFlightTicks(E mob, double upward, double rise) {
        double height = 0.0D;
        double velocity = upward;

        for (int ticks = 1; ticks < MAX_FLIGHT_TICKS; ticks++) {
            height += velocity;
            velocity = (velocity - GRAVITY) * 0.98D;

            if (velocity < 0.0D && height <= rise) {
                return ticks;
            }
        }

        return MAX_FLIGHT_TICKS;
    }

    private ActionOutcome<G> tickAirborne(E mob, EntityLivingBase target, Blackboard blackboard) {
        flightTicks++;

        if (flightTicks == inAirTick - launchTick) {
            lungeAnimation.accept(mob);
        }

        boolean landed = mob.onGround && flightTicks > 2;

        if (!struck && target != null) {
            mob.faceTarget(target, 15.0F);
            double reach = landed ? LANDING_REACH : STRIKE_REACH;

            if (TargetingUtils.isInAttackRange(mob, target, reach) && MeleeHitResolver.tryStrike(mob, target, reach)) {
                struck = true;

                if (!target.isEntityAlive()) {
                    blackboard.set(CommonBlackboardKeys.TARGET, null);
                    mob.setAttackTarget(null);
                }
            }
        }

        if (landed || mob.isInWater() || flightTicks >= MAX_FLIGHT_TICKS) {
            return ActionOutcome.success();
        }

        blockedTicks = mob.collidedHorizontally ? blockedTicks + 1 : 0;

        if (blockedTicks >= MAX_BLOCKED_TICKS) {
            McCompat.setMotion(mob, 0.0D, Math.min(0.0D, McCompat.motion(mob).y), 0.0D);
            mob.isAirBorne = true;
            return ActionOutcome.success();
        }

        stopCrawling(mob);
        fly(mob, McCompat.motion(mob).y, struck ? lungeSpeed * STRUCK_SPEED_FACTOR : lungeSpeed);

        return ActionOutcome.running();
    }

    private void fly(E mob, double vertical, double speed) {
        McCompat.setMotion(mob, lungeDir.x * speed, vertical, lungeDir.z * speed);
        mob.isAirBorne = true;
    }

    private void stopCrawling(E mob) {
        SurfaceNavigator navigator = mob.getSurfaceNavigator();

        if (navigator != null) {
            navigator.release();
        }
    }
}
