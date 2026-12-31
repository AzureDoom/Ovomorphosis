package mod.azure.ovomorphosis.compat.gun;

import net.minecraft.entity.Entity;
import net.minecraft.item.ItemStack;

import java.lang.reflect.Field;
import javax.annotation.Nullable;

final class TechgunsAdapter implements GunAdapter {

    private final Class<?> gun = Reflection.find("techguns.items.guns.GenericGun");

    private final Class<?> projectile = Reflection.find("techguns.entities.projectiles.GenericProjectile");

    private final Field silenced = Reflection.field(gun, "silenced");

    private final Field shooter = Reflection.field(projectile, "shooter");

    @Override
    public boolean isGun(ItemStack stack) {
        return gun.isInstance(stack.getItem());
    }

    @Override
    public boolean isSuppressed(ItemStack stack) {
        return Boolean.TRUE.equals(Reflection.get(silenced, stack.getItem()));
    }

    @Override
    public boolean isProjectile(Entity entity) {
        return projectile.isInstance(entity);
    }

    @Nullable
    @Override
    public Entity findShooter(Entity entity) {
        return (Entity) Reflection.get(shooter, entity);
    }
}
