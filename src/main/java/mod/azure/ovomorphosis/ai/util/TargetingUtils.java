package mod.azure.ovomorphosis.ai.util;

import com.azure.azurecortex.api.blackboard.Blackboard;
import com.azure.azurecortex.util.McCompat;
import com.google.common.collect.ImmutableList;
import net.minecraft.block.state.IBlockState;
import net.minecraft.entity.Entity;
import net.minecraft.entity.EntityLiving;
import net.minecraft.entity.EntityLivingBase;
import net.minecraft.entity.SharedMonsterAttributes;
import net.minecraft.entity.monster.EntityCreeper;
import net.minecraft.entity.monster.EntityPolarBear;
import net.minecraft.entity.monster.EntityVex;
import net.minecraft.entity.monster.IMob;
import net.minecraft.entity.passive.EntityAmbientCreature;
import net.minecraft.entity.passive.EntityBat;
import net.minecraft.entity.passive.EntityLlama;
import net.minecraft.entity.passive.EntityWaterMob;
import net.minecraft.entity.passive.EntityWolf;
import net.minecraft.entity.player.EntityPlayer;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Vec3d;
import net.minecraft.world.World;

import java.util.List;
import java.util.function.Predicate;
import javax.annotation.Nullable;

import mod.azure.ovomorphosis.CommonMod;
import mod.azure.ovomorphosis.ai.core.AiKeys;
import mod.azure.ovomorphosis.compat.XenomorphTypesCompat;
import mod.azure.ovomorphosis.config.OvomorphosisConfig;
import mod.azure.ovomorphosis.entities.AbstractAlienEntity;
import mod.azure.ovomorphosis.entities.facehugger.FacehuggerEntity;
import mod.azure.ovomorphosis.infection.InfectionManager;
import mod.azure.ovomorphosis.registry.BlockRegistry;
import mod.azure.ovomorphosis.util.BlockTraversal;
import mod.azure.ovomorphosis.util.CollisionShape;
import mod.azure.ovomorphosis.util.EntityCompat;
import mod.azure.ovomorphosis.util.EntityIds;
import mod.azure.ovomorphosis.util.ModTags;
import mod.azure.ovomorphosis.util.VecCompat;

public final class TargetingUtils {

    private static final double FIGHTER_DAMAGE = 3.0D;

    private static final double MAX_SIGHT_SQR = 128.0D * 128.0D;

    private static final double BODY_SIGHT_SQR = 32.0D * 32.0D;

    private TargetingUtils() {}

    public static Predicate<EntityLivingBase> validTarget(EntityLivingBase mob) {
        return baseValid(mob)
            .and(notAnnoyingMobs())
            .and(notExploding())
            .and(inRangeOrVisible(mob));
    }

    public static boolean isHiveAlly(@Nullable Entity entity) {
        return entity instanceof AbstractAlienEntity
            && !ModTags.HIVE_ENEMIES.contains(entity);
    }

    public static boolean isAmbientWildlife(@Nullable Entity entity) {
        return entity instanceof EntityWaterMob || entity instanceof EntityBat;
    }

    public static boolean isWeakEnoughToGrab(EntityLivingBase target) {
        OvomorphosisConfig config = CommonMod.getConfig();

        if (!(target instanceof EntityPlayer) && !config.grabHealthAppliesToPassiveMobs && !canFightBack(target)) {
            return true;
        }

        return target.getHealth() <= target.getMaxHealth() * config.grabMaxHealthFraction;
    }

    private static boolean canFightBack(EntityLivingBase target) {
        return target instanceof IMob || target instanceof EntityWolf || target instanceof EntityPolarBear
            || target instanceof EntityLlama
            || EntityCompat.hasAttribute(target, SharedMonsterAttributes.ATTACK_DAMAGE)
                && EntityCompat.getAttributeValue(target, SharedMonsterAttributes.ATTACK_DAMAGE) >= FIGHTER_DAMAGE;
    }

    public static Predicate<EntityLivingBase> validTargetSmallDistance(EntityLivingBase mob) {
        return baseValid(mob)
            .and(notAnnoyingMobs())
            .and(notExploding())
            .and(inRangeOrVisibleSmall(mob));
    }

    public static Predicate<EntityLivingBase> baseValid(EntityLivingBase mob) {
        return attachable(mob).and(
            e -> isUndead(e)
                || e.world.getBlockState(new BlockPos(e)) != BlockRegistry.RESIN_WEB_CROSS.getDefaultState()
        );
    }

    private static Predicate<EntityLivingBase> attachable(EntityLivingBase mob) {
        return e -> e != null &&
            e.isEntityAlive() &&
            e != mob &&
            !EntityCompat.isSpectator(e) &&
            !(e instanceof EntityPlayer && (((EntityPlayer) e).isCreative() || ((EntityPlayer) e).isSpectator())) &&
            e.getClass() != mob.getClass() &&
            !isHiveAlly(e) &&
            e.getPassengers().stream().noneMatch(AbstractAlienEntity.class::isInstance) &&
            !(e.getControllingPassenger() != null) &&
            (!e.isRiding() || !(e.getRidingEntity() instanceof AbstractAlienEntity)) &&
            !ModTags.TARGET_BLACKLIST.contains(e) &&
            !InfectionManager.isInfected(e);
    }

    public static boolean isUndead(EntityLivingBase entity) {
        return entity.isEntityUndead() || ModTags.UNDEAD.contains(entity);
    }

    public static boolean isFromBlacklistedMod(EntityLivingBase entity) {
        String mod = EntityIds.of(entity).getResourceDomain();
        for (String blacklisted : CommonMod.getConfig().compatConfigs.blacklistedMods) {
            if (blacklisted.trim().equals(mod)) {
                return true;
            }
        }
        return false;
    }

    public static Predicate<EntityLivingBase> eggmorphValid() {
        return e -> e != null &&
            e.isEntityAlive() &&
            !EntityCompat.isSpectator(e) &&
            !(e instanceof EntityPlayer && (((EntityPlayer) e).isCreative() || ((EntityPlayer) e).isSpectator())) &&
            !(e instanceof AbstractAlienEntity) &&
            !XenomorphTypesCompat.blocksHost(e) &&
            e.getPassengers().stream().noneMatch(AbstractAlienEntity.class::isInstance) &&
            !(e.getControllingPassenger() != null) &&
            !ModTags.TARGET_BLACKLIST.contains(e) &&
            !isFromBlacklistedMod(e) &&
            !isUndead(e) &&
            !InfectionManager.isInfected(e);
    }

    public static Predicate<EntityLivingBase> notAnnoyingMobs() {
        return e -> !(e instanceof EntityBat) &&
            !(e instanceof EntityWaterMob);
    }

    public static Predicate<EntityLivingBase> notExploding() {
        return e -> !(e instanceof EntityCreeper && (((EntityCreeper) e).hasIgnited() || ((EntityCreeper) e)
            .getCreeperState() > 0));
    }

    public static Predicate<EntityLivingBase> inRangeOrVisible(EntityLivingBase mob) {
        return e -> {
            if (e.isSneaking()) {
                return canSee(mob, e);
            }
            double dist = mob.getDistanceSq(e);
            return dist <= 4096 || canSee(mob, e);
        };
    }

    public static Predicate<EntityLivingBase> inRangeOrVisibleSmall(EntityLivingBase mob) {
        return e -> {
            double dist = mob.getDistanceSq(e);
            return dist <= 1024;
        };
    }

    public static boolean isInAttackRange(EntityLiving mob, EntityLivingBase target, double reach) {
        return mob.getEntityBoundingBox()
            .grow(reach)
            .intersects(target.getEntityBoundingBox());
    }

    public static boolean isFacehuggerHost(EntityLivingBase target) {
        if (target instanceof EntityAmbientCreature)
            return false;

        if (target instanceof EntityVex)
            return false;

        if (isUndead(target))
            return false;

        if (target instanceof AbstractAlienEntity)
            return false;

        if (ModTags.FACEHUGGER_BLACKLIST.contains(target))
            return false;

        if (!(ModTags.XENOMORPH_HOST.contains(target) || ModTags.RUNNER_HOST.contains(target)))
            return false;

        if (isFacehuggerAttached(target))
            return false;

        return !InfectionManager.isInfected(target) && !XenomorphTypesCompat.blocksHost(target);
    }

    public static boolean faceHuggerTest(EntityLivingBase self, EntityLivingBase target) {
        if (!isFacehuggerHost(target)) {
            return false;
        }

        return self instanceof FacehuggerEntity
            ? attachable(self).and(notAnnoyingMobs())
                .and(notExploding())
                .and(inRangeOrVisibleSmall(self))
                .test(target)
            : validTargetSmallDistance(self).test(target);
    }

    public static boolean isFacehuggerAttached(Entity entity) {
        return (entity != null && entity.getPassengers().stream().anyMatch(FacehuggerEntity.class::isInstance));
    }

    public static boolean canSee(EntityLivingBase viewer, EntityLivingBase target) {
        for (Vec3d point : sightPoints(viewer, target)) {
            BlockPos[] glass = new BlockPos[1];

            if (
                isSightClear(viewer, point, glass)
                    && (glass[0] == null || CommonMod.getConfig().aliensSeeThroughGlass)
            ) {
                return true;
            }
        }

        return false;
    }

    public static @Nullable BlockPos findGlassBetween(EntityLivingBase viewer, EntityLivingBase target) {
        BlockPos nearest = null;

        for (Vec3d point : sightPoints(viewer, target)) {
            BlockPos[] glass = new BlockPos[1];

            if (!isSightClear(viewer, point, glass)) {
                continue;
            }

            if (glass[0] == null) {
                return null;
            }

            if (nearest == null) {
                nearest = glass[0];
            }
        }

        return nearest;
    }

    private static List<Vec3d> sightPoints(EntityLivingBase viewer, EntityLivingBase target) {
        double distance = McCompat.eyePosition(viewer).squareDistanceTo(McCompat.eyePosition(target));

        if (viewer.world != target.world || distance > MAX_SIGHT_SQR) {
            return ImmutableList.of();
        }

        return distance > BODY_SIGHT_SQR
            ? ImmutableList.of(McCompat.eyePosition(target))
            : ImmutableList.of(
                McCompat.eyePosition(target),
                new Vec3d(target.posX, (target.posY + target.height * 0.5D), target.posZ),
                new Vec3d(target.posX, (target.posY + target.height * 0.1D), target.posZ)
            );
    }

    private static boolean isSightClear(EntityLivingBase viewer, Vec3d to, BlockPos[] glass) {
        Vec3d from = McCompat.eyePosition(viewer);
        return BlockTraversal.allMatch(from, to, pos -> {
            IBlockState state = viewer.world.getBlockState(pos);
            CollisionShape shape = CollisionShape.of(viewer.world, pos, state, viewer, false);

            if (shape.isEmpty() || shape.clip(from, to, pos) == null) {
                return true;
            }

            if (!ModTags.SEE_THROUGH.contains(state)) {
                return false;
            }

            if (glass[0] == null) {
                glass[0] = pos.toImmutable();
            }

            return true;
        });
    }

    public static boolean hasMeleeLineOfSight(EntityLiving mob, EntityLivingBase target) {
        World level = mob.world;

        Vec3d from = McCompat.eyePosition(mob);
        Vec3d to = McCompat.eyePosition(target);

        return VecCompat.clip(level, from, to) == null;
    }

    public static boolean hasNearbyWebCross(Blackboard blackboard, AbstractAlienEntity xenomorph) {
        HiveMemory memory = blackboard.get(AiKeys.HIVE_MEMORY);
        if (memory == null)
            return false;
        return memory.findNearestOwnedWebCross(xenomorph.world, new BlockPos(xenomorph), 128.0D)
            .isPresent();
    }

    public static BlockPos findNearbyGroundPos(AbstractAlienEntity mob) {
        World level = mob.world;
        BlockPos origin = new BlockPos(mob);

        for (int dy = 1; dy <= 16; dy++) {
            BlockPos candidate = origin.down(dy);
            BlockPos below = candidate.down();
            if (
                McCompat.hasNoCollision(level, candidate)
                    && !level.getBlockState(candidate).getMaterial().isLiquid()
                    && !McCompat.hasNoCollision(level, below)
            ) {
                return candidate;
            }
        }

        int[][] lateralDirs = {
            { 1, 0 },
            { -1, 0 },
            { 0, 1 },
            { 0, -1 },
            { 1, 1 },
            { 1, -1 },
            { -1, 1 },
            { -1, -1 }
        };
        for (int radius = 1; radius <= 24; radius++) {
            for (int[] dir : lateralDirs) {
                BlockPos lateral = origin.add(dir[0] * radius, 0, dir[1] * radius);
                for (int dy = 0; dy <= 16; dy++) {
                    BlockPos candidate = lateral.down(dy);
                    BlockPos below = candidate.down();
                    if (
                        McCompat.hasNoCollision(level, candidate)
                            && !level.getBlockState(candidate).getMaterial().isLiquid()
                            && !McCompat.hasNoCollision(level, below)
                    ) {
                        return candidate;
                    }
                }
            }
        }
        return null;
    }

    @SuppressWarnings("unchecked")
    public static <T> T self(Object object) {
        return (T) object;
    }
}
