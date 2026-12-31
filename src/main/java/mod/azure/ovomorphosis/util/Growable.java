package mod.azure.ovomorphosis.util;

import net.minecraft.entity.Entity;
import net.minecraft.entity.EntityLivingBase;
import net.minecraft.potion.PotionEffect;
import net.minecraft.world.World;

import static java.lang.Math.min;

public interface Growable {

    float getGrowth();

    void setGrowth(float growth);

    float getMaxGrowth();

    default void grow(Entity entity, float amount) {
        setGrowth(min(getGrowth() + amount, getMaxGrowth()));
        if (getGrowth() >= getMaxGrowth())
            growUp(entity);
    }

    EntityLivingBase growInto();

    default void growUp(Entity entity) {
        World world = entity.world;
        if (!world.isRemote) {
            EntityLivingBase newEntity = growInto();
            if (newEntity == null)
                return;
            newEntity.setPosition(entity.posX, entity.posY, entity.posZ);
            world.spawnEntity(newEntity);
            if (entity.hasCustomName())
                newEntity.setCustomNameTag(entity.getCustomNameTag());
            if (entity instanceof EntityLivingBase) {
                EntityLivingBase livingEntity = (EntityLivingBase) entity;
                for (PotionEffect effect : livingEntity.getActivePotionEffects()) {
                    newEntity.addPotionEffect(new PotionEffect(effect));
                }
            }
            entity.setDead();
        }
    }
}
