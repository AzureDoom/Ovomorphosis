package mod.azure.ovomorphosis.ai.hive;

import net.minecraft.entity.EntityLivingBase;
import net.minecraft.entity.monster.EntityCreeper;
import net.minecraft.util.math.BlockPos;
import net.minecraft.world.WorldServer;

import java.util.function.Predicate;
import javax.annotation.Nullable;

import mod.azure.ovomorphosis.CommonMod;
import mod.azure.ovomorphosis.ai.util.HiveMemory;
import mod.azure.ovomorphosis.ai.util.TargetingUtils;
import mod.azure.ovomorphosis.entities.AbstractAlienEntity;
import mod.azure.ovomorphosis.util.MobUtils;
import mod.azure.ovomorphosis.util.ModTags;

public final class HostFinder {

    private static final double SECOND_CHOICE_PENALTY = 24.0D;

    private static final int BURIED_DEPTH = 8;

    private HostFinder() {}

    @SuppressWarnings("deprecation")
    public static boolean isSuitable(
        AbstractAlienEntity hunter,
        HiveMemory hive,
        EntityLivingBase host,
        HostQuota.Use use
    ) {
        if (
            !TargetingUtils.baseValid(hunter)
                .and(TargetingUtils.notAnnoyingMobs())
                .test(host)
                || host instanceof EntityCreeper
                || ModTags.XENO_GRAB_BLACKLIST.contains(host)
                || ModTags.DANGER_ENTITIES.contains(host)
                || !TargetingUtils.isWeakEnoughToGrab(host)
                || !TargetingUtils.isFacehuggerHost(host)
                || hive.hosts().isReserved(host.getUniqueID(), hunter.getUniqueID(), hunter.world.getTotalWorldTime())
        ) {
            return false;
        }

        if (use == HostQuota.Use.EGGMORPH) {
            return true;
        }

        return !MobUtils.hasBlockingHelmet(host)
            && (ModTags.XENOMORPH_HOST.contains(host) || hive.hosts().hasLooseHugger(hunter.getUniqueID())
                || hive.hosts().wantsRunners(CommonMod.getConfig().hiveTargetPopulation));
    }

    public static @Nullable EntityLivingBase findNearest(
        AbstractAlienEntity hunter,
        HiveMemory hive,
        HostQuota.Use use,
        double range,
        Predicate<EntityLivingBase> filter
    ) {
        EntityLivingBase best = null;
        double bestScore = Double.MAX_VALUE;

        for (
            EntityLivingBase host : hunter.world.getEntitiesWithinAABB(
                EntityLivingBase.class,
                hunter.getEntityBoundingBox().grow(range),
                candidate -> filter.test(candidate) && isSuitable(hunter, hive, candidate, use)
                    && isWithinReach(hunter, hive, candidate)
            )
        ) {
            double score = Math.sqrt(hunter.getDistanceSq(host)) + penalty(host, use);

            if (score < bestScore) {
                bestScore = score;
                best = host;
            }
        }

        return best;
    }

    private static boolean isWithinReach(AbstractAlienEntity hunter, HiveMemory hive, EntityLivingBase host) {
        return !(hunter.world instanceof WorldServer)
            || !HiveTerrain.isBuried(((WorldServer) hunter.world), new BlockPos(host), BURIED_DEPTH)
            || hive.isPlannedInterior(new BlockPos(host))
            || hunter.canEntityBeSeen(host);
    }

    @SuppressWarnings("deprecation")
    private static double penalty(EntityLivingBase host, HostQuota.Use use) {
        boolean bearsXenomorph = ModTags.XENOMORPH_HOST.contains(host);
        return bearsXenomorph == (use == HostQuota.Use.IMPREGNATE) ? 0.0D : SECOND_CHOICE_PENALTY;
    }
}
