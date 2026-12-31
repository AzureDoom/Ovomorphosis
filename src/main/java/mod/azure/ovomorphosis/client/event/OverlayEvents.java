package mod.azure.ovomorphosis.client.event;

import net.minecraft.client.renderer.GlStateManager;
import net.minecraftforge.client.event.RenderGameOverlayEvent;
import net.minecraftforge.fml.common.eventhandler.SubscribeEvent;

import mod.azure.ovomorphosis.client.StruggleHud;

public final class OverlayEvents {

    private OverlayEvents() {}

    @SubscribeEvent
    public static void onOverlay(RenderGameOverlayEvent.Post event) {
        if (event.getType() != RenderGameOverlayEvent.ElementType.ALL) {
            return;
        }
        StruggleHud.render(event.getResolution());
        GlStateManager.color(1.0F, 1.0F, 1.0F, 1.0F);
    }
}
