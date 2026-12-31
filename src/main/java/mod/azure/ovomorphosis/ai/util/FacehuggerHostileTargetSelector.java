package mod.azure.ovomorphosis.ai.util;

import com.azure.azurecortex.api.blackboard.Blackboard;
import com.azure.azurecortex.api.blackboard.CommonBlackboardKeys;
import com.azure.azurecortex.sensing.TargetSensor;
import net.minecraft.entity.EntityLivingBase;
import net.minecraft.util.math.AxisAlignedBB;

import java.util.List;

import mod.azure.ovomorphosis.entities.AbstractAlienEntity;
import mod.azure.ovomorphosis.entities.facehugger.FacehuggerEntity;

public final class FacehuggerHostileTargetSelector<E extends FacehuggerEntity> implements TargetSensor.Selector<E> {

    private final double range;

    public FacehuggerHostileTargetSelector(double range) {
        this.range = range;
    }

    @Override
    public EntityLivingBase findTarget(E mob, Blackboard blackboard) {
        EntityLivingBase current = blackboard.get(CommonBlackboardKeys.TARGET);

        if (
            current != null && current.isEntityAlive()
                && !(current instanceof AbstractAlienEntity)
                && TargetingUtils.faceHuggerTest(mob, current)
                && !hasOtherFacehuggerPassenger(mob, current)
                && mob.getDistanceSq(current) <= range * range
        ) {
            return current;
        }

        AxisAlignedBB searchBox = new AxisAlignedBB(mob.getPositionVector(), mob.getPositionVector()).grow(
            (range * 2) * 0.5D
        );
        List<EntityLivingBase> nearby = mob.world.getEntitiesWithinAABB(
            EntityLivingBase.class,
            searchBox,
            candidate -> isValidCandidateFullRange(mob, candidate)
        );

        EntityLivingBase closest = null;
        double closestDistSq = Double.MAX_VALUE;
        for (EntityLivingBase candidate : nearby) {
            double distSq = mob.getDistanceSq(candidate);
            if (distSq < closestDistSq) {
                closestDistSq = distSq;
                closest = candidate;
            }
        }

        return closest;
    }

    private boolean isValidCandidateFullRange(E mob, EntityLivingBase candidate) {
        if (candidate instanceof AbstractAlienEntity)
            return false;
        if (hasOtherFacehuggerPassenger(mob, candidate))
            return false;
        if (candidate.getRidingEntity() instanceof AbstractAlienEntity)
            return false;
        return TargetingUtils.faceHuggerTest(mob, candidate)
            && mob.getDistanceSq(candidate) <= range * range;
    }

    private static boolean hasOtherFacehuggerPassenger(FacehuggerEntity self, EntityLivingBase candidate) {
        return candidate.getPassengers()
            .stream()
            .anyMatch(p -> p instanceof FacehuggerEntity && ((FacehuggerEntity) p) != self);
    }

    public void onTargetKilled() {}
}
