package mod.azure.ovomorphosis.mixins.client;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.math.Axis;
import net.minecraft.client.Minecraft;
import net.minecraft.client.player.AbstractClientPlayer;
import net.minecraft.client.renderer.ItemInHandRenderer;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.util.Mth;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.HumanoidArm;
import net.minecraft.world.item.ItemStack;
import org.spongepowered.asm.mixin.*;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

import mod.azure.ovomorphosis.items.InfectionScannerItem;
import mod.azure.ovomorphosis.items.MagmaSprayerItem;
import mod.azure.ovomorphosis.items.MotionTrackerItem;

@Mixin(ItemInHandRenderer.class)
public class HeldItemRendererMixin {

    @Mutable
    @Shadow
    @Final
    private Minecraft minecraft;

    @Shadow
    private float mainHandHeight;

    @Shadow
    private float offHandHeight;

    @Shadow
    private ItemStack mainHandItem;

    @Shadow
    private ItemStack offHandItem;

    @Inject(method = "tick", at = @At("TAIL"))
    private void ovomorphosis$cancelReequipAnimation(CallbackInfo ci) {
        var player = minecraft.player;
        if (player == null) {
            return;
        }

        var main = player.getMainHandItem();
        var off = player.getOffhandItem();

        if (ovomorphosis$shouldCancelReequip(mainHandItem, main)) {
            mainHandHeight = 1.0F;
            mainHandItem = main;
        }

        if (ovomorphosis$shouldCancelReequip(offHandItem, off)) {
            offHandHeight = 1.0F;
            offHandItem = off;
        }
    }

    @Inject(method = "renderArmWithItem", at = @At("HEAD"))
    private void ovomorphosis$preCrossbowOffset(
        AbstractClientPlayer player,
        float partialTicks,
        float pitch,
        InteractionHand hand,
        float swingProgress,
        ItemStack stack,
        float equippedProgress,
        PoseStack poseStack,
        MultiBufferSource buffer,
        int combinedLight,
        CallbackInfo ci
    ) {
        if (!(stack.getItem() instanceof MotionTrackerItem))
            return;

        var isMainHand = hand == InteractionHand.MAIN_HAND;
        var arm = isMainHand ? player.getMainArm() : player.getMainArm().getOpposite();
        var i = arm == HumanoidArm.RIGHT ? 1F : -1F;

        poseStack.translate(i * -0.5F, -0.2F, -0.3F);
        poseStack.mulPose(Axis.YP.rotationDegrees(i * 10.0F));
    }

    @Inject(
        method = "renderArmWithItem",
        at = @At(
            value = "INVOKE",
            target = "Lcom/mojang/blaze3d/vertex/PoseStack;pushPose()V",
            shift = At.Shift.AFTER,
            ordinal = 0
        )
    )
    private void ovomorphosis$scannerAimOffset(
        AbstractClientPlayer player,
        float partialTicks,
        float pitch,
        InteractionHand hand,
        float swingProgress,
        ItemStack stack,
        float equippedProgress,
        PoseStack poseStack,
        MultiBufferSource buffer,
        int combinedLight,
        CallbackInfo ci
    ) {
        if (
            !(stack.getItem() instanceof InfectionScannerItem)
                || !player.isUsingItem()
                || player.getUsedItemHand() != hand
                || player.getUseItemRemainingTicks() <= 0
        )
            return;

        var arm = hand == InteractionHand.MAIN_HAND ? player.getMainArm() : player.getMainArm().getOpposite();
        var i = arm == HumanoidArm.RIGHT ? 1F : -1F;
        var elapsed = stack.getUseDuration(player) - (player.getUseItemRemainingTicks() - partialTicks + 1.0F);
        var charge = Mth.clamp(elapsed / 20.0F, 0.0F, 1.0F);
        var shake = charge > 0.1F ? Mth.sin((elapsed - 0.1F) * 1.3F) * (charge - 0.1F) * 0.004F : 0.0F;

        poseStack.translate(i * -0.5F, -0.2F + shake, -0.3F + charge * 0.04F);
        poseStack.mulPose(Axis.YP.rotationDegrees(i * 10.0F));
    }

    @Unique
    private static boolean ovomorphosis$shouldCancelReequip(ItemStack renderedStack, ItemStack currentStack) {
        return ItemStack.isSameItem(renderedStack, currentStack)
            && ovomorphosis$hasNoReequipAnimation(currentStack);
    }

    @Unique
    private static boolean ovomorphosis$hasNoReequipAnimation(ItemStack stack) {
        return stack.getItem() instanceof MotionTrackerItem
            || stack.getItem() instanceof InfectionScannerItem
            || stack.getItem() instanceof MagmaSprayerItem;
    }
}
