package mod.azure.ovomorphosis.client;

import com.mojang.blaze3d.vertex.PoseStack;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.entity.EntityRenderer;
import net.minecraft.client.renderer.entity.EntityRendererProvider;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.resources.ResourceLocation;
import org.jetbrains.annotations.NotNull;

import mod.azure.ovomorphosis.CommonMod;
import mod.azure.ovomorphosis.entities.AcidEntity;
import mod.azure.ovomorphosis.util.AcidSplatter;

public class AcidEntityRender extends EntityRenderer<AcidEntity> {

    private static final ResourceLocation TEXTURE = CommonMod.modResource("textures/entity/acid_splatter.png");

    private static final int MINIMUM_BLOCK_LIGHT = 7;

    public AcidEntityRender(EntityRendererProvider.Context context) {
        super(context);
    }

    @Override
    public @NotNull ResourceLocation getTextureLocation(@NotNull AcidEntity acid) {
        return TEXTURE;
    }

    @Override
    public void render(
        @NotNull AcidEntity acid,
        float yaw,
        float partialTick,
        @NotNull PoseStack poseStack,
        @NotNull MultiBufferSource bufferSource,
        int packedLight
    ) {
        super.render(acid, yaw, partialTick, poseStack, bufferSource, packedLight);
        var splatter = acid.getSplatter();

        if (splatter == null) {
            return;
        }

        var consumer = bufferSource.getBuffer(RenderType.entityCutoutNoCull(TEXTURE));
        var pose = poseStack.last();
        var light = brighten(packedLight);
        splatter.emit(
            acid.getPosition(partialTick),
            partialTick,
            (corners, face, shade) -> {
                var u = (shade + 0.5F) / AcidSplatter.SHADES;

                for (var i = 0; i < 4; i++) {
                    consumer.vertex(pose.pose(), corners[i * 3], corners[i * 3 + 1], corners[i * 3 + 2])
                        .color(255, 255, 255, 255)
                        .uv(u, 0.5F)
                        .overlayCoords(OverlayTexture.NO_OVERLAY)
                        .uv2(light)
                        .normal(pose.normal(), face.getStepX(), face.getStepY(), face.getStepZ())
                        .endVertex();
                }
            }
        );
    }

    private static int brighten(int packedLight) {
        return packedLight & 0xFFFF0000 | Math.max(packedLight & 0xFFFF, MINIMUM_BLOCK_LIGHT << 4);
    }
}
