package mod.azure.ovomorphosis.client.runner;

import mod.azure.azurelib.hitbox.AzHitboxes;
import mod.azure.azurelib.render.entity.AzEntityRenderer;
import mod.azure.azurelib.render.entity.AzEntityRendererConfig;
import mod.azure.azurelib.render.lod.AzLodConfig;
import net.minecraft.client.renderer.entity.EntityRendererProvider;
import net.minecraft.resources.Identifier;
import net.minecraft.world.phys.AABB;
import org.jspecify.annotations.NonNull;

import mod.azure.ovomorphosis.CommonMod;
import mod.azure.ovomorphosis.client.XenoModelRenderer;
import mod.azure.ovomorphosis.client.layer.BloodLayer;
import mod.azure.ovomorphosis.client.layer.TextureGrowthOverlayLayer;
import mod.azure.ovomorphosis.entities.runner.RunnerEntity;

public class RunnerRenderer extends AzEntityRenderer<RunnerEntity> {

    private static final Identifier MODEL = CommonMod.modResource("geo/entity/runner.geo.json");

    private static final Identifier TEXTURE = CommonMod.modResource("textures/entity/runner.png");

    public RunnerRenderer(EntityRendererProvider.Context context) {
        super(
            AzEntityRendererConfig.<RunnerEntity>builder(MODEL, TEXTURE)
                .setRenderEntry(contextPipeline -> {
                    contextPipeline.animatable().updateAnimations();

                    return contextPipeline;
                })
                .setAnimatorProvider(RunnerAnimator::new)
                .setModelRenderer(XenoModelRenderer::new)
                .addRenderLayer(new TextureGrowthOverlayLayer<>())
                .addRenderLayer(new BloodLayer<>())
                .setDeathMaxRotation(0F)
                .setShadowRadius(0.75F)
                .withLodConfig(
                    AzLodConfig.builder()
                        .boneLod(128, 3)
                        .animLod(148, 2)
                        .build()
                )
                .build(),
            context
        );
    }

    @Override
    protected @NonNull AABB getBoundingBoxForCulling(@NonNull RunnerEntity entity, float partialTicks) {
        return AzHitboxes.getCullingBox(entity, super.getBoundingBoxForCulling(entity, partialTicks));
    }
}
