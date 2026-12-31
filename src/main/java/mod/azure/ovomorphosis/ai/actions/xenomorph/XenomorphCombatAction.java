package mod.azure.ovomorphosis.ai.actions.xenomorph;

import com.azure.azurecortex.action.combat.MeleeHitResolver;
import com.azure.azurecortex.api.action.Action;
import com.azure.azurecortex.api.action.ActionOutcome;
import com.azure.azurecortex.api.action.ActionStatus;
import com.azure.azurecortex.api.blackboard.Blackboard;
import com.azure.azurecortex.api.blackboard.CommonBlackboardKeys;
import com.azure.azurecortex.goap.PlanFailureReason;
import com.azure.azurecortex.navigation.movement.MovementController;
import com.azure.azurecortex.runtime.CooldownTracker;
import com.azure.azurecortex.util.McCompat;
import net.minecraft.entity.EntityLiving;
import net.minecraft.entity.EntityLivingBase;
import net.minecraft.util.math.Vec3d;

import java.util.function.Consumer;

import mod.azure.ovomorphosis.entities.AbstractAlienEntity;
import mod.azure.ovomorphosis.util.EntityCompat;

public final class XenomorphCombatAction<E extends EntityLiving, G> implements Action<E, G> {

    private enum Phase {
        STALK,
        STRIKE,
        CIRCLE_OUT,
        THREAT_RESPONSE
    }

    private final String cooldownKey;

    private final int cooldownTicks;

    private final int strikeTick;

    private final int strikeDuration;

    private final int priority;

    private final Consumer<E> strikeAnimation;

    private Phase phase = Phase.STALK;

    private int phaseAge = 0;

    private boolean didStrike = false;

    private int stalkLateralBias = 1;

    private int circleDir = 1;

    private final int[] stalkSteerBias = { 0 };

    private int threatResponseStreak = 0;

    private static final int MAX_CONSECUTIVE_THREAT_RESPONSES = 1;

    public XenomorphCombatAction(
        String cooldownKey,
        int cooldownTicks,
        int strikeTick,
        int strikeDuration,
        int priority,
        Consumer<E> strikeAnimation
    ) {
        this.cooldownKey = cooldownKey;
        this.cooldownTicks = cooldownTicks;
        this.strikeTick = strikeTick;
        this.strikeDuration = strikeDuration;
        this.priority = priority;
        this.strikeAnimation = strikeAnimation;
    }

    @Override
    public void start(E mob, Blackboard blackboard, CooldownTracker cooldowns) {
        cooldowns.set(CommonBlackboardKeys.PASSIVE_DECISION, 1);
        phase = Phase.STALK;
        phaseAge = 0;
        didStrike = false;
        stalkLateralBias = mob.getRNG().nextBoolean() ? 1 : -1;
        stalkSteerBias[0] = 0;
        mob.isAirBorne = true;
    }

    @Override
    public ActionOutcome<G> tick(E mob, Blackboard blackboard, CooldownTracker cooldowns) {
        if (mob.getHealth() <= 0)
            return ActionOutcome.failed();

        EntityLivingBase target = blackboard.get(CommonBlackboardKeys.TARGET);
        if (target == null || !target.isEntityAlive())
            return ActionOutcome.failed(PlanFailureReason.FAILED_TARGET_LOST);

        if (mob instanceof AbstractAlienEntity) {
            AbstractAlienEntity alien = (AbstractAlienEntity) mob;
            alien.faceTarget(target, 30.0F);
        }

        phaseAge++;

        switch (phase) {
            case STALK:
                return tickStalk(mob, target);
            case STRIKE:
                return tickStrike(mob, target, blackboard, cooldowns);
            case CIRCLE_OUT:
                return tickCircleOut(mob, target, cooldowns, false);
            case THREAT_RESPONSE:
                return tickThreatResponse(mob, target, cooldowns);
            default:
                throw new IllegalStateException();
        }
    }

    @Override
    public void stop(E mob, Blackboard blackboard, CooldownTracker cooldowns, ActionStatus reason) {
        EntityCompat.setAggressive(mob, false);
    }

    @Override
    public boolean isInterruptible() {
        return false;
    }

    @Override
    public int priority() {
        return priority;
    }

    @Override
    public String debugName() {
        return cooldownKey;
    }

    private ActionOutcome<G> tickStalk(E mob, EntityLivingBase target) {
        if (isOffFloor(mob)) {
            enterPhase(mob, Phase.STRIKE);
            return ActionOutcome.running();
        }

        double distSq = mob.getDistanceSq(target);

        if (
            distSq <= 7D * 7D && isTargetFacingMob(target, mob)
                && threatResponseStreak < MAX_CONSECUTIVE_THREAT_RESPONSES
        ) {
            threatResponseStreak++;
            enterPhase(mob, Phase.THREAT_RESPONSE);
            return ActionOutcome.running();
        }

        if (distSq <= 5D * 5D) {
            enterPhase(mob, Phase.STRIKE);
            return ActionOutcome.running();
        }

        if (phaseAge > 140) {
            enterPhase(mob, Phase.STRIKE);
            return ActionOutcome.running();
        }

        if (phaseAge % 14 == 0 && mob.getRNG().nextFloat() < 0.3F) {
            stalkLateralBias = -stalkLateralBias;
        }

        Vec3d toTarget = target.getPositionVector().subtract(mob.getPositionVector()).normalize();
        Vec3d lateral = new Vec3d(-toTarget.z, 0, toTarget.x).scale(0.22D * stalkLateralBias);
        Vec3d desired = toTarget.scale(0.58D).add(lateral);
        applyDangerSteering(mob, desired);

        return ActionOutcome.running();
    }

    private ActionOutcome<G> tickStrike(
        E mob,
        EntityLivingBase target,
        Blackboard blackboard,
        CooldownTracker cooldowns
    ) {
        if (phaseAge == 1) {
            EntityCompat.setAggressive(mob, true);
            strikeAnimation.accept(mob);
        }

        if (!didStrike && phaseAge == strikeTick + 1) {
            if (MeleeHitResolver.tryStrike(mob, target, 2.8D)) {
                didStrike = true;
                threatResponseStreak = 0;

                if (!target.isEntityAlive()) {
                    blackboard.set(CommonBlackboardKeys.TARGET, null);
                    mob.setAttackTarget(null);
                    cooldowns.set(cooldownKey, cooldownTicks);
                    EntityCompat.setAggressive(mob, false);
                    return ActionOutcome.success();
                }
            }
        }

        if (phaseAge > strikeDuration) {
            circleDir = mob.getRNG().nextBoolean() ? 1 : -1;
            enterPhase(mob, Phase.CIRCLE_OUT);
        }

        return ActionOutcome.running();
    }

    private ActionOutcome<G> tickCircleOut(
        E mob,
        EntityLivingBase target,
        CooldownTracker cooldowns,
        boolean isThreatResponse
    ) {
        EntityCompat.setAggressive(mob, false);

        if (isOffFloor(mob)) {
            cooldowns.set(cooldownKey, cooldownTicks);
            return ActionOutcome.success();
        }

        Vec3d toTarget = target.getPositionVector().subtract(mob.getPositionVector());
        double dist = toTarget.lengthVector();

        Vec3d lateral = new Vec3d(-toTarget.z, 0, toTarget.x).normalize().scale(0.48D * circleDir);

        double radialError = dist - 5D;
        Vec3d movement;
        if (Math.abs(radialError) > 1.2D) {
            Vec3d radialDir = radialError < 0
                ? toTarget.normalize().scale(-1)
                : toTarget.normalize();
            Vec3d correction = radialDir.scale(Math.min(Math.abs(radialError) * 0.08D, 0.48D * 0.5D));
            movement = lateral.add(correction).normalize().scale(0.48D);
        } else {
            movement = lateral;
        }

        if (phaseAge % 20 == 0 && mob.getRNG().nextFloat() < 0.2F) {
            circleDir = -circleDir;
        }

        Vec3d safe = MovementController.findSafeMovement(mob, movement, new int[] { 0 });
        McCompat.setMotion(mob, safe.x, McCompat.motion(mob).y, safe.z);
        mob.isAirBorne = true;

        int duration = isThreatResponse ? 24 : 14;
        if (phaseAge >= duration) {
            if (isThreatResponse && mob.getRNG().nextFloat() < 0.30F) {
                cooldowns.set(cooldownKey, cooldownTicks + 40);
                return ActionOutcome.failed(PlanFailureReason.FAILED_DANGER);
            }
            stalkLateralBias = circleDir;
            cooldowns.set(cooldownKey, cooldownTicks);
            return ActionOutcome.success();
        }

        return ActionOutcome.running();
    }

    private ActionOutcome<G> tickThreatResponse(E mob, EntityLivingBase target, CooldownTracker cooldowns) {
        if (phaseAge == 1) {
            EntityCompat.setAggressive(mob, false);
            circleDir = mob.getRNG().nextBoolean() ? 1 : -1;
        }
        return tickCircleOut(mob, target, cooldowns, true);
    }

    private void enterPhase(E mob, Phase next) {
        phase = next;
        phaseAge = 0;
        mob.isAirBorne = true;
    }

    private boolean isOffFloor(E mob) {
        return mob instanceof AbstractAlienEntity && ((AbstractAlienEntity) mob).isOffFloor();
    }

    private static boolean isTargetFacingMob(EntityLivingBase target, EntityLiving mob) {
        Vec3d toMob = mob.getPositionVector().subtract(target.getPositionVector()).normalize();
        return target.getLookVec().dotProduct(toMob) > 0.5D;
    }

    private void applyDangerSteering(E mob, Vec3d desired) {
        Vec3d danger = MovementController.steerAwayFromDangerEntities(mob, Vec3d.ZERO);
        Vec3d candidate;
        if (McCompat.lengthSqr(danger) > 0.0001D) {
            candidate = danger;
        } else {
            candidate = desired;
        }
        Vec3d safe = MovementController.findSafeMovement(mob, candidate, stalkSteerBias);
        Vec3d result = safe.equals(Vec3d.ZERO) ? candidate : safe;
        McCompat.setMotion(mob, result.x, McCompat.motion(mob).y, result.z);
        mob.isAirBorne = true;
    }
}
