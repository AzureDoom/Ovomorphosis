package mod.azure.ovomorphosis;

import mod.azure.azurelib.fabric.platform.FabricAzureLibNetwork;
import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking;
import net.fabricmc.fabric.api.client.rendering.v1.hud.HudElementRegistry;
import net.minecraft.client.core.registries.BuiltInClientRegistries;
import net.minecraft.client.renderer.entity.EntityRendererProvider;
import net.minecraft.core.Registry;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;

import java.util.Objects;

import mod.azure.ovomorphosis.client.AcidEntityRender;
import mod.azure.ovomorphosis.client.StruggleHud;
import mod.azure.ovomorphosis.client.chestbuster.ChestbusterRenderer;
import mod.azure.ovomorphosis.client.facehugger.FacehuggerRenderer;
import mod.azure.ovomorphosis.client.ovomorph.OvomorphRenderer;
import mod.azure.ovomorphosis.client.runner.RunnerRenderer;
import mod.azure.ovomorphosis.client.xenomorph.XenomorphRenderer;
import mod.azure.ovomorphosis.network.EggmorphProgressPacket;
import mod.azure.ovomorphosis.network.HeadDataSyncPacket;
import mod.azure.ovomorphosis.registry.EntityRegistry;

public class FabricLibClientMod implements ClientModInitializer {

    @Override
    public void onInitializeClient() {
        registerRenderer(EntityRegistry.OVOMORPH.get(), OvomorphRenderer::new);
        registerRenderer(EntityRegistry.FACEHUGGER.get(), FacehuggerRenderer::new);
        registerRenderer(EntityRegistry.CHESTBURSTER.get(), ChestbusterRenderer::new);
        registerRenderer(EntityRegistry.XENOMORPH.get(), XenomorphRenderer::new);
        registerRenderer(EntityRegistry.RUNNER.get(), RunnerRenderer::new);
        registerRenderer(EntityRegistry.ACID.get(), AcidEntityRender::new);
        HudElementRegistry.addLast(CommonMod.modResource("struggle"), StruggleHud::render);

        FabricAzureLibNetwork.registerPacket(
            EggmorphProgressPacket.TYPE,
            EggmorphProgressPacket.CODEC
        );

        ClientPlayNetworking.registerGlobalReceiver(
            HeadDataSyncPacket.TYPE,
            (packet, _) -> packet.handle()
        );
    }

    private static <T extends Entity> void registerRenderer(
        EntityType<? extends T> type,
        EntityRendererProvider<T> provider
    ) {
        Registry.register(
            BuiltInClientRegistries.ENTITY_RENDERER,
            Objects.requireNonNull(BuiltInRegistries.ENTITY_TYPE.getKey(type)),
            provider
        );
    }
}
