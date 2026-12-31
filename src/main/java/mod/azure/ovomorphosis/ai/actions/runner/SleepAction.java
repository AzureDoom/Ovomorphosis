package mod.azure.ovomorphosis.ai.actions.runner;

import com.azure.azurecortex.api.action.Action;
import com.azure.azurecortex.api.action.ActionOutcome;
import com.azure.azurecortex.api.action.ActionStatus;
import com.azure.azurecortex.api.blackboard.Blackboard;
import com.azure.azurecortex.api.blackboard.CommonBlackboardKeys;
import com.azure.azurecortex.navigation.movement.MovementController;
import com.azure.azurecortex.runtime.CooldownTracker;
import com.azure.azurecortex.util.McCompat;
import net.minecraft.entity.EntityLivingBase;
import net.minecraft.util.math.Vec3d;

import mod.azure.ovomorphosis.ai.core.AiKeys;
import mod.azure.ovomorphosis.entities.runner.RunnerEntity;
import mod.azure.ovomorphosis.util.EntityCompat;

public final class SleepAction<G> implements Action<RunnerEntity, G> {

    private final int minDuration;

    private final int maxDuration;

    private final int cooldownTicks;

    private final int priority;

    private int age;

    private int duration;

    public SleepAction(int minDuration, int maxDuration, int cooldownTicks, int priority) {
        this.minDuration = minDuration;
        this.maxDuration = maxDuration;
        this.cooldownTicks = cooldownTicks;
        this.priority = priority;
    }

    public boolean canStart(RunnerEntity mob, CooldownTracker cooldowns) {
        return cooldowns.ready(AiKeys.RUNNER_SLEEP_COOLDOWN) && canStayAsleep(mob);
    }

    @Override
    public void start(RunnerEntity mob, Blackboard blackboard, CooldownTracker cooldowns) {
        this.age = 0;
        this.duration = minDuration + mob.getRNG().nextInt(maxDuration - minDuration + 1);
        EntityCompat.setAggressive(mob, false);
        mob.setDormant(true);
    }

    @Override
    public ActionOutcome<G> tick(RunnerEntity mob, Blackboard blackboard, CooldownTracker cooldowns) {
        if (mob.getHealth() <= 0) {
            return ActionOutcome.failed();
        }

        EntityLivingBase target = blackboard.get(CommonBlackboardKeys.TARGET);
        if ((target != null && target.isEntityAlive()) || !canStayAsleep(mob)) {
            return ActionOutcome.success();
        }

        McCompat.setMotion(mob, 0.0D, McCompat.motion(mob).y, 0.0D);

        return ++age >= duration ? ActionOutcome.success() : ActionOutcome.running();
    }

    @Override
    public void stop(RunnerEntity mob, Blackboard blackboard, CooldownTracker cooldowns, ActionStatus reason) {
        mob.setDormant(false);
        cooldowns.set(AiKeys.RUNNER_SLEEP_COOLDOWN, cooldownTicks);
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

    private static boolean canStayAsleep(RunnerEntity mob) {
        return mob.onGround
            && !mob.isInWater()
            && mob.hurtTime <= 0
            && !mob.isClinging()
            && McCompat.lengthSqr(MovementController.steerAwayFromDangerEntities(mob, Vec3d.ZERO)) <= 0.0001D;
    }
}
