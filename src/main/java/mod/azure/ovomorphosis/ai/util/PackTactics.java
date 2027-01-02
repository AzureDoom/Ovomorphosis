package mod.azure.ovomorphosis.ai.util;

import com.azure.azurecortex.util.McCompat;
import com.google.common.collect.ImmutableList;
import net.minecraft.entity.EntityLivingBase;
import net.minecraft.util.SoundCategory;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Vec3d;
import net.minecraft.world.EnumSkyBlock;
import net.minecraft.world.WorldServer;

import java.util.List;

import mod.azure.ovomorphosis.CommonMod;
import mod.azure.ovomorphosis.ai.hive.HiveRaid;
import mod.azure.ovomorphosis.config.OvomorphosisConfig;
import mod.azure.ovomorphosis.entities.AbstractAlienEntity;
import mod.azure.ovomorphosis.registry.SoundRegistry;
import mod.azure.ovomorphosis.util.GriefingRules;
import mod.azure.ovomorphosis.util.LightLevels;
import mod.azure.ovomorphosis.util.VecCompat;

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

    private EntityLivingBase assessed;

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

    public boolean isHoldingBack(AbstractAlienEntity mob, EntityLivingBase target, boolean defendingHive) {
        HiveRaid raid = mob.getRaid();

        if (raid != null && raid.isTargeting(target)) {
            if (target != assessed) {
                assessed = target;
                lightsOutOfReach = false;
                nextCheck = 0L;
                armedUntil = 0L;
                corneredUntil = 0L;
            }

            cuttingLights = raid.isCuttingLights(mob.getUniqueID()) && !lightsOutOfReach && isLampLit(mob, target);
            return !defendingHive && raid.isHoldingBack(mob.getUniqueID());
        }

        OvomorphosisConfig config = CommonMod.getConfig();

        if (!config.aliensAvoidArmedTargets && !config.aliensPickOffStragglers) {
            return false;
        }

        long tick = mob.world.getTotalWorldTime();

        if (target != assessed) {
            if (assessed == null || assessed.getDistanceSq(target) > SAME_GROUP_RANGE_SQR) {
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

    private boolean assess(
        AbstractAlienEntity mob,
        EntityLivingBase target,
        long tick,
        int packSize,
        double callRange
    ) {
        OvomorphosisConfig config = CommonMod.getConfig();

        if (config.aliensAvoidArmedTargets && WeaponThreat.isHeavilyArmed(target)) {
            armedUntil = tick + ARMED_MEMORY_TICKS;
        }

        List<EntityLivingBase> companions = config.aliensPickOffStragglers
            ? HuntingGroup.findCompanions(target)
            : ImmutableList.<EntityLivingBase>of();
        boolean shadowing = isShadowing(target, companions, tick);

        if (tick >= armedUntil && !shadowing) {
            darkenUntil = 0L;
            return false;
        }

        if (tick >= nextCall) {
            nextCall = tick + CALL_TICKS;
            callPack(mob, target, callRange);
        }

        List<AbstractAlienEntity> pack = findPack(mob, target, companions);
        boolean waiting = false;

        if (pack.size() + 1 >= packSize) {
            waiting = tick >= rushUntil && isWaitingForDark(mob, target, pack, tick);

            if (!waiting) {
                rushUntil = tick + RUSH_TICKS;
            }
        } else {
            darkenUntil = 0L;
        }

        boolean watched = isWatching(target, mob) || shadowing && HuntingGroup.isWatchedByAny(companions, mob);

        if (watched && mob.getDistanceSq(target) <= CORNERED_RANGE_SQR) {
            corneredUntil = tick + CORNERED_TICKS;
        }

        return (watched || waiting) && tick >= rushUntil && tick >= corneredUntil;
    }

    private boolean isShadowing(EntityLivingBase target, List<EntityLivingBase> companions, long tick) {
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
        EntityLivingBase target,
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

        cuttingLights = !lightsOutOfReach && pack.stream().allMatch(ally -> ally.getEntityId() > mob.getEntityId());
        return true;
    }

    private static boolean isLampLit(AbstractAlienEntity mob, EntityLivingBase target) {
        if (
            !(mob.world instanceof WorldServer)
                || !GriefingRules.canEntityGrief(((WorldServer) mob.world), mob)
        ) {
            return false;
        }

        WorldServer level = (WorldServer) mob.world;

        BlockPos pos = new BlockPos(target);
        int lamps = level.getLightFor(EnumSkyBlock.BLOCK, pos);
        return lamps >= LIT_LEVEL && LightLevels.at(level, pos) <= lamps;
    }

    private static List<AbstractAlienEntity> findPack(
        AbstractAlienEntity mob,
        EntityLivingBase target,
        List<EntityLivingBase> companions
    ) {
        return mob.world.getEntitiesWithinAABB(
            AbstractAlienEntity.class,
            target.getEntityBoundingBox().grow(PACK_RANGE),
            ally -> ally != mob && ally.canJoinPack() && isHunting(ally, target, companions)
        );
    }

    private static boolean isHunting(
        AbstractAlienEntity ally,
        EntityLivingBase target,
        List<EntityLivingBase> companions
    ) {
        EntityLivingBase hunted = ally.getHuntTarget();
        return hunted != null && (hunted == target || companions.contains(hunted));
    }

    private static void callPack(AbstractAlienEntity mob, EntityLivingBase target, double range) {
        if (range <= 0.0D) {
            return;
        }

        boolean answered = false;

        for (
            AbstractAlienEntity ally : mob.world.getEntitiesWithinAABB(
                AbstractAlienEntity.class,
                mob.getEntityBoundingBox().grow(range),
                ally -> ally != mob && ally.canJoinPack() && ally.getHuntTarget() == null
            )
        ) {
            ally.answerCall(target);
            answered = true;
        }

        if (answered) {
            mob.world
                .playSound(
                    null,
                    new BlockPos(mob),
                    SoundRegistry.XENOMORPH_IDLE,
                    SoundCategory.HOSTILE,
                    2.0F,
                    0.6F
                );
        }
    }

    public static boolean isWatching(EntityLivingBase target, AbstractAlienEntity mob) {
        Vec3d offset = VecCompat.centerOf(mob.getEntityBoundingBox()).subtract(McCompat.eyePosition(target));
        return target.getLookVec().dotProduct(offset.normalize()) > FACING_DOT && target.canEntityBeSeen(mob);
    }
}
