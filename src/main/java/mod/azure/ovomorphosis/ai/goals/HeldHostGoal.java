package mod.azure.ovomorphosis.ai.goals;

import net.minecraft.entity.EntityLiving;
import net.minecraft.entity.ai.EntityAIBase;

import mod.azure.ovomorphosis.entities.facehugger.FacehuggerEntity;
import mod.azure.ovomorphosis.infection.BurstingHosts;
import mod.azure.ovomorphosis.infection.EggmorphTracker;
import mod.azure.ovomorphosis.util.EntityCompat;

public class HeldHostGoal extends EntityAIBase {

    public static final int PRIORITY = -1000;

    private static final int ALL_MUTEXES = -1;

    private final EntityLiving mob;

    public HeldHostGoal(EntityLiving mob) {
        this.mob = mob;
        this.setMutexBits(ALL_MUTEXES);
    }

    @Override
    public boolean shouldExecute() {
        return mob.isBeingRidden() && EntityCompat.isCarrying(mob, FacehuggerEntity.class)
            || BurstingHosts.isBursting(mob)
            || EggmorphTracker.isHeld(mob);
    }

    @Override
    public boolean isInterruptible() {
        return false;
    }

    @Override
    public void startExecuting() {
        stop();
    }

    @Override
    public void updateTask() {
        stop();
    }

    private void stop() {
        mob.getNavigator().clearPath();
        mob.setMoveForward(0.0F);
        mob.setMoveStrafing(0.0F);
        mob.setMoveVertical(0.0F);
        mob.setJumping(false);
    }
}
