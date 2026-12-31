package mod.azure.ovomorphosis.ai.util;

import com.google.common.collect.ImmutableList;
import net.minecraft.entity.EntityLivingBase;
import net.minecraft.entity.player.EntityPlayer;
import net.minecraft.util.math.Vec3d;

import java.util.List;

import mod.azure.ovomorphosis.entities.AbstractAlienEntity;
import mod.azure.ovomorphosis.util.ModTags;

public final class HuntingGroup {

    private static final double GROUP_RANGE = 16.0D;

    private static final double PROTECTED_RANGE_SQR = 8.0D * 8.0D;

    private static final double REAR_WEIGHT = 0.6D;

    private static final double SWITCH_MARGIN = 2.5D;

    private HuntingGroup() {}

    public static List<EntityLivingBase> findCompanions(EntityLivingBase target) {
        if (!canTravelInGroup(target)) {
            return ImmutableList.of();
        }

        return target.world.getEntitiesWithinAABB(
            EntityLivingBase.class,
            target.getEntityBoundingBox().grow(GROUP_RANGE),
            other -> other != target && other.isEntityAlive() && canTravelInGroup(other)
        );
    }

    public static boolean isProtected(EntityLivingBase target, List<EntityLivingBase> companions) {
        return hasPlayer(target, companions)
            && companions.stream().anyMatch(other -> other.getDistanceSq(target) <= PROTECTED_RANGE_SQR);
    }

    public static boolean isAlone(EntityLivingBase target) {
        return findCompanions(target).isEmpty();
    }

    public static boolean isWatchedByAny(List<EntityLivingBase> companions, AbstractAlienEntity mob) {
        return companions.stream().anyMatch(other -> PackTactics.isWatching(other, mob));
    }

    public static EntityLivingBase pickStraggler(EntityLivingBase target) {
        List<EntityLivingBase> companions = findCompanions(target);

        if (!hasPlayer(target, companions)) {
            return target;
        }

        Vec3d center = target.getPositionVector();
        Vec3d heading = facing(target);

        for (EntityLivingBase other : companions) {
            center = center.add(other.getPositionVector());
            heading = heading.add(facing(other));
        }

        center = center.scale(1.0D / (companions.size() + 1));
        heading = heading.normalize();

        EntityLivingBase best = target;
        double bestScore = exposure(target, center, heading) + SWITCH_MARGIN;

        for (EntityLivingBase other : companions) {
            double score = exposure(other, center, heading);

            if (score > bestScore) {
                bestScore = score;
                best = other;
            }
        }

        return best;
    }

    private static double exposure(EntityLivingBase member, Vec3d center, Vec3d heading) {
        Vec3d offset = member.getPositionVector().subtract(center);
        return offset.lengthVector() - offset.dotProduct(heading) * REAR_WEIGHT;
    }

    private static Vec3d facing(EntityLivingBase member) {
        Vec3d look = member.getLookVec();
        return new Vec3d(look.x, 0.0D, look.z).normalize();
    }

    private static boolean hasPlayer(EntityLivingBase target, List<EntityLivingBase> companions) {
        return !companions.isEmpty()
            && (target instanceof EntityPlayer || companions.stream().anyMatch(EntityPlayer.class::isInstance));
    }

    private static boolean canTravelInGroup(EntityLivingBase entity) {
        if (entity instanceof EntityPlayer) {
            EntityPlayer player = (EntityPlayer) entity;
            return !player.isCreative() && !player.isSpectator();
        }

        return ModTags.TRAVELS_IN_GROUPS.contains(entity);
    }
}
