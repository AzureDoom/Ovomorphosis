package mod.azure.ovomorphosis.event;

import net.minecraft.entity.Entity;
import net.minecraft.entity.EntityLivingBase;
import net.minecraft.entity.item.EntityBoat;
import net.minecraft.entity.item.EntityMinecart;
import net.minecraft.entity.player.EntityPlayer;
import net.minecraftforge.event.entity.EntityMountEvent;
import net.minecraftforge.fml.common.eventhandler.SubscribeEvent;

import mod.azure.ovomorphosis.entities.AbstractAlienEntity;
import mod.azure.ovomorphosis.entities.facehugger.FacehuggerEntity;
import mod.azure.ovomorphosis.util.EntityCompat;

public final class MountEvents {

    private MountEvents() {}

    @SubscribeEvent
    public static void onMount(EntityMountEvent event) {
        Entity rider = event.getEntityMounting();
        Entity mount = event.getEntityBeingMounted();
        if (event.isMounting()) {
            if (
                rider instanceof AbstractAlienEntity && (mount instanceof EntityBoat || mount instanceof EntityMinecart)
            ) {
                event.setCanceled(true);
            }
            return;
        }

        if (rider.world.isRemote || EntityCompat.isForcedDismount() || !isAlive(rider) || !isAlive(mount)) {
            return;
        }
        boolean heldByAlien = rider instanceof EntityPlayer && rider.isSneaking()
            && mount instanceof AbstractAlienEntity;
        boolean clingingToHost = rider instanceof FacehuggerEntity && mount instanceof EntityLivingBase;
        if (heldByAlien || clingingToHost) {
            event.setCanceled(true);
        }
    }

    private static boolean isAlive(Entity entity) {
        return !entity.isDead
            && (!(entity instanceof EntityLivingBase) || ((EntityLivingBase) entity).getHealth() > 0.0F);
    }
}
