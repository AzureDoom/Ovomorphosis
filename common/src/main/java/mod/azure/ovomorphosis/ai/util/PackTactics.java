package mod.azure.ovomorphosis.ai.util;

import net.minecraft.sounds.SoundSource;
import net.minecraft.world.entity.LivingEntity;

import mod.azure.ovomorphosis.CommonMod;
import mod.azure.ovomorphosis.entities.AbstractAlienEntity;
import mod.azure.ovomorphosis.registry.SoundRegistry;

public final class PackTactics {

    private static final int CHECK_TICKS = 5;

    private static final int ARMED_MEMORY_TICKS = 100;

    private static final int RUSH_TICKS = 400;

    private static final int CORNERED_TICKS = 60;

    private static final int CALL_TICKS = 200;

    private static final double CORNERED_RANGE_SQR = 3.5D * 3.5D;

    private static final double PACK_RANGE = 24.0D;

    private static final double FACING_DOT = 0.25D;

    private LivingEntity assessed;

    private boolean holdingBack;

    private long nextCheck;

    private long armedUntil;

    private long rushUntil;

    private long corneredUntil;

    private long nextCall;

    public boolean isHoldingBack(AbstractAlienEntity mob, LivingEntity target, boolean defendingHive) {
        var config = CommonMod.getConfig();

        if (!config.aliensAvoidArmedTargets) {
            return false;
        }

        var tick = mob.level().getGameTime();

        if (target != assessed) {
            assessed = target;
            nextCheck = 0L;
            armedUntil = 0L;
            rushUntil = 0L;
            corneredUntil = 0L;
        }

        if (tick < nextCheck) {
            return holdingBack && !defendingHive;
        }

        nextCheck = tick + CHECK_TICKS;
        holdingBack = assess(mob, target, tick, config.aliensPackSize, config.aliensCallRange);
        return holdingBack && !defendingHive;
    }

    private boolean assess(AbstractAlienEntity mob, LivingEntity target, long tick, int packSize, double callRange) {
        if (WeaponThreat.isHeavilyArmed(target)) {
            armedUntil = tick + ARMED_MEMORY_TICKS;
        }

        if (tick >= armedUntil) {
            return false;
        }

        if (tick >= nextCall) {
            nextCall = tick + CALL_TICKS;
            callPack(mob, target, callRange);
        }

        if (countPack(mob, target) >= packSize) {
            rushUntil = tick + RUSH_TICKS;
        }

        var watched = isWatching(target, mob);

        if (watched && mob.distanceToSqr(target) <= CORNERED_RANGE_SQR) {
            corneredUntil = tick + CORNERED_TICKS;
        }

        return watched && tick >= rushUntil && tick >= corneredUntil;
    }

    private static int countPack(AbstractAlienEntity mob, LivingEntity target) {
        return 1 + mob.level()
            .getEntitiesOfClass(
                AbstractAlienEntity.class,
                target.getBoundingBox().inflate(PACK_RANGE),
                ally -> ally != mob && ally.canJoinPack() && ally.getHuntTarget() == target
            )
            .size();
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
