package mod.azure.ovomorphosis.client.facehugger;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.math.Axis;
import mod.azure.azurelib.common.render.AzLayerRenderer;
import mod.azure.azurelib.common.render.entity.AzEntityRendererPipeline;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.LivingEntity;

import java.util.UUID;

import mod.azure.ovomorphosis.client.XenoModelRenderer;
import mod.azure.ovomorphosis.entities.facehugger.FacehuggerEntity;
import mod.azure.ovomorphosis.util.ModTags;

/**
 * Credit to Boston for this code
 */
public class FacehuggerModelRenderer extends XenoModelRenderer<FacehuggerEntity> {

    private static final float HUG_OFFSET_Y = -11.0F / 16.0F;

    private static final float HUG_OFFSET_Z = 0.6F / 16.0F;

    public FacehuggerModelRenderer(
        AzEntityRendererPipeline<FacehuggerEntity> entityRendererPipeline,
        AzLayerRenderer<UUID, FacehuggerEntity> layerRenderer
    ) {
        super(entityRendererPipeline, layerRenderer);
    }

    @Override
    protected void applyRotations(
        FacehuggerEntity animatable,
        PoseStack poseStack,
        float ageInTicks,
        float rotationYaw,
        float partialTick,
        float nativeScale
    ) {
        if (!animatable.isPassenger()) {
            super.applyRotations(animatable, poseStack, ageInTicks, rotationYaw, partialTick, nativeScale);
            return;
        }
        if (!(animatable.getVehicle() instanceof LivingEntity host)) {
            return;
        }
        var data = EntityHeadData.get(host);
        if (data == null) {
            poseStack.translate(0.0F, HUG_OFFSET_Y, HUG_OFFSET_Z);
            return;
        }
        applyFaceRotations(animatable, poseStack, partialTick, host, data);
    }

    private static float fitToHead(LivingEntity host, EntityHeadData data) {
        var adult = host.isBaby() ? EntityHeadData.get(host.getType()) : null;
        return adult == null ? 1.0F : (float) (data.size().y / adult.size().y);
    }

    public static HeadWrap.Placement findPlacement(FacehuggerEntity facehugger) {
        if (
            !facehugger.isAttachedToHost() || !facehugger.isHuggingBigAnimal()
                || !(facehugger.getVehicle() instanceof LivingEntity host)
        ) {
            return null;
        }

        var data = EntityHeadData.get(host);
        return data == null ? null : data.wrap().map(wrap -> wrap.place(data)).orElse(null);
    }

    private void applyFaceRotations(
        FacehuggerEntity facehugger,
        PoseStack poseStack,
        float partialTick,
        LivingEntity host,
        EntityHeadData data
    ) {
        var bodyYaw = Mth.rotLerp(partialTick, host.yBodyRotO, host.yBodyRot);
        var staticHead = host.getType().is(ModTags.STATIC_HEAD_HOSTS);
        var headYaw = staticHead ? 0.0F : Mth.rotLerp(partialTick, host.yHeadRotO, host.yHeadRot) - bodyYaw;
        var headPitch = staticHead ? 0.0F : Mth.lerp(partialTick, host.xRotO, host.getXRot());

        poseStack.mulPose(Axis.YN.rotationDegrees(bodyYaw));
        poseStack.mulPose(Axis.YN.rotationDegrees(headYaw));

        var placement = findPlacement(facehugger);

        if (placement != null) {
            var wrap = data.wrap().orElseThrow();
            poseStack.mulPose(Axis.XP.rotationDegrees(wrap.followPitch() ? headPitch : 0.0F));
            poseStack.translate(placement.tiltX() / 16.0F, placement.tiltY() / 16.0F, placement.tiltZ() / 16.0F);
            poseStack.mulPose(Axis.XP.rotationDegrees(wrap.pitch()));
            poseStack.translate(placement.offsetX() / 16.0F, placement.offsetY() / 16.0F, placement.offsetZ() / 16.0F);
            return;
        }

        poseStack.mulPose(Axis.XP.rotationDegrees(headPitch));

        var offsets = data.resolveOffsets(facehugger);
        var fit = fitToHead(host, data);
        poseStack.translate(0, offsets.vertical() + HUG_OFFSET_Y * fit, offsets.face() + HUG_OFFSET_Z * fit);
        poseStack.scale(fit, fit, fit);
    }
}
