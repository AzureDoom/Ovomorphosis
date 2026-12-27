package mod.azure.ovomorphosis.ai.hive;

import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.monster.Creeper;
import net.minecraft.world.entity.player.Player;
import org.jetbrains.annotations.Nullable;

import java.util.function.Predicate;

import mod.azure.ovomorphosis.CommonMod;
import mod.azure.ovomorphosis.ai.util.HiveMemory;
import mod.azure.ovomorphosis.ai.util.TargetingUtils;
import mod.azure.ovomorphosis.entities.AbstractAlienEntity;
import mod.azure.ovomorphosis.util.MobUtils;
import mod.azure.ovomorphosis.util.ModTags;

public final class HostFinder {

    private static final float SUBDUED_HEALTH = 0.5F;

    private static final double SECOND_CHOICE_PENALTY = 24.0D;

    private static final int BURIED_DEPTH = 8;

    private HostFinder() {}

    @SuppressWarnings("deprecation")
    public static boolean isSuitable(
        AbstractAlienEntity hunter,
        HiveMemory hive,
        LivingEntity host,
        HostQuota.Use use
    ) {
        var type = host.getType().builtInRegistryHolder();

        if (
            !TargetingUtils.baseValid(hunter)
                .and(TargetingUtils.notAnnoyingMobs())
                .test(host)
                || host instanceof Creeper
                || type.is(ModTags.XENO_GRAB_BLACKLIST)
                || type.is(ModTags.DANGER_ENTITIES)
                || host instanceof Player && host.getHealth() > host.getMaxHealth() * SUBDUED_HEALTH
                || !TargetingUtils.isFacehuggerHost(host)
                || hive.hosts().isReserved(host.getUUID(), hunter.getUUID(), hunter.level().getGameTime())
        ) {
            return false;
        }

        if (use == HostQuota.Use.EGGMORPH) {
            return true;
        }

        return !MobUtils.hasBlockingHelmet(host)
            && (type.is(ModTags.XENOMORPH_HOST) || hive.hosts().hasLooseHugger(hunter.getUUID())
                || hive.hosts().wantsRunners(CommonMod.getConfig().hiveTargetPopulation));
    }

    public static @Nullable LivingEntity findNearest(
        AbstractAlienEntity hunter,
        HiveMemory hive,
        HostQuota.Use use,
        double range,
        Predicate<LivingEntity> filter
    ) {
        LivingEntity best = null;
        var bestScore = Double.MAX_VALUE;

        for (
            var host : hunter.level()
                .getEntitiesOfClass(
                    LivingEntity.class,
                    hunter.getBoundingBox().inflate(range),
                    candidate -> filter.test(candidate) && isSuitable(hunter, hive, candidate, use)
                        && isWithinReach(hunter, hive, candidate)
                )
        ) {
            var score = Math.sqrt(hunter.distanceToSqr(host)) + penalty(host, use);

            if (score < bestScore) {
                bestScore = score;
                best = host;
            }
        }

        return best;
    }

    private static boolean isWithinReach(AbstractAlienEntity hunter, HiveMemory hive, LivingEntity host) {
        return !(hunter.level() instanceof ServerLevel level)
            || !HiveTerrain.isBuried(level, host.blockPosition(), BURIED_DEPTH)
            || hive.isPlannedInterior(host.blockPosition())
            || hunter.hasLineOfSight(host);
    }

    @SuppressWarnings("deprecation")
    private static double penalty(LivingEntity host, HostQuota.Use use) {
        var bearsXenomorph = host.getType().builtInRegistryHolder().is(ModTags.XENOMORPH_HOST);
        return bearsXenomorph == (use == HostQuota.Use.IMPREGNATE) ? 0.0D : SECOND_CHOICE_PENALTY;
    }
}
