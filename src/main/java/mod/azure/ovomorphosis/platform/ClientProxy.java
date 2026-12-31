package mod.azure.ovomorphosis.platform;

import net.minecraft.client.Minecraft;
import net.minecraft.entity.Entity;
import net.minecraftforge.common.MinecraftForge;
import net.minecraftforge.fml.client.registry.RenderingRegistry;
import net.minecraftforge.fml.common.network.simpleimpl.MessageContext;

import javax.annotation.Nullable;

import mod.azure.ovomorphosis.client.AcidEntityRender;
import mod.azure.ovomorphosis.client.chestbuster.ChestbusterRenderer;
import mod.azure.ovomorphosis.client.event.BurstRenderEvents;
import mod.azure.ovomorphosis.client.event.FacehuggerInputEvents;
import mod.azure.ovomorphosis.client.event.HeldItemEvents;
import mod.azure.ovomorphosis.client.event.ModelEvents;
import mod.azure.ovomorphosis.client.event.OverlayEvents;
import mod.azure.ovomorphosis.client.facehugger.FacehuggerRenderer;
import mod.azure.ovomorphosis.client.layer.EggmorphResinLayer;
import mod.azure.ovomorphosis.client.ovomorph.OvomorphRenderer;
import mod.azure.ovomorphosis.client.runner.RunnerRenderer;
import mod.azure.ovomorphosis.client.xenomorph.XenomorphRenderer;
import mod.azure.ovomorphosis.compat.light.LightCompat;
import mod.azure.ovomorphosis.entities.AcidEntity;
import mod.azure.ovomorphosis.entities.chestburster.ChestbursterEntity;
import mod.azure.ovomorphosis.entities.facehugger.FacehuggerEntity;
import mod.azure.ovomorphosis.entities.ovomorph.OvomorphEntity;
import mod.azure.ovomorphosis.entities.runner.RunnerEntity;
import mod.azure.ovomorphosis.entities.xenomorph.XenomorphEntity;

public class ClientProxy extends CommonProxy {

    @Override
    public void preInit() {
        MinecraftForge.EVENT_BUS.register(ModelEvents.class);
        MinecraftForge.EVENT_BUS.register(BurstRenderEvents.class);
        MinecraftForge.EVENT_BUS.register(FacehuggerInputEvents.class);
        MinecraftForge.EVENT_BUS.register(HeldItemEvents.class);
        MinecraftForge.EVENT_BUS.register(OverlayEvents.class);

        RenderingRegistry.registerEntityRenderingHandler(OvomorphEntity.class, OvomorphRenderer::new);
        RenderingRegistry.registerEntityRenderingHandler(FacehuggerEntity.class, FacehuggerRenderer::new);
        RenderingRegistry.registerEntityRenderingHandler(ChestbursterEntity.class, ChestbusterRenderer::new);
        RenderingRegistry.registerEntityRenderingHandler(XenomorphEntity.class, XenomorphRenderer::new);
        RenderingRegistry.registerEntityRenderingHandler(RunnerEntity.class, RunnerRenderer::new);
        RenderingRegistry.registerEntityRenderingHandler(AcidEntity.class, AcidEntityRender::new);
    }

    @Override
    public void init() {
        FacehuggerInputEvents.replaceMouseHelper();
    }

    @Override
    public void postInit() {
        EggmorphResinLayer.addToAllRenderers();
        LightCompat.initialize();
    }

    @Override
    public void runOnClient(MessageContext context, Runnable task) {
        Minecraft.getMinecraft().addScheduledTask(task);
    }

    @Nullable
    @Override
    public Entity getClientEntity(int entityId) {
        Minecraft minecraft = Minecraft.getMinecraft();
        return minecraft.world == null ? null : minecraft.world.getEntityByID(entityId);
    }
}
