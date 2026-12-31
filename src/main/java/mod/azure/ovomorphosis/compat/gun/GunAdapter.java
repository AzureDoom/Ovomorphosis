package mod.azure.ovomorphosis.compat.gun;

import net.minecraft.entity.Entity;
import net.minecraft.item.ItemStack;

import javax.annotation.Nullable;

interface GunAdapter {

    boolean isGun(ItemStack stack);

    boolean isSuppressed(ItemStack stack);

    default boolean isProjectile(Entity entity) {
        return false;
    }

    @Nullable
    default Entity findShooter(Entity projectile) {
        return null;
    }
}
