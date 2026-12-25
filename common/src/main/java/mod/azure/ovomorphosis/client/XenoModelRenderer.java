package mod.azure.ovomorphosis.client;

import com.mojang.blaze3d.vertex.PoseStack;
import mod.azure.azurelib.common.render.AzLayerRenderer;
import mod.azure.azurelib.common.render.AzRendererPipeline;
import mod.azure.azurelib.common.render.entity.AzEntityModelRenderer;
import mod.azure.azurelib.common.render.entity.AzEntityRendererPipeline;
import net.minecraft.world.entity.LivingEntity;
import org.joml.Quaternionf;

import java.util.UUID;

import mod.azure.ovomorphosis.client.pose.SurfaceModelSpace;
import mod.azure.ovomorphosis.entities.AbstractAlienEntity;

@SuppressWarnings("unused")
public class XenoModelRenderer<T extends LivingEntity> extends AzEntityModelRenderer<T> {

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
        if (animatable instanceof AbstractAlienEntity alien && !alien.isPassenger()) {
            var orientation = alien.getSurfaceOrientation();

            if (orientation.isActive(alien.isClinging())) {
                poseStack.translate(0.0F, SurfaceModelSpace.PIVOT_HEIGHT, 0.0F);
                poseStack.mulPose(orientation.interpolate(partialTick, new Quaternionf()));
                poseStack.translate(0.0F, -SurfaceModelSpace.PIVOT_HEIGHT, 0.0F);
                super.applyRotations(animatable, poseStack, ageInTicks, 0.0F, partialTick, nativeScale);
                return;
            }
        }

        super.applyRotations(animatable, poseStack, ageInTicks, rotationYaw, partialTick, nativeScale);
    }
}
