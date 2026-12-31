package mod.azure.ovomorphosis.mixins.client;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.mojang.blaze3d.vertex.PoseStack;
import net.minecraft.client.renderer.SubmitNodeCollector;
import net.minecraft.client.renderer.entity.EntityRenderDispatcher;
import net.minecraft.client.renderer.entity.EntityRenderer;
import net.minecraft.client.renderer.entity.state.EntityRenderState;
import net.minecraft.client.renderer.state.level.CameraRenderState;
import net.minecraft.world.entity.Entity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

import mod.azure.ovomorphosis.client.burst.BurstPose;
import mod.azure.ovomorphosis.client.burst.BurstPoseAccess;

@Mixin(EntityRenderDispatcher.class)
public class EntityRenderDispatcherMixin {

    @Inject(method = "extractEntity", at = @At("RETURN"))
    private void ovomorphosis$extractBurst(
        Entity entity,
        float partialTick,
        CallbackInfoReturnable<EntityRenderState> cir
    ) {
        ((BurstPoseAccess) cir.getReturnValue()).ovomorphosis$setBurstPose(BurstPose.of(entity, partialTick));
    }

    @WrapOperation(
        method = "submit",
        at = @At(
            value = "INVOKE",
            target = "Lnet/minecraft/client/renderer/entity/EntityRenderer;submit(Lnet/minecraft/client/renderer/entity/state/EntityRenderState;Lcom/mojang/blaze3d/vertex/PoseStack;Lnet/minecraft/client/renderer/SubmitNodeCollector;Lnet/minecraft/client/renderer/state/level/CameraRenderState;)V"
        )
    )
    private void ovomorphosis$submitBursting(
        EntityRenderer<?, ?> renderer,
        EntityRenderState state,
        PoseStack poseStack,
        SubmitNodeCollector collector,
        CameraRenderState cameraState,
        Operation<Void> original
    ) {
        var pose = ((BurstPoseAccess) state).ovomorphosis$getBurstPose();

        if (pose == null) {
            original.call(renderer, state, poseStack, collector, cameraState);
            return;
        }

        poseStack.pushPose();
        pose.apply(poseStack);
        original.call(renderer, state, poseStack, collector, cameraState);
        poseStack.popPose();
    }
}
