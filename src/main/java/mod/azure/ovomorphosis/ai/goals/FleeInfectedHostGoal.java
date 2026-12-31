package mod.azure.ovomorphosis.ai.goals;

import net.minecraft.entity.EntityCreature;
import net.minecraft.entity.EntityLivingBase;
import net.minecraft.entity.ai.EntityAIBase;
import net.minecraft.entity.ai.RandomPositionGenerator;
import net.minecraft.pathfinding.Path;
import net.minecraft.util.math.Vec3d;

import mod.azure.ovomorphosis.infection.InfectionManager;
import mod.azure.ovomorphosis.infection.InfectionState;

public class FleeInfectedHostGoal extends EntityAIBase {

    private static final int MOVE_MUTEX = 1;

    private final EntityCreature mob;

    private final double fleeRange;

    private final double fastSpeed;

    private EntityLivingBase target;

    private Path path;

    public FleeInfectedHostGoal(EntityCreature mob, double range, double fast) {
        this.mob = mob;
        this.fleeRange = range;
        this.fastSpeed = fast;
        this.setMutexBits(MOVE_MUTEX);
    }

    @Override
    public boolean shouldExecute() {
        if (!InfectionManager.hasInfections()) {
            return false;
        }

        target = findInfected();
        if (target == null) {
            return false;
        }

        Vec3d escape = RandomPositionGenerator.findRandomTargetBlockAwayFrom(mob, 16, 7, target.getPositionVector());
        if (escape == null || target.getDistanceSq(escape.x, escape.y, escape.z) < target.getDistanceSq(mob)) {
            return false;
        }

        path = mob.getNavigator().getPathToXYZ(escape.x, escape.y, escape.z);
        return path != null;
    }

    private EntityLivingBase findInfected() {
        EntityLivingBase nearest = null;
        double nearestDistance = Double.MAX_VALUE;
        for (
            EntityLivingBase candidate : mob.world.getEntitiesWithinAABB(
                EntityLivingBase.class,
                mob.getEntityBoundingBox().grow(fleeRange),
                entity -> entity != mob && InfectionManager.isInfected(entity)
                    && InfectionManager.getPhase(entity) != InfectionState.Phase.DORMANT
            )
        ) {
            double distance = mob.getDistanceSq(candidate);
            if (distance < nearestDistance) {
                nearestDistance = distance;
                nearest = candidate;
            }
        }
        return nearest;
    }

    @Override
    public boolean shouldContinueExecuting() {
        return !mob.getNavigator().noPath() && target != null && InfectionManager.isInfected(target);
    }

    @Override
    public void startExecuting() {
        mob.getNavigator().setPath(path, fastSpeed);
    }

    @Override
    public void updateTask() {
        mob.getNavigator().setSpeed(fastSpeed);
    }

    @Override
    public void resetTask() {
        target = null;
        path = null;
    }
}
