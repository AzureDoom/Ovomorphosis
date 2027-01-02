package mod.azure.ovomorphosis.ai.util;

import com.azure.azurecortex.api.blackboard.Blackboard;
import com.azure.azurecortex.api.blackboard.CommonBlackboardKeys;
import com.azure.azurecortex.sensing.TargetSensor;
import net.minecraft.entity.EntityLiving;
import net.minecraft.entity.EntityLivingBase;
import net.minecraft.entity.monster.IMob;
import net.minecraft.entity.player.EntityPlayer;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Vec3d;
import net.minecraft.world.WorldServer;

import java.util.ArrayDeque;
import java.util.List;

import mod.azure.ovomorphosis.CommonMod;
import mod.azure.ovomorphosis.ai.core.AiKeys;
import mod.azure.ovomorphosis.ai.hive.HiveRaid;
import mod.azure.ovomorphosis.entities.AbstractAlienEntity;
import mod.azure.ovomorphosis.entities.xenomorph.XenomorphEntity;
import mod.azure.ovomorphosis.util.GriefingRules;

public final class XenomorphHostileTargetSelector<E extends AbstractAlienEntity> implements TargetSensor.Selector<E> {

    private static final double CLOSE_SENSE_RANGE = 4.0D;

    private static final int LOST_SENSE_GRACE_TICKS = 300;

    private static final double COMMITTED_RANGE = 8.0D;

    private static final double PREY_RANGE = 16.0D;

    private static final double THREAT_RANGE = 12.0D;

    private final double range;

    private final ArrayDeque<BlockPos> heardQueue = new ArrayDeque<>();

    private EntityLivingBase lastTrackedTarget = null;

    private int lastSensedGameTick = Integer.MIN_VALUE;

    public XenomorphHostileTargetSelector(double range) {
        this.range = range;
    }

    public void hearSound(Vec3d pos) {
        BlockPos incoming = new BlockPos(pos);

        for (BlockPos queued : heardQueue) {
            int dx = queued.getX() - incoming.getX();
            int dy = queued.getY() - incoming.getY();
            int dz = queued.getZ() - incoming.getZ();
            if (dx * dx + dy * dy + dz * dz < 4.0 * 4.0) {
                return;
            }
        }

        if (heardQueue.size() >= 15) {
            heardQueue.pollFirst();
        }

        heardQueue.addLast(incoming);
    }

    @Override
    public EntityLivingBase findTarget(E mob, Blackboard blackboard) {
        EntityLivingBase current = blackboard.get(CommonBlackboardKeys.TARGET);
        int currentTick = (int) mob.world.getTotalWorldTime();

        if (current != lastTrackedTarget) {
            lastTrackedTarget = current;
            lastSensedGameTick = current != null ? currentTick : Integer.MIN_VALUE;
        }

        if (
            current != null && current.isEntityAlive() && TargetingUtils.validTarget(mob).test(current)
                && !isReserved(mob, blackboard, current)
                && (isCommittedTo(mob, current) || !(current instanceof IMob)
                    || isWorthHunting(mob, blackboard, current))
        ) {
            if (canSense(mob, current)) {
                lastSensedGameTick = currentTick;
                lastTrackedTarget = pickStraggler(mob, blackboard, current);
                return lastTrackedTarget;
            }

            boolean withinGraceWindow = lastSensedGameTick != Integer.MIN_VALUE
                && currentTick - lastSensedGameTick <= LOST_SENSE_GRACE_TICKS;

            if (withinGraceWindow && mob.getDistanceSq(current) <= range * range) {
                return current;
            }
        }

        EntityLivingBase spotted = findVisibleCandidate(mob, blackboard);

        if (spotted != null) {
            heardQueue.clear();
            lastTrackedTarget = spotted;
            lastSensedGameTick = currentTick;
            return spotted;
        }

        if (!heardQueue.isEmpty() && blackboard.get(CommonBlackboardKeys.DESTINATION) == null) {
            BlockPos nextPos = heardQueue.pollFirst();
            blackboard.set(CommonBlackboardKeys.DESTINATION, nextPos);
        }

        return null;
    }

    private boolean canSense(E mob, EntityLivingBase candidate) {
        if (TargetingUtils.canSee(mob, candidate)) {
            return true;
        }
        return mob.getDistanceSq(candidate) <= CLOSE_SENSE_RANGE * CLOSE_SENSE_RANGE;
    }

    private EntityLivingBase findVisibleCandidate(E mob, Blackboard blackboard) {
        List<EntityLivingBase> nearby = mob.world.getEntitiesWithinAABB(
            EntityLivingBase.class,
            mob.getEntityBoundingBox().grow(range),
            candidate -> isValidCandidate(mob, candidate) && !isReserved(mob, blackboard, candidate)
                && isWorthHunting(mob, blackboard, candidate)
        );

        EntityLivingBase closest = null;
        double closestDistSq = Double.MAX_VALUE;
        for (EntityLivingBase candidate : nearby) {
            double distSq = mob.getDistanceSq(candidate);
            if (distSq < closestDistSq && TargetingUtils.canSee(mob, candidate)) {
                closestDistSq = distSq;
                closest = candidate;
            }
        }
        return closest;
    }

    public static boolean isWorthHunting(AbstractAlienEntity mob, Blackboard blackboard, EntityLivingBase candidate) {
        if (mob.isMigrating()) {
            return isThreatTo(mob, candidate);
        }

        HiveRaid raid = mob.getRaid();

        if (raid != null) {
            return raid.isTargeting(candidate) || raid.isAssault() && candidate instanceof EntityPlayer
                || isThreatTo(mob, candidate);
        }

        return candidate instanceof EntityPlayer || isThreatTo(mob, candidate) || isNearbyPrey(mob, candidate)
            || !isFoundingNest(mob, blackboard);
    }

    private static boolean isNearbyPrey(AbstractAlienEntity mob, EntityLivingBase candidate) {
        return !(candidate instanceof IMob) && mob.getDistanceSq(candidate) <= PREY_RANGE * PREY_RANGE;
    }

    private static boolean isCommittedTo(AbstractAlienEntity mob, EntityLivingBase target) {
        return mob.getDistanceSq(target) <= COMMITTED_RANGE * COMMITTED_RANGE;
    }

    private static boolean isThreatTo(AbstractAlienEntity mob, EntityLivingBase candidate) {
        return candidate == mob.getRevengeTarget()
            || candidate instanceof EntityLiving && ((EntityLiving) candidate).getAttackTarget() == mob
                && mob.getDistanceSq(((EntityLiving) candidate)) <= THREAT_RANGE * THREAT_RANGE;
    }

    private static boolean isFoundingNest(AbstractAlienEntity mob, Blackboard blackboard) {
        if (
            !(mob instanceof XenomorphEntity) || !CommonMod.getConfig().nestBeforeHunting
                || !(mob.world instanceof WorldServer)
        ) {
            return false;
        }

        WorldServer level = (WorldServer) mob.world;

        HiveMemory hive = blackboard.get(AiKeys.HIVE_MEMORY);

        return hive != null && !hive.isDomeComplete() && hive.hasRoomForStructure()
            && GriefingRules.canEntityGrief(level, mob);
    }

    private static boolean isReserved(EntityLivingBase mob, Blackboard blackboard, EntityLivingBase candidate) {
        HiveMemory hive = blackboard.get(AiKeys.HIVE_MEMORY);
        return hive != null
            && hive.hosts().isReserved(candidate.getUniqueID(), mob.getUniqueID(), mob.world.getTotalWorldTime());
    }

    private boolean isValidCandidate(E mob, EntityLivingBase candidate) {
        if (!TargetingUtils.validTarget(mob).test(candidate)) {
            return false;
        }
        double distSq = mob.getDistanceSq(candidate);
        double reach = mob.isHiding() ? wakeRange(candidate) : range;
        return distSq <= reach * reach;
    }

    private static double wakeRange(EntityLivingBase candidate) {
        int wakeRange = CommonMod.getConfig().hidingWakeRange;
        return candidate.isSneaking() ? wakeRange * 0.5D : wakeRange;
    }

    private EntityLivingBase pickStraggler(E mob, Blackboard blackboard, EntityLivingBase current) {
        if (
            !CommonMod.getConfig().aliensPickOffStragglers || mob.hurtTime > 0
                || isCommittedTo(mob, current)
        ) {
            return current;
        }

        EntityLivingBase straggler = HuntingGroup.pickStraggler(current);

        return straggler != current && isValidCandidate(mob, straggler) && !isReserved(mob, blackboard, straggler)
            && isWorthHunting(mob, blackboard, straggler) && TargetingUtils.canSee(mob, straggler)
                ? straggler
                : current;
    }

    public void onTargetKilled() {
        heardQueue.clear();
    }
}
