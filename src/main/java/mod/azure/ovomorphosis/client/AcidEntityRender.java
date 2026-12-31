package mod.azure.ovomorphosis.client;

import net.minecraft.client.renderer.BufferBuilder;
import net.minecraft.client.renderer.GlStateManager;
import net.minecraft.client.renderer.OpenGlHelper;
import net.minecraft.client.renderer.Tessellator;
import net.minecraft.client.renderer.entity.Render;
import net.minecraft.client.renderer.entity.RenderManager;
import net.minecraft.client.renderer.vertex.DefaultVertexFormats;
import net.minecraft.util.EnumFacing;
import net.minecraft.util.ResourceLocation;
import org.lwjgl.opengl.GL11;

import mod.azure.ovomorphosis.CommonMod;
import mod.azure.ovomorphosis.entities.AcidEntity;
import mod.azure.ovomorphosis.util.AcidSplatter;
import mod.azure.ovomorphosis.util.VecCompat;

public class AcidEntityRender extends Render<AcidEntity> {

    private static final ResourceLocation TEXTURE = CommonMod.modResource("textures/entity/acid_splatter.png");

    private static final int MINIMUM_BLOCK_LIGHT = 7;

    public AcidEntityRender(RenderManager manager) {
        super(manager);
    }

    @Override
    protected ResourceLocation getEntityTexture(AcidEntity acid) {
        return TEXTURE;
    }

    @Override
    public void doRender(AcidEntity acid, double x, double y, double z, float yaw, float partialTick) {
        AcidSplatter splatter = acid.getSplatter();

        if (splatter == null) {
            return;
        }

        int packedLight = acid.getBrightnessForRender();
        int sky = packedLight >> 16 & 0xFFFF;
        int block = Math.max(packedLight & 0xFFFF, MINIMUM_BLOCK_LIGHT << 4);

        GlStateManager.pushMatrix();
        GlStateManager.translate(x, y, z);
        GlStateManager.disableLighting();
        GlStateManager.disableCull();
        GlStateManager.enableRescaleNormal();
        bindTexture(TEXTURE);

        Tessellator tessellator = Tessellator.getInstance();
        BufferBuilder buffer = tessellator.getBuffer();
        buffer.begin(GL11.GL_QUADS, DefaultVertexFormats.BLOCK);
        splatter.emit(VecCompat.position(acid, partialTick), partialTick, (corners, face, shade) -> {
            float u = (shade + 0.5F) / AcidSplatter.SHADES;
            float brightness = brightnessOf(face);

            for (int i = 0; i < 4; i++) {
                buffer.pos(corners[i * 3], corners[i * 3 + 1], corners[i * 3 + 2])
                    .color(brightness, brightness, brightness, 1.0F)
                    .tex(u, 0.5D)
                    .lightmap(sky, block)
                    .endVertex();
            }
        });
        tessellator.draw();

        OpenGlHelper.setLightmapTextureCoords(OpenGlHelper.lightmapTexUnit, packedLight & 0xFFFF, sky);
        GlStateManager.disableRescaleNormal();
        GlStateManager.enableCull();
        GlStateManager.enableLighting();
        GlStateManager.popMatrix();
    }

    private static float brightnessOf(EnumFacing face) {
        switch (face.getAxis()) {
            case Y:
                return face == EnumFacing.UP ? 1.0F : 0.5F;
            case Z:
                return 0.8F;
            default:
                return 0.6F;
        }
    }
}
