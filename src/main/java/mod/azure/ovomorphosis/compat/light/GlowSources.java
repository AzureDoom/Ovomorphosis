package mod.azure.ovomorphosis.compat.light;

import net.minecraft.client.Minecraft;
import net.minecraft.entity.Entity;
import net.minecraft.entity.player.EntityPlayer;
import net.minecraft.world.World;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

import mod.azure.ovomorphosis.entities.AbstractAlienEntity;
import mod.azure.ovomorphosis.items.MagmaSprayerItem;

final class GlowSources {

    static final int SPRAYER_LIGHT = 14;

    static final int BURNING_LIGHT = 12;

    private static final double RANGE = 64.0D;

    private GlowSources() {}

    static List<Entity> find() {
        World world = Minecraft.getMinecraft().world;
        Entity viewer = Minecraft.getMinecraft().getRenderViewEntity();
        if (world == null || viewer == null) {
            return Collections.emptyList();
        }
        List<Entity> found = new ArrayList<>();
        for (Entity entity : world.loadedEntityList) {
            if (lightOf(entity) > 0 && entity.getDistanceSq(viewer) <= RANGE * RANGE) {
                found.add(entity);
            }
        }
        return found;
    }

    static int lightOf(Entity entity) {
        if (entity.isDead) {
            return 0;
        }
        if (entity instanceof EntityPlayer) {
            EntityPlayer player = (EntityPlayer) entity;
            return player.isHandActive() && player.getActiveItemStack().getItem() instanceof MagmaSprayerItem
                ? SPRAYER_LIGHT
                : 0;
        }
        return entity instanceof AbstractAlienEntity && entity.isBurning() ? BURNING_LIGHT : 0;
    }
}
