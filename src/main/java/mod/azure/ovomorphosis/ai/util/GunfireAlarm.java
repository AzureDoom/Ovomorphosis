package mod.azure.ovomorphosis.ai.util;

import net.minecraft.entity.Entity;
import net.minecraft.entity.EntityLivingBase;
import net.minecraft.entity.IProjectile;
import net.minecraft.entity.player.EntityPlayer;
import net.minecraft.item.ItemStack;
import net.minecraft.util.math.AxisAlignedBB;
import net.minecraft.world.WorldServer;

import java.util.Map;
import java.util.Random;
import java.util.WeakHashMap;
import javax.annotation.Nullable;

import mod.azure.ovomorphosis.CommonMod;
import mod.azure.ovomorphosis.compat.gun.GunCompat;
import mod.azure.ovomorphosis.config.OvomorphosisConfig;
import mod.azure.ovomorphosis.entities.AbstractAlienEntity;
import mod.azure.ovomorphosis.util.ProjectileOwners;

public final class GunfireAlarm {

    private static final int REPORT_INTERVAL = 20;

    private static final double MAX_VERTICAL_RANGE = 64.0D;

    private static final double GUESS_ERROR = 0.1D;

    private static final Map<EntityLivingBase, Long> LAST_REPORT = new WeakHashMap<>();

    private GunfireAlarm() {}

    public static void onEntityAdded(WorldServer level, Entity entity) {
        if (
            !(entity instanceof IProjectile) && !GunCompat.isGunProjectile(entity)
                || !(ProjectileOwners.of(entity) instanceof EntityLivingBase)
        ) {
            return;
        }

        EntityLivingBase shooter = (EntityLivingBase) ProjectileOwners.of(entity);

        ItemStack weapon = findGun(shooter);

        if (weapon != null) {
            report(level, shooter, weapon);
        }
    }

    public static void report(WorldServer level, EntityLivingBase shooter, ItemStack weapon) {
        if (
            shooter instanceof AbstractAlienEntity || shooter instanceof EntityPlayer && ((EntityPlayer) shooter)
                .isCreative()
        ) {
            return;
        }

        OvomorphosisConfig config = CommonMod.getConfig();
        int range = WeaponThreat.isSuppressed(weapon)
            ? Math.min(config.suppressedGunfireRange, config.gunfireRange)
            : config.gunfireRange;

        if (range <= 0) {
            return;
        }

        long tick = level.getTotalWorldTime();
        Long last = LAST_REPORT.get(shooter);

        if (last != null && tick >= last && tick - last < REPORT_INTERVAL) {
            return;
        }

        LAST_REPORT.put(shooter, tick);

        AxisAlignedBB area = shooter.getEntityBoundingBox().grow(range, Math.min(range, MAX_VERTICAL_RANGE), range);

        for (
            AbstractAlienEntity alien : level.getEntitiesWithinAABB(
                AbstractAlienEntity.class,
                area,
                Entity::isEntityAlive
            )
        ) {
            float distance = alien.getDistance(shooter);

            if (distance <= range) {
                double error = distance * GUESS_ERROR;
                Random random = alien.getRNG();
                alien.hearGunfire(
                    shooter.getPositionVector()
                        .addVector(
                            (random.nextDouble() * 2.0D - 1.0D) * error,
                            0.0D,
                            (random.nextDouble() * 2.0D - 1.0D) * error
                        )
                );
            }
        }
    }

    public static boolean isMuffled(@Nullable Entity source, AbstractAlienEntity listener) {
        if (!(source instanceof EntityLivingBase)) {
            return false;
        }

        EntityLivingBase shooter = (EntityLivingBase) source;

        ItemStack weapon = findGun(shooter);
        int range = CommonMod.getConfig().suppressedGunfireRange;
        return weapon != null && WeaponThreat.isSuppressed(weapon) && listener.getDistanceSq(shooter) > range * range;
    }

    private static @Nullable ItemStack findGun(EntityLivingBase shooter) {
        if (WeaponThreat.isGun(shooter.getHeldItemMainhand())) {
            return shooter.getHeldItemMainhand();
        }

        return WeaponThreat.isGun(shooter.getHeldItemOffhand()) ? shooter.getHeldItemOffhand() : null;
    }
}
