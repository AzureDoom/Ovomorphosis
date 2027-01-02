package mod.azure.ovomorphosis.ai.util;

import net.minecraft.server.level.ServerLevel;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.level.LightLayer;

import java.util.List;

import mod.azure.ovomorphosis.CommonMod;
import mod.azure.ovomorphosis.entities.AbstractAlienEntity;
import mod.azure.ovomorphosis.registry.SoundRegistry;
import mod.azure.ovomorphosis.services.XenoServices;

public final class PackTactics {

    public static final int LIT_LEVEL = 7;

    private static final int CHECK_TICKS = 5;

    private static final int ARMED_MEMORY_TICKS = 100;

    private static final int RUSH_TICKS = 400;

    private static final int DARKEN_TICKS = 300;

    private static final int SHADOW_TICKS = 900;

    private static final int SHADOW_REST_TICKS = 600;

    private static final int CORNERED_TICKS = 60;

    private static final int CALL_TICKS = 200;

    private static final double CORNERED_RANGE_SQR = 3.5D * 3.5D;

    private static final double PACK_RANGE = 24.0D;

    private static final double SAME_GROUP_RANGE_SQR = 16.0D * 16.0D;

    private static final double FACING_DOT = 0.25D;

    private LivingEntity assessed;

    private boolean holdingBack;

    private boolean cuttingLights;

    private boolean lightsOutOfReach;

    private long nextCheck;

    private long armedUntil;

    private long rushUntil;

    private long corneredUntil;

    private long nextCall;

    private long darkenUntil;

    private long shadowUntil;

    private long nextShadow;

    public boolean isHoldingBack(AbstractAlienEntity mob, LivingEntity target, boolean defendingHive) {
        var raid = mob.getRaid();

        if (raid != null && raid.isTargeting(target)) {
            if (target != assessed) {
                assessed = target;
                lightsOutOfReach = false;
                nextCheck = 0L;
                armedUntil = 0L;
                corneredUntil = 0L;
            }

            cuttingLights = raid.isCuttingLights(mob.getUUID()) && !lightsOutOfReach && isLampLit(mob, target);
            return !defendingHive && raid.isHoldingBack(mob.getUUID());
        }

        var config = CommonMod.getConfig();

        if (!config.aliensAvoidArmedTargets && !config.aliensPickOffStragglers) {
            return false;
        }

        var tick = mob.level().getGameTime();

        if (target != assessed) {
            if (assessed == null || assessed.distanceToSqr(target) > SAME_GROUP_RANGE_SQR) {
                rushUntil = 0L;
                darkenUntil = 0L;
                lightsOutOfReach = false;
            }

            assessed = target;
            nextCheck = 0L;
            armedUntil = 0L;
            corneredUntil = 0L;
        }

        if (tick < nextCheck) {
            return holdingBack && !defendingHive;
        }

        nextCheck = tick + CHECK_TICKS;
        cuttingLights = false;
        holdingBack = assess(mob, target, tick, config.aliensPackSize, config.aliensCallRange);
        return holdingBack && !defendingHive;
    }

    public boolean isCuttingLights() {
        return cuttingLights;
    }

    public void giveUpOnLights() {
        lightsOutOfReach = true;
        cuttingLights = false;
    }

    private boolean assess(AbstractAlienEntity mob, LivingEntity target, long tick, int packSize, double callRange) {
        var config = CommonMod.getConfig();

        if (config.aliensAvoidArmedTargets && WeaponThreat.isHeavilyArmed(target)) {
            armedUntil = tick + ARMED_MEMORY_TICKS;
        }

        var companions = config.aliensPickOffStragglers
            ? HuntingGroup.findCompanions(target)
            : List.<LivingEntity>of();
        var shadowing = isShadowing(target, companions, tick);

        if (tick >= armedUntil && !shadowing) {
            darkenUntil = 0L;
            return false;
        }

        if (tick >= nextCall) {
            nextCall = tick + CALL_TICKS;
            callPack(mob, target, callRange);
        }

        var pack = findPack(mob, target, companions);
        var waiting = false;

        if (pack.size() + 1 >= packSize) {
            waiting = tick >= rushUntil && isWaitingForDark(mob, target, pack, tick);

            if (!waiting) {
                rushUntil = tick + RUSH_TICKS;
            }
        } else {
            darkenUntil = 0L;
        }

        var watched = isWatching(target, mob) || shadowing && HuntingGroup.isWatchedByAny(companions, mob);

        if (watched && mob.distanceToSqr(target) <= CORNERED_RANGE_SQR) {
            corneredUntil = tick + CORNERED_TICKS;
        }

        return (watched || waiting) && tick >= rushUntil && tick >= corneredUntil;
    }

    private boolean isShadowing(LivingEntity target, List<LivingEntity> companions, long tick) {
        if (!HuntingGroup.isProtected(target, companions)) {
            return false;
        }

        if (tick >= nextShadow) {
            shadowUntil = tick + SHADOW_TICKS;
        }

        if (tick >= shadowUntil) {
            return false;
        }

        nextShadow = tick + SHADOW_REST_TICKS;
        return true;
    }

    private boolean isWaitingForDark(
        AbstractAlienEntity mob,
        LivingEntity target,
        List<AbstractAlienEntity> pack,
        long tick
    ) {
        if (!CommonMod.getConfig().aliensCutLights || !isLampLit(mob, target)) {
            return false;
        }

        if (darkenUntil == 0L) {
            darkenUntil = tick + DARKEN_TICKS;
            lightsOutOfReach = false;
        }

        if (tick >= darkenUntil) {
            return false;
        }

        cuttingLights = !lightsOutOfReach && pack.stream().allMatch(ally -> ally.getId() > mob.getId());
        return true;
    }

    private static boolean isLampLit(AbstractAlienEntity mob, LivingEntity target) {
        if (
            !(mob.level() instanceof ServerLevel level)
                || !XenoServices.COMMON_REGISTRY.canEntityGrief(level, mob)
        ) {
            return false;
        }

        var pos = target.blockPosition();
        var lamps = level.getBrightness(LightLayer.BLOCK, pos);
        return lamps >= LIT_LEVEL && level.getMaxLocalRawBrightness(pos) <= lamps;
    }

    private static List<AbstractAlienEntity> findPack(
        AbstractAlienEntity mob,
        LivingEntity target,
        List<LivingEntity> companions
    ) {
        return mob.level()
            .getEntitiesOfClass(
                AbstractAlienEntity.class,
                target.getBoundingBox().inflate(PACK_RANGE),
                ally -> ally != mob && ally.canJoinPack() && isHunting(ally, target, companions)
            );
    }

    private static boolean isHunting(
        AbstractAlienEntity ally,
        LivingEntity target,
        List<LivingEntity> companions
    ) {
        var hunted = ally.getHuntTarget();
        return hunted != null && (hunted == target || companions.contains(hunted));
    }

    private static void callPack(AbstractAlienEntity mob, LivingEntity target, double range) {
        if (range <= 0.0D) {
            return;
        }

        var answered = false;

        for (
            var ally : mob.level()
                .getEntitiesOfClass(
                    AbstractAlienEntity.class,
                    mob.getBoundingBox().inflate(range),
                    ally -> ally != mob && ally.canJoinPack() && ally.getHuntTarget() == null
                )
        ) {
            ally.answerCall(target);
            answered = true;
        }

        if (answered) {
            mob.level()
                .playSound(
                    null,
                    mob.blockPosition(),
                    SoundRegistry.XENOMORPH_IDLE.get(),
                    SoundSource.HOSTILE,
                    2.0F,
                    0.6F
                );
        }
    }

    public static boolean isWatching(LivingEntity target, AbstractAlienEntity mob) {
        var offset = mob.getBoundingBox().getCenter().subtract(target.getEyePosition());
        return target.getLookAngle().dot(offset.normalize()) > FACING_DOT && target.hasLineOfSight(mob);
    }
}
