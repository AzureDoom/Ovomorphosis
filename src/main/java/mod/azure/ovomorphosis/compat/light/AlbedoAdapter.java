package mod.azure.ovomorphosis.compat.light;

import elucent.albedo.event.GatherLightsEvent;
import elucent.albedo.lighting.Light;
import net.minecraft.entity.Entity;
import net.minecraft.entity.player.EntityPlayer;
import net.minecraft.util.math.Vec3d;
import net.minecraftforge.fml.common.eventhandler.SubscribeEvent;

public final class AlbedoAdapter {

    private static final double MUZZLE_DISTANCE = 1.5D;

    @SubscribeEvent
    public void onGatherLights(GatherLightsEvent event) {
        for (Entity entity : GlowSources.find()) {
            Vec3d look = entity instanceof EntityPlayer ? entity.getLookVec().scale(MUZZLE_DISTANCE) : Vec3d.ZERO;
            event.add(
                Light.builder()
                    .pos(
                        entity.posX + look.x,
                        entity.posY + entity.height * 0.6D + look.y,
                        entity.posZ + look.z
                    )
                    .color(1.0F, 0.5F, 0.15F)
                    .radius(GlowSources.lightOf(entity) * 0.75F)
                    .build()
            );
        }
    }
}
