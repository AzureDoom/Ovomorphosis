package mod.azure.ovomorphosis.ai.util;

import com.azure.azurecortex.api.blackboard.Blackboard;
import com.azure.azurecortex.api.blackboard.CommonBlackboardKeys;
import com.azure.azurecortex.sensing.TargetSensor;
import net.minecraft.entity.EntityLivingBase;
import net.minecraft.util.math.AxisAlignedBB;
import net.minecraft.util.math.BlockPos;
import net.minecraft.world.WorldServer;

import java.util.List;

import mod.azure.ovomorphosis.CommonMod;
import mod.azure.ovomorphosis.data.OvomorphosisSavedData;
import mod.azure.ovomorphosis.entities.ovomorph.OvomorphEntity;

public final class OvomorphHostTargetSelector<E extends OvomorphEntity> implements TargetSensor.Selector<E> {

    @Override
    public EntityLivingBase findTarget(E egg, Blackboard blackboard) {
        double searchRange = CommonMod.getConfig().entityConfigs.ovomorphConfigs.ovomorphSearchRange;
        EntityLivingBase current = blackboard.get(CommonBlackboardKeys.TARGET);
        if (current != null && current.isEntityAlive() && canHatchFor(egg, current)) {
            double effectiveRangeSqr = current.isSneaking() ? 4.0 : (searchRange * searchRange);
            if (egg.getDistanceSq(current) <= effectiveRangeSqr) {
                return current;
            }
        }

        AxisAlignedBB searchBox = egg.getEntityBoundingBox().grow(searchRange);
        double searchRangeSqr = searchRange * searchRange;

        List<EntityLivingBase> candidates = egg.world.getEntitiesWithinAABB(
            EntityLivingBase.class,
            searchBox,
            candidate -> {
                double distSq = egg.getDistanceSq(candidate);
                double effectiveRangeSqr = candidate.isSneaking() ? 4.0 : searchRangeSqr;
                return distSq <= effectiveRangeSqr
                    && canHatchFor(egg, candidate)
                    && egg.canEntityBeSeen(candidate);
            }
        );

        if (candidates.isEmpty()) {
            return null;
        }

        EntityLivingBase nearest = null;
        double nearestDist = Double.MAX_VALUE;
        for (EntityLivingBase candidate : candidates) {
            double dist = egg.getDistanceSq(candidate);
            if (dist < nearestDist) {
                nearestDist = dist;
                nearest = candidate;
            }
        }
        return nearest;
    }

    private boolean canHatchFor(E egg, EntityLivingBase host) {
        return TargetingUtils.faceHuggerTest(egg, host)
            && !(egg.world instanceof WorldServer && OvomorphosisSavedData.findNearestHive(
                ((WorldServer) egg.world),
                new BlockPos(egg)
            )
                .filter(
                    hive -> hive.hosts()
                        .isOffLimitsToEggs(host.getUniqueID(), ((WorldServer) egg.world).getTotalWorldTime())
                )
                .isPresent());
    }
}
