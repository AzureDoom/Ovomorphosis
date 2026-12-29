package mod.azure.ovomorphosis;

import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.fabric.api.blockrenderlayer.v1.BlockRenderLayerMap;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking;
import net.fabricmc.fabric.api.client.rendering.v1.EntityRendererRegistry;
import net.fabricmc.fabric.api.client.rendering.v1.HudRenderCallback;
import net.minecraft.client.renderer.RenderType;

import mod.azure.ovomorphosis.client.AcidEntityRender;
import mod.azure.ovomorphosis.client.ScannerEmissiveModel;
import mod.azure.ovomorphosis.client.StruggleHud;
import mod.azure.ovomorphosis.client.chestbuster.ChestbusterRenderer;
import mod.azure.ovomorphosis.client.facehugger.FacehuggerRenderer;
import mod.azure.ovomorphosis.client.ovomorph.OvomorphRenderer;
import mod.azure.ovomorphosis.client.runner.RunnerRenderer;
import mod.azure.ovomorphosis.client.xenomorph.XenomorphRenderer;
import mod.azure.ovomorphosis.network.EggmorphProgressPacket;
import mod.azure.ovomorphosis.network.HeadDataSyncPacket;
import mod.azure.ovomorphosis.registry.BlockRegistry;
import mod.azure.ovomorphosis.registry.EntityRegistry;

public class FabricLibClientMod implements ClientModInitializer {

    @Override
    public void onInitializeClient() {
        ScannerEmissiveModel.register();
        BlockRenderLayerMap.INSTANCE.putBlock(BlockRegistry.RESIN_WEB.get(), RenderType.cutout());
        BlockRenderLayerMap.INSTANCE.putBlock(BlockRegistry.RESIN_WEB_CROSS.get(), RenderType.translucent());
        BlockRenderLayerMap.INSTANCE.putBlock(BlockRegistry.SHED_HUSK.get(), RenderType.translucent());
        EntityRendererRegistry.register(EntityRegistry.OVOMORPH.get(), OvomorphRenderer::new);
        EntityRendererRegistry.register(EntityRegistry.FACEHUGGER.get(), FacehuggerRenderer::new);
        EntityRendererRegistry.register(EntityRegistry.CHESTBURSTER.get(), ChestbusterRenderer::new);
        EntityRendererRegistry.register(EntityRegistry.XENOMORPH.get(), XenomorphRenderer::new);
        EntityRendererRegistry.register(EntityRegistry.RUNNER.get(), RunnerRenderer::new);
        EntityRendererRegistry.register(EntityRegistry.ACID.get(), AcidEntityRender::new);
        HudRenderCallback.EVENT.register((graphics, delta) -> StruggleHud.render(graphics));
        ClientPlayNetworking.registerGlobalReceiver(
            EggmorphProgressPacket.ID,
            (client, handler, buf, responseSender) -> {
                EggmorphProgressPacket packet = new EggmorphProgressPacket(buf);
                client.execute(packet::handle);
            }
        );
        ClientPlayNetworking.registerGlobalReceiver(
            HeadDataSyncPacket.ID,
            (client, handler, buf, responseSender) -> {
                var packet = new HeadDataSyncPacket(buf);
                client.execute(packet::handle);
            }
        );
    }
}
