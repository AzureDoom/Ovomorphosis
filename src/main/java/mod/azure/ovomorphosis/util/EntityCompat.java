package mod.azure.ovomorphosis.util;

import net.minecraft.entity.Entity;
import net.minecraft.entity.EntityLiving;
import net.minecraft.entity.EntityLivingBase;
import net.minecraft.entity.ai.attributes.IAttribute;
import net.minecraft.entity.player.EntityPlayer;
import net.minecraft.util.math.Vec3d;

import java.util.List;
import javax.annotation.Nullable;

import mod.azure.ovomorphosis.entities.AbstractAlienEntity;

public final class EntityCompat {

    public static final int MAX_AIR = 300;

    private static final ThreadLocal<Boolean> FORCED_DISMOUNT = ThreadLocal.withInitial(() -> false);

    private EntityCompat() {}

    @Nullable
    public static Entity getFirstPassenger(Entity entity) {
        List<Entity> passengers = entity.getPassengers();
        return passengers.isEmpty() ? null : passengers.get(0);
    }

    public static void setPosition(Entity entity, Vec3d position) {
        entity.setPosition(position.x, position.y, position.z);
    }

    public static boolean isDying(EntityLivingBase entity) {
        return entity.getHealth() <= 0.0F;
    }

    public static float getScale(Entity entity) {
        return entity instanceof EntityLivingBase && ((EntityLivingBase) entity).isChild() ? 0.5F : 1.0F;
    }

    public static boolean hasAttribute(EntityLivingBase entity, IAttribute attribute) {
        return entity.getAttributeMap().getAttributeInstance(attribute) != null;
    }

    public static double getAttributeValue(EntityLivingBase entity, IAttribute attribute) {
        return hasAttribute(entity, attribute)
            ? entity.getEntityAttribute(attribute).getAttributeValue()
            : attribute.getDefaultValue();
    }

    public static boolean isSpectator(EntityLivingBase entity) {
        return entity instanceof EntityPlayer && ((EntityPlayer) entity).isSpectator();
    }

    public static void setAggressive(EntityLiving mob, boolean aggressive) {
        if (mob instanceof AbstractAlienEntity) {
            ((AbstractAlienEntity) mob).setAggressive(aggressive);
        }
    }

    public static boolean isAggressive(EntityLiving mob) {
        return mob instanceof AbstractAlienEntity && ((AbstractAlienEntity) mob).isAggressive();
    }

    public static void dismount(Entity entity) {
        boolean previous = FORCED_DISMOUNT.get();
        FORCED_DISMOUNT.set(true);
        try {
            entity.dismountRidingEntity();
        } finally {
            FORCED_DISMOUNT.set(previous);
        }
    }

    public static boolean isForcedDismount() {
        return FORCED_DISMOUNT.get();
    }

    public static <T extends Entity> boolean isCarrying(Entity entity, Class<T> passengerType) {
        for (Entity passenger : entity.getPassengers()) {
            if (passengerType.isInstance(passenger)) {
                return true;
            }
        }
        return false;
    }
}
