package mod.azure.ovomorphosis.ai.actions.xenomorph;

import com.azure.azurecortex.action.combat.MeleeHitResolver;
import com.azure.azurecortex.api.action.Action;
import com.azure.azurecortex.api.action.ActionOutcome;
import com.azure.azurecortex.api.action.ActionStatus;
import com.azure.azurecortex.api.blackboard.Blackboard;
import com.azure.azurecortex.api.blackboard.CommonBlackboardKeys;
import com.azure.azurecortex.goap.PlanFailureReason;
import com.azure.azurecortex.runtime.CooldownTracker;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.phys.Vec3;

import java.util.function.Consumer;

import mod.azure.ovomorphosis.ai.util.TargetingUtils;
import mod.azure.ovomorphosis.entities.AbstractAlienEntity;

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

    private Vec3 lungeDir;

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

    public static boolean canLunge(AbstractAlienEntity mob, LivingEntity target, CooldownTracker cooldowns) {
        if (cooldowns.isOnCooldown(CommonBlackboardKeys.LUNGE_COOLDOWN))
            return false;

        var distSq = mob.distanceToSqr(target);
        if (distSq < 3.0 * 3.0 || distSq > 14.0 * 14.0)
            return false;

        if (!mob.onGround() || mob.isClinging())
            return false;

        if (!isTargetKiting(mob, target) && mob.getRandom().nextFloat() >= NON_KITE_LUNGE_CHANCE)
            return false;

        return hasClearFlightPath(mob, target);
    }

    private static boolean hasClearFlightPath(AbstractAlienEntity mob, LivingEntity target) {
        if (!MeleeHitResolver.hasMeleeLineOfSight(mob, target))
            return false;

        var direction = horizontalDirection(mob, target);
        return mob.level().noCollision(mob, mob.getBoundingBox().move(0.0D, 1.0D, 0.0D))
            && mob.level().noCollision(mob, mob.getBoundingBox().move(direction.x, 1.0D, direction.z));
    }

    private static Vec3 horizontalDirection(AbstractAlienEntity mob, LivingEntity target) {
        var toTarget = target.position().subtract(mob.position());
        var horizontal = new Vec3(toTarget.x, 0.0D, toTarget.z);

        if (horizontal.lengthSqr() <= 0.0001D) {
            horizontal = Vec3.directionFromRotation(0.0F, mob.getYRot());
        }

        return horizontal.normalize();
    }

    /**
     * Returns {@code true} if {@code target} is actively moving away from {@code mob}.
     * <p>
     * Uses the dot product of the target's horizontal velocity against the direction from the mob to the target. A
     * positive dot product means the velocity vector points generally away from the mob — i.e., the target is
     * retreating or strafing away.
     */
    private static boolean isTargetKiting(AbstractAlienEntity mob, LivingEntity target) {
        var targetVel = target.getDeltaMovement();
        var horizontal = new Vec3(targetVel.x, 0, targetVel.z);

        if (horizontal.length() < MIN_KITING_SPEED)
            return false;

        var awayFromMob = target.position().subtract(mob.position());
        var awayHorizontal = new Vec3(awayFromMob.x, 0, awayFromMob.z);
        if (awayHorizontal.lengthSqr() < 0.0001D)
            return false;

        var dot = horizontal.normalize().dot(awayHorizontal.normalize());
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
        mob.setAggressive(true);
        stopCrawling(mob);
        windUpAnimation.accept(mob);
    }

    @Override
    public ActionOutcome<G> tick(E mob, Blackboard blackboard, CooldownTracker cooldowns) {
        if (mob.getHealth() <= 0)
            return ActionOutcome.failed();

        var target = blackboard.get(CommonBlackboardKeys.TARGET);
        var hasTarget = target != null && target.isAlive();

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

        mob.setAggressive(false);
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

    private ActionOutcome<G> tickWindUp(E mob, LivingEntity target) {
        var direction = horizontalDirection(mob, target);

        mob.setDeltaMovement(0, mob.getDeltaMovement().y, 0);
        mob.getLookControl().setLookAt(target, 30f, 30f);
        turnTowards(mob, direction, 25.0F);

        if (phaseAge >= launchTick) {
            launch(mob, target, direction);
        }

        return ActionOutcome.running();
    }

    private void launch(E mob, LivingEntity target, Vec3 direction) {
        var offset = target.position().subtract(mob.position());
        var gap = Math.sqrt(offset.x * offset.x + offset.z * offset.z)
            - (mob.getBbWidth() + target.getBbWidth()) * 0.5D;
        var rise = Mth.clamp(offset.y, -2.5D, 2.5D);
        var upward = LAUNCH_VELOCITY + Math.max(0.0D, rise) * 0.12D;

        lungeDir = direction;
        lungeSpeed = Mth.clamp(gap / estimateFlightTicks(mob, upward, rise), MIN_SPEED, MAX_SPEED);

        stopCrawling(mob);
        turnTowards(mob, direction, 180.0F);
        fly(mob, upward, lungeSpeed);

        phase = Phase.AIRBORNE;
        phaseAge = 0;
    }

    private int estimateFlightTicks(E mob, double upward, double rise) {
        var height = 0.0D;
        var velocity = upward;

        for (var ticks = 1; ticks < MAX_FLIGHT_TICKS; ticks++) {
            height += velocity;
            velocity = (velocity - GRAVITY) * 0.98D;

            if (velocity < 0.0D && height <= rise) {
                return ticks;
            }
        }

        return MAX_FLIGHT_TICKS;
    }

    private ActionOutcome<G> tickAirborne(E mob, LivingEntity target, Blackboard blackboard) {
        flightTicks++;

        if (flightTicks == inAirTick - launchTick) {
            lungeAnimation.accept(mob);
        }

        var landed = mob.onGround() && flightTicks > 2;

        if (!struck && target != null) {
            var reach = landed ? LANDING_REACH : STRIKE_REACH;

            if (TargetingUtils.isInAttackRange(mob, target, reach) && MeleeHitResolver.tryStrike(mob, target, reach)) {
                struck = true;

                if (!target.isAlive()) {
                    blackboard.set(CommonBlackboardKeys.TARGET, null);
                    mob.setTarget(null);
                }
            }
        }

        if (landed || mob.isInWater() || flightTicks >= MAX_FLIGHT_TICKS) {
            return ActionOutcome.success();
        }

        blockedTicks = mob.horizontalCollision ? blockedTicks + 1 : 0;

        if (blockedTicks >= MAX_BLOCKED_TICKS) {
            mob.setDeltaMovement(0.0D, Math.min(0.0D, mob.getDeltaMovement().y), 0.0D);
            mob.hasImpulse = true;
            return ActionOutcome.success();
        }

        stopCrawling(mob);
        fly(mob, mob.getDeltaMovement().y, struck ? lungeSpeed * STRUCK_SPEED_FACTOR : lungeSpeed);

        return ActionOutcome.running();
    }

    private void fly(E mob, double vertical, double speed) {
        mob.setDeltaMovement(lungeDir.x * speed, vertical, lungeDir.z * speed);
        mob.hasImpulse = true;
    }

    private void stopCrawling(E mob) {
        var navigator = mob.getSurfaceNavigator();

        if (navigator != null) {
            navigator.release();
        }
    }

    private void turnTowards(E mob, Vec3 direction, float maxTurn) {
        var yaw = (float) (Mth.atan2(direction.z, direction.x) * Mth.RAD_TO_DEG) - 90.0F;
        var turned = Mth.approachDegrees(mob.getYRot(), yaw, maxTurn);
        mob.setYRot(turned);
        mob.yBodyRot = turned;
    }
}
