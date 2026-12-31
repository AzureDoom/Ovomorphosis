package mod.azure.ovomorphosis.util;

import net.minecraft.entity.Entity;
import net.minecraft.entity.projectile.EntityArrow;
import net.minecraft.entity.projectile.EntityFireball;
import net.minecraft.entity.projectile.EntityThrowable;

import javax.annotation.Nullable;

import mod.azure.ovomorphosis.compat.gun.GunCompat;

public final class ProjectileOwners {

    private ProjectileOwners() {}

    @Nullable
    public static Entity of(Entity projectile) {
        if (projectile instanceof EntityArrow) {
            return ((EntityArrow) projectile).shootingEntity;
        }
        if (projectile instanceof EntityThrowable) {
            return ((EntityThrowable) projectile).getThrower();
        }
        if (projectile instanceof EntityFireball) {
            return ((EntityFireball) projectile).shootingEntity;
        }
        return GunCompat.findShooter(projectile);
    }
}
