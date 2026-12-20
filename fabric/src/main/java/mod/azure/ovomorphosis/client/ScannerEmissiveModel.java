package mod.azure.ovomorphosis.client;

import net.fabricmc.fabric.api.client.model.loading.v1.ModelLoadingPlugin;
import net.fabricmc.fabric.api.renderer.v1.RendererAccess;
import net.fabricmc.fabric.api.renderer.v1.model.ForwardingBakedModel;
import net.fabricmc.fabric.api.renderer.v1.render.RenderContext;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.texture.TextureAtlasSprite;
import net.minecraft.client.resources.model.BakedModel;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.RandomSource;
import net.minecraft.world.inventory.InventoryMenu;
import net.minecraft.world.item.ItemStack;

import java.util.List;
import java.util.Set;
import java.util.function.Supplier;

import mod.azure.ovomorphosis.CommonMod;

public class ScannerEmissiveModel extends ForwardingBakedModel {

    private static final Set<ResourceLocation> MODELS = Set.of(
        CommonMod.modResource("item/infection_scanner_dormant"),
        CommonMod.modResource("item/infection_scanner_symptomatic"),
        CommonMod.modResource("item/infection_scanner_critical"),
        CommonMod.modResource("item/infection_scanner_scanning")
    );

    private static final List<ResourceLocation> EMISSIVE_SPRITES = List.of(
        CommonMod.modResource("item/redstone_led_lit"),
        CommonMod.modResource("item/redstone_led_lit_red"),
        CommonMod.modResource("item/redstone_led_lit_redder"),
        CommonMod.modResource("item/scanner_eyes")
    );

    public ScannerEmissiveModel(BakedModel wrapped) {
        this.wrapped = wrapped;
    }

    public static void register() {
        ModelLoadingPlugin.register(
            pluginContext -> pluginContext.modifyModelAfterBake().register((model, context) -> {
                var id = context.resourceId();
                if (id == null || !MODELS.contains(id) || RendererAccess.INSTANCE.getRenderer() == null) {
                    return model;
                }
                return new ScannerEmissiveModel(model);
            })
        );
    }

    @Override
    public boolean isVanillaAdapter() {
        return false;
    }

    @Override
    public void emitItemQuads(ItemStack stack, Supplier<RandomSource> randomSupplier, RenderContext context) {
        var renderer = RendererAccess.INSTANCE.getRenderer();
        if (renderer == null) {
            super.emitItemQuads(stack, randomSupplier, context);
            return;
        }

        var atlas = Minecraft.getInstance().getTextureAtlas(InventoryMenu.BLOCK_ATLAS);
        var sprites = EMISSIVE_SPRITES.stream().map(atlas).toList();

        context.pushTransform(quad -> {
            var u = (quad.u(0) + quad.u(1) + quad.u(2) + quad.u(3)) * 0.25F;
            var v = (quad.v(0) + quad.v(1) + quad.v(2) + quad.v(3)) * 0.25F;

            for (TextureAtlasSprite sprite : sprites) {
                if (u >= sprite.getU0() && u <= sprite.getU1() && v >= sprite.getV0() && v <= sprite.getV1()) {
                    quad.material(renderer.materialFinder().copyFrom(quad.material()).emissive(true).find());
                    break;
                }
            }
            return true;
        });
        super.emitItemQuads(stack, randomSupplier, context);
        context.popTransform();
    }
}
