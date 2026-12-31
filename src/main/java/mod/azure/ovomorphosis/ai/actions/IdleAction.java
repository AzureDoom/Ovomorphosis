package mod.azure.ovomorphosis.ai.actions;

import com.azure.azurecortex.api.action.Action;
import com.azure.azurecortex.api.action.ActionOutcome;
import com.azure.azurecortex.api.action.ActionStatus;
import com.azure.azurecortex.api.blackboard.Blackboard;
import com.azure.azurecortex.api.blackboard.CommonBlackboardKeys;
import com.azure.azurecortex.navigation.movement.MovementController;
import com.azure.azurecortex.runtime.CooldownTracker;
import com.azure.azurecortex.util.McCompat;
import net.minecraft.entity.EntityLiving;
import net.minecraft.entity.EntityLivingBase;
import net.minecraft.util.math.Vec3d;

import mod.azure.ovomorphosis.util.EntityCompat;

public final class IdleAction<E extends EntityLiving, G> implements Action<E, G> {

    private final int minDuration;

    private final int maxDuration;

    private final int priority;

    private int age;

    private int duration;

    public IdleAction(int minDuration, int maxDuration, int priority) {
        this.minDuration = minDuration;
        this.maxDuration = maxDuration;
        this.priority = priority;
    }

    @Override
    public void start(E mob, Blackboard blackboard, CooldownTracker cooldowns) {
        this.age = 0;
        this.duration = minDuration + mob.getRNG().nextInt(maxDuration - minDuration + 1);
        EntityCompat.setAggressive(mob, false);
        cooldowns.set(CommonBlackboardKeys.PASSIVE_DECISION, 180);
    }

    @Override
    public ActionOutcome<G> tick(E mob, Blackboard blackboard, CooldownTracker cooldowns) {
        if (mob.getHealth() <= 0) {
            return ActionOutcome.failed();
        }

        EntityLivingBase target = blackboard.get(CommonBlackboardKeys.TARGET);
        if (target != null && target.isEntityAlive()) {
            return ActionOutcome.success();
        }

        Vec3d dangerMove = MovementController.steerAwayFromDangerEntities(mob, Vec3d.ZERO);

        if (McCompat.lengthSqr(dangerMove) > 0.0001D) {
            Vec3d safe = MovementController.findSafeMovement(mob, dangerMove, new int[] { 0 });

            if (!safe.equals(Vec3d.ZERO)) {
                McCompat.setMotion(mob, safe.x, McCompat.motion(mob).y, safe.z);
                mob.isAirBorne = true;
                return ActionOutcome.running();
            }
        }

        age++;

        if (age % 20 == 0) {
            mob.rotationYaw = (float) (mob.getRNG().nextDouble() * 360.0);
        }

        return age >= duration ? ActionOutcome.success() : ActionOutcome.running();
    }

    @Override
    public void stop(E mob, Blackboard blackboard, CooldownTracker cooldowns, ActionStatus reason) {
        cooldowns.set(CommonBlackboardKeys.PASSIVE_DECISION, 1);
    }

    @Override
    public boolean isInterruptible() {
        return true;
    }

    @Override
    public int priority() {
        return priority;
    }
}
