package mod.azure.ovomorphosis.compat.light;

import atomicstryker.dynamiclights.client.DynamicLights;
import atomicstryker.dynamiclights.client.IDynamicLightSource;
import net.minecraft.client.Minecraft;
import net.minecraft.entity.Entity;
import net.minecraft.world.World;
import net.minecraftforge.fml.common.eventhandler.SubscribeEvent;
import net.minecraftforge.fml.common.gameevent.TickEvent;

import java.util.HashMap;
import java.util.Iterator;
import java.util.Map;

public final class DynamicLightsAdapter {

    private static final int UPDATE_INTERVAL = 4;

    private final Map<Entity, Glow> active = new HashMap<>();

    private World world;

    private int ticks;

    @SubscribeEvent
    public void onClientTick(TickEvent.ClientTickEvent event) {
        if (event.phase != TickEvent.Phase.END || ++ticks % UPDATE_INTERVAL != 0) {
            return;
        }

        if (world != Minecraft.getMinecraft().world) {
            active.values().forEach(DynamicLights::removeLightSource);
            active.clear();
            world = Minecraft.getMinecraft().world;
        }

        for (Iterator<Glow> glows = active.values().iterator(); glows.hasNext();) {
            Glow glow = glows.next();
            if (glow.getLightLevel() <= 0) {
                DynamicLights.removeLightSource(glow);
                glows.remove();
            }
        }

        for (Entity entity : GlowSources.find()) {
            if (!active.containsKey(entity)) {
                Glow glow = new Glow(entity);
                active.put(entity, glow);
                DynamicLights.addLightSource(glow);
            }
        }
    }

    private static final class Glow implements IDynamicLightSource {

        private final Entity entity;

        private Glow(Entity entity) {
            this.entity = entity;
        }

        @Override
        public Entity getAttachmentEntity() {
            return entity;
        }

        @Override
        public int getLightLevel() {
            return GlowSources.lightOf(entity);
        }
    }
}
