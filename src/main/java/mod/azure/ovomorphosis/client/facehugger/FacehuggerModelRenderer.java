package mod.azure.ovomorphosis.client.facehugger;

import mod.azure.azurelib.render.AzLayerRenderer;
import mod.azure.azurelib.render.entity.AzEntityRendererPipeline;
import mod.azure.azurelib.render.vertex.PoseStack;
import mod.azure.azurelib.util.math.Mth;
import mod.azure.azurelib.util.math.Vector3f;
import net.minecraft.entity.EntityLivingBase;

import java.util.UUID;

import mod.azure.ovomorphosis.client.XenoModelRenderer;
import mod.azure.ovomorphosis.entities.facehugger.FacehuggerEntity;
import mod.azure.ovomorphosis.util.EntityIds;
import mod.azure.ovomorphosis.util.ModTags;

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
        if (!animatable.isRiding()) {
            super.applyRotations(animatable, poseStack, ageInTicks, rotationYaw, partialTick, nativeScale);
            return;
        }
        if (!(animatable.getRidingEntity() instanceof EntityLivingBase)) {
            return;
        }

        EntityLivingBase host = (EntityLivingBase) animatable.getRidingEntity();
        EntityHeadData data = EntityHeadData.get(host);
        if (data == null) {
            poseStack.translate(0.0F, HUG_OFFSET_Y, HUG_OFFSET_Z);
            return;
        }
        applyFaceRotations(animatable, poseStack, partialTick, host, data);
    }

    private static float fitToHead(EntityLivingBase host, EntityHeadData data) {
        EntityHeadData adult = host.isChild() ? EntityHeadData.get(EntityIds.of(host)) : null;
        return adult == null ? 1.0F : (float) (data.size().y / adult.size().y);
    }

    public static HeadWrap.Placement findPlacement(FacehuggerEntity facehugger) {
        if (
            !facehugger.isAttachedToHost() || !facehugger.isHuggingBigAnimal()
                || !(facehugger.getRidingEntity() instanceof EntityLivingBase)
        ) {
            return null;
        }

        EntityLivingBase host = (EntityLivingBase) facehugger.getRidingEntity();

        EntityHeadData data = EntityHeadData.get(host);
        return data == null ? null : data.wrap().map(wrap -> wrap.place(data)).orElse(null);
    }

    private void applyFaceRotations(
        FacehuggerEntity facehugger,
        PoseStack poseStack,
        float partialTick,
        EntityLivingBase host,
        EntityHeadData data
    ) {
        float bodyYaw = Mth.rotLerp(partialTick, host.prevRenderYawOffset, host.renderYawOffset);
        boolean staticHead = ModTags.STATIC_HEAD_HOSTS.contains(host);
        float headYaw = staticHead
            ? 0.0F
            : Mth.rotLerp(partialTick, host.prevRotationYawHead, host.rotationYawHead) - bodyYaw;
        float headPitch = staticHead ? 0.0F : Mth.lerp(partialTick, host.prevRotationPitch, host.rotationPitch);

        poseStack.mulPose(Vector3f.YN.rotationDegrees(bodyYaw));
        poseStack.mulPose(Vector3f.YN.rotationDegrees(headYaw));

        HeadWrap.Placement placement = findPlacement(facehugger);

        if (placement != null) {
            HeadWrap wrap = data.wrap().get();
            poseStack.mulPose(Vector3f.XP.rotationDegrees(wrap.followPitch() ? headPitch : 0.0F));
            poseStack.translate(placement.tiltX() / 16.0F, placement.tiltY() / 16.0F, placement.tiltZ() / 16.0F);
            poseStack.mulPose(Vector3f.XP.rotationDegrees(wrap.pitch()));
            poseStack.translate(placement.offsetX() / 16.0F, placement.offsetY() / 16.0F, placement.offsetZ() / 16.0F);
            return;
        }

        poseStack.mulPose(Vector3f.XP.rotationDegrees(headPitch));

        EntityHeadData.OffsetResult offsets = data.resolveOffsets(facehugger);
        float fit = fitToHead(host, data);
        poseStack.translate(0, offsets.vertical() + HUG_OFFSET_Y * fit, offsets.face() + HUG_OFFSET_Z * fit);
        poseStack.scale(fit, fit, fit);
    }
}
