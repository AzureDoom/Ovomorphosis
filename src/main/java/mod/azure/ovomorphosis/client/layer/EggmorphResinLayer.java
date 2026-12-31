package mod.azure.ovomorphosis.client.layer;

import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.GlStateManager;
import net.minecraft.client.renderer.entity.Render;
import net.minecraft.client.renderer.entity.RenderLivingBase;
import net.minecraft.client.renderer.entity.RenderManager;
import net.minecraft.client.renderer.entity.layers.LayerRenderer;
import net.minecraft.entity.EntityLivingBase;
import net.minecraft.util.ResourceLocation;

import java.util.Collections;
import java.util.IdentityHashMap;
import java.util.Set;

import mod.azure.ovomorphosis.CommonMod;

public class EggmorphResinLayer implements LayerRenderer<EntityLivingBase> {

    private static final ResourceLocation RESIN_TEXTURE = CommonMod.modResource("textures/block/resin_web_6.png");

    private final RenderLivingBase<?> renderer;

    public EggmorphResinLayer(RenderLivingBase<?> renderer) {
        this.renderer = renderer;
    }

    public static void addToAllRenderers() {
        RenderManager manager = Minecraft.getMinecraft().getRenderManager();
        Set<RenderLivingBase<?>> seen = Collections.newSetFromMap(new IdentityHashMap<>());
        for (Render<?> renderer : manager.entityRenderMap.values()) {
            addTo(renderer, seen);
        }
        for (Render<?> renderer : manager.getSkinMap().values()) {
            addTo(renderer, seen);
        }
    }

    private static void addTo(Render<?> renderer, Set<RenderLivingBase<?>> seen) {
        if (renderer instanceof RenderLivingBase && seen.add((RenderLivingBase<?>) renderer)) {
            ((RenderLivingBase<?>) renderer).addLayer(new EggmorphResinLayer((RenderLivingBase<?>) renderer));
        }
    }

    @Override
    public void doRenderLayer(
        EntityLivingBase entity,
        float limbSwing,
        float limbSwingAmount,
        float partialTicks,
        float ageInTicks,
        float netHeadYaw,
        float headPitch,
        float scale
    ) {
        if (!EggmorphRenderState.isEggmorphing(entity.getEntityId())) {
            return;
        }

        float progress = EggmorphRenderState.get(entity.getEntityId());
        if (progress <= 0.0F) {
            return;
        }

        renderer.bindTexture(RESIN_TEXTURE);
        GlStateManager.enableBlend();
        GlStateManager.tryBlendFuncSeparate(
            GlStateManager.SourceFactor.SRC_ALPHA,
            GlStateManager.DestFactor.ONE_MINUS_SRC_ALPHA,
            GlStateManager.SourceFactor.ONE,
            GlStateManager.DestFactor.ZERO
        );
        GlStateManager.enablePolygonOffset();
        GlStateManager.doPolygonOffset(-1.0F, -1.0F);
        GlStateManager.color(1.0F, 1.0F, 1.0F, 0.05F + progress * 0.80F);
        renderer.getMainModel()
            .render(entity, limbSwing, limbSwingAmount, ageInTicks, netHeadYaw, headPitch, scale);
        GlStateManager.color(1.0F, 1.0F, 1.0F, 1.0F);
        GlStateManager.doPolygonOffset(0.0F, 0.0F);
        GlStateManager.disablePolygonOffset();
        GlStateManager.disableBlend();
    }

    @Override
    public boolean shouldCombineTextures() {
        return false;
    }
}
