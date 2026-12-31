package mod.azure.ovomorphosis.mixins.client;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.mojang.blaze3d.vertex.PoseStack;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.entity.EntityRenderDispatcher;
import net.minecraft.client.renderer.entity.EntityRenderer;
import net.minecraft.world.entity.Entity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

import mod.azure.ovomorphosis.client.burst.BurstPose;

@Mixin(EntityRenderDispatcher.class)
public class EntityRenderDispatcherMixin {

    @WrapOperation(
        method = "render",
        at = @At(
            value = "INVOKE",
            target = "Lnet/minecraft/client/renderer/entity/EntityRenderer;render(Lnet/minecraft/world/entity/Entity;FFLcom/mojang/blaze3d/vertex/PoseStack;Lnet/minecraft/client/renderer/MultiBufferSource;I)V"
        )
    )
    private void ovomorphosis$renderBursting(
        EntityRenderer<?> renderer,
        Entity entity,
        float yaw,
        float partialTick,
        PoseStack poseStack,
        MultiBufferSource bufferSource,
        int packedLight,
        Operation<Void> original
    ) {
        var pose = BurstPose.of(entity, partialTick);

        if (pose == null) {
            original.call(renderer, entity, yaw, partialTick, poseStack, bufferSource, packedLight);
            return;
        }

        poseStack.pushPose();
        pose.apply(poseStack);
        original.call(renderer, entity, yaw, partialTick, poseStack, bufferSource, packedLight);
        poseStack.popPose();
    }
}
