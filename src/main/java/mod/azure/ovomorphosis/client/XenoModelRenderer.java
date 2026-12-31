package mod.azure.ovomorphosis.client;

import mod.azure.azurelib.render.AzLayerRenderer;
import mod.azure.azurelib.render.AzRendererPipeline;
import mod.azure.azurelib.render.entity.AzEntityModelRenderer;
import mod.azure.azurelib.render.entity.AzEntityRendererPipeline;
import mod.azure.azurelib.render.vertex.PoseStack;
import net.minecraft.entity.EntityLivingBase;

import java.util.UUID;

import mod.azure.ovomorphosis.client.pose.SurfaceModelSpace;
import mod.azure.ovomorphosis.entities.AbstractAlienEntity;
import mod.azure.ovomorphosis.entities.SurfaceOrientation;
import mod.azure.ovomorphosis.util.Rotation3f;

@SuppressWarnings("unused")
public class XenoModelRenderer<T extends EntityLivingBase> extends AzEntityModelRenderer<T> {

    public XenoModelRenderer(
        AzRendererPipeline<UUID, T> entityRendererPipeline,
        AzLayerRenderer<UUID, T> layerRenderer
    ) {
        super((AzEntityRendererPipeline<T>) entityRendererPipeline, layerRenderer);
    }

    public XenoModelRenderer(
        AzEntityRendererPipeline<T> entityRendererPipeline,
        AzLayerRenderer<UUID, T> layerRenderer
    ) {
        super(entityRendererPipeline, layerRenderer);
    }

    @Override
    protected void applyRotations(
        T animatable,
        PoseStack poseStack,
        float ageInTicks,
        float rotationYaw,
        float partialTick,
        float nativeScale
    ) {
        if (animatable instanceof AbstractAlienEntity && !((AbstractAlienEntity) animatable).isRiding()) {
            AbstractAlienEntity alien = (AbstractAlienEntity) animatable;
            SurfaceOrientation orientation = alien.getSurfaceOrientation();

            if (orientation.isActive(alien.isClinging())) {
                poseStack.translate(0.0F, SurfaceModelSpace.PIVOT_HEIGHT, 0.0F);
                poseStack.mulPose(orientation.interpolate(partialTick, new Rotation3f()).toQuaternion());
                poseStack.translate(0.0F, -SurfaceModelSpace.PIVOT_HEIGHT, 0.0F);
                super.applyRotations(animatable, poseStack, ageInTicks, 0.0F, partialTick, nativeScale);
                return;
            }
        }

        super.applyRotations(animatable, poseStack, ageInTicks, rotationYaw, partialTick, nativeScale);
    }
}
