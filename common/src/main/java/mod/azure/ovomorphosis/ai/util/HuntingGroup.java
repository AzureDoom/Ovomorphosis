package mod.azure.ovomorphosis.ai.util;

import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.phys.Vec3;

import java.util.List;

import mod.azure.ovomorphosis.entities.AbstractAlienEntity;
import mod.azure.ovomorphosis.util.ModTags;

public final class HuntingGroup {

    private static final double GROUP_RANGE = 16.0D;

    private static final double PROTECTED_RANGE_SQR = 8.0D * 8.0D;

    private static final double REAR_WEIGHT = 0.6D;

    private static final double SWITCH_MARGIN = 2.5D;

    private HuntingGroup() {}

    public static List<LivingEntity> findCompanions(LivingEntity target) {
        if (!canTravelInGroup(target)) {
            return List.of();
        }

        return target.level()
            .getEntitiesOfClass(
                LivingEntity.class,
                target.getBoundingBox().inflate(GROUP_RANGE),
                other -> other != target && other.isAlive() && canTravelInGroup(other)
            );
    }

    public static boolean isProtected(LivingEntity target, List<LivingEntity> companions) {
        return hasPlayer(target, companions)
            && companions.stream().anyMatch(other -> other.distanceToSqr(target) <= PROTECTED_RANGE_SQR);
    }

    public static boolean isAlone(LivingEntity target) {
        return findCompanions(target).isEmpty();
    }

    public static boolean isWatchedByAny(List<LivingEntity> companions, AbstractAlienEntity mob) {
        return companions.stream().anyMatch(other -> PackTactics.isWatching(other, mob));
    }

    public static LivingEntity pickStraggler(LivingEntity target) {
        var companions = findCompanions(target);

        if (!hasPlayer(target, companions)) {
            return target;
        }

        var center = target.position();
        var heading = facing(target);

        for (var other : companions) {
            center = center.add(other.position());
            heading = heading.add(facing(other));
        }

        center = center.scale(1.0D / (companions.size() + 1));
        heading = heading.normalize();

        var best = target;
        var bestScore = exposure(target, center, heading) + SWITCH_MARGIN;

        for (var other : companions) {
            var score = exposure(other, center, heading);

            if (score > bestScore) {
                bestScore = score;
                best = other;
            }
        }

        return best;
    }

    private static double exposure(LivingEntity member, Vec3 center, Vec3 heading) {
        var offset = member.position().subtract(center);
        return offset.length() - offset.dot(heading) * REAR_WEIGHT;
    }

    private static Vec3 facing(LivingEntity member) {
        var look = member.getLookAngle();
        return new Vec3(look.x, 0.0D, look.z).normalize();
    }

    private static boolean hasPlayer(LivingEntity target, List<LivingEntity> companions) {
        return !companions.isEmpty()
            && (target instanceof Player || companions.stream().anyMatch(Player.class::isInstance));
    }

    private static boolean canTravelInGroup(LivingEntity entity) {
        if (entity instanceof Player player) {
            return !player.isCreative() && !player.isSpectator();
        }

        return entity.getType().builtInRegistryHolder().is(ModTags.TRAVELS_IN_GROUPS);
    }
}
