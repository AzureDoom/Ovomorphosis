package mod.azure.ovomorphosis.client.event;

import net.minecraft.client.renderer.GlStateManager;
import net.minecraft.entity.EntityLivingBase;
import net.minecraftforge.client.event.RenderLivingEvent;
import net.minecraftforge.fml.common.eventhandler.EventPriority;
import net.minecraftforge.fml.common.eventhandler.SubscribeEvent;

import java.util.ArrayDeque;
import java.util.Deque;

import mod.azure.ovomorphosis.client.burst.BurstPose;

public final class BurstRenderEvents {

    private static final Deque<EntityLivingBase> POSED = new ArrayDeque<>();

    private BurstRenderEvents() {}

    @SubscribeEvent(priority = EventPriority.LOWEST)
    public static void beforeRender(RenderLivingEvent.Pre<?> event) {
        BurstPose pose = BurstPose.of(event.getEntity(), event.getPartialRenderTick());
        if (pose == null) {
            return;
        }
        POSED.push(event.getEntity());
        GlStateManager.pushMatrix();
        GlStateManager.translate(event.getX(), event.getY(), event.getZ());
        pose.apply();
        GlStateManager.translate(-event.getX(), -event.getY(), -event.getZ());
    }

    @SubscribeEvent(priority = EventPriority.HIGHEST)
    public static void afterRender(RenderLivingEvent.Post<?> event) {
        if (POSED.peek() == event.getEntity()) {
            POSED.pop();
            GlStateManager.popMatrix();
        }
    }
}
