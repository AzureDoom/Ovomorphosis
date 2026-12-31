package mod.azure.ovomorphosis.ai.actions;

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

public final class TimedAttackAction<E extends EntityLiving, G> implements Action<E, G> {

    private final String cooldownKey;

    private final int cooldownTicks;

    private final int totalTicks;

    private final int damageTick;

    private final int priority;

    private final Consumer<E> animationTrigger;

    private int age;

    public TimedAttackAction(
        String cooldownKey,
        int cooldownTicks,
        int totalTicks,
        int damageTick,
        int priority,
        Consumer<E> animationTrigger
    ) {
        this.cooldownKey = cooldownKey;
        this.cooldownTicks = cooldownTicks;
        this.totalTicks = totalTicks;
        this.damageTick = damageTick;
        this.priority = priority;
        this.animationTrigger = animationTrigger;
    }

    @Override
    public void start(E mob, Blackboard blackboard, CooldownTracker cooldowns) {
        cooldowns.set(CommonBlackboardKeys.PASSIVE_DECISION, 1);
        this.age = 0;
        mob.isAirBorne = true;
        animationTrigger.accept(mob);
    }

    @Override
    public ActionOutcome<G> tick(E mob, Blackboard blackboard, CooldownTracker cooldowns) {
        age++;

        if (mob.getHealth() <= 0) {
            EntityCompat.setAggressive(mob, false);
            return ActionOutcome.failed();
        }

        EntityLivingBase target = blackboard.get(CommonBlackboardKeys.TARGET);
        if (target == null || !target.isEntityAlive()) {
            return ActionOutcome.failed(PlanFailureReason.FAILED_TARGET_LOST);
        }

        if (mob instanceof AbstractAlienEntity) {
            AbstractAlienEntity alien = (AbstractAlienEntity) mob;
            alien.faceTarget(target, 30.0F);
        }

        boolean offFloor = mob instanceof AbstractAlienEntity && ((AbstractAlienEntity) mob).isOffFloor();
        Vec3d dangerMove = offFloor
            ? Vec3d.ZERO
            : MovementController.steerAwayFromDangerEntities(mob, Vec3d.ZERO);

        if (McCompat.lengthSqr(dangerMove) > 0.0001D) {
            Vec3d safe = MovementController.findSafeMovement(mob, dangerMove, new int[] { 0 });

            if (!safe.equals(Vec3d.ZERO)) {
                McCompat.setMotion(mob, safe.x, McCompat.motion(mob).y, safe.z);
            } else {
                McCompat.setMotion(mob, dangerMove.x, McCompat.motion(mob).y, dangerMove.z);
            }

        } else {
            McCompat.setMotion(mob, 0.0D, McCompat.motion(mob).y, 0.0D);
        }
        mob.isAirBorne = true;

        if (age == damageTick) {
            if (MeleeHitResolver.tryStrike(mob, target, 2.5D)) {
                if (!target.isEntityAlive()) {
                    blackboard.set(CommonBlackboardKeys.TARGET, null);
                    mob.setAttackTarget(null);
                    EntityCompat.setAggressive(mob, false);
                    cooldowns.set(cooldownKey, cooldownTicks);
                    return ActionOutcome.success();
                }
            }
        }

        if (age >= totalTicks) {
            cooldowns.set(cooldownKey, cooldownTicks);
            return ActionOutcome.success();
        }

        return ActionOutcome.running();
    }

    @Override
    public void stop(E mob, Blackboard blackboard, CooldownTracker cooldowns, ActionStatus reason) {}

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
}
