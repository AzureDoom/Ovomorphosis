package mod.azure.ovomorphosis;

import net.minecraft.client.core.registries.ClientRegistries;
import net.minecraft.client.renderer.entity.EntityRendererProvider;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.Identifier;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.RegisterHudLayersEvent;
import net.neoforged.neoforge.registries.RegisterEvent;

import java.util.Objects;
import java.util.function.BiConsumer;

import mod.azure.ovomorphosis.client.AcidEntityRender;
import mod.azure.ovomorphosis.client.StruggleHud;
import mod.azure.ovomorphosis.client.chestbuster.ChestbusterRenderer;
import mod.azure.ovomorphosis.client.facehugger.FacehuggerRenderer;
import mod.azure.ovomorphosis.client.ovomorph.OvomorphRenderer;
import mod.azure.ovomorphosis.client.runner.RunnerRenderer;
import mod.azure.ovomorphosis.client.xenomorph.XenomorphRenderer;
import mod.azure.ovomorphosis.registry.EntityRegistry;

@EventBusSubscriber(modid = CommonMod.MOD_ID, value = Dist.CLIENT)
public class NeoForgeClientMod {

    @SubscribeEvent
    public static void registerRenderers(final RegisterEvent event) {
        event.register(ClientRegistries.ENTITY_RENDERER, registry -> {
            registerRenderer(registry::register, EntityRegistry.OVOMORPH.get(), OvomorphRenderer::new);
            registerRenderer(registry::register, EntityRegistry.FACEHUGGER.get(), FacehuggerRenderer::new);
            registerRenderer(registry::register, EntityRegistry.CHESTBURSTER.get(), ChestbusterRenderer::new);
            registerRenderer(registry::register, EntityRegistry.XENOMORPH.get(), XenomorphRenderer::new);
            registerRenderer(registry::register, EntityRegistry.RUNNER.get(), RunnerRenderer::new);
            registerRenderer(registry::register, EntityRegistry.ACID.get(), AcidEntityRender::new);
        });
    }

    @SubscribeEvent
    public static void registerHud(final RegisterHudLayersEvent event) {
        event.registerAboveAll(CommonMod.modResource("struggle"), StruggleHud::render);
    }

    private static <T extends Entity> void registerRenderer(
        BiConsumer<Identifier, EntityRendererProvider<?>> registry,
        EntityType<? extends T> type,
        EntityRendererProvider<T> provider
    ) {
        registry.accept(
            Objects.requireNonNull(BuiltInRegistries.ENTITY_TYPE.getKey(type)),
            provider
        );
    }
}
