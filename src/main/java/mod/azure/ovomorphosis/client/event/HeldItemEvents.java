package mod.azure.ovomorphosis.client.event;

import mod.azure.azurelib.util.math.Mth;
import net.minecraft.client.Minecraft;
import net.minecraft.client.entity.AbstractClientPlayer;
import net.minecraft.client.model.ModelBiped;
import net.minecraft.client.renderer.GlStateManager;
import net.minecraft.entity.EntityLivingBase;
import net.minecraft.entity.player.EntityPlayer;
import net.minecraft.item.ItemStack;
import net.minecraft.util.EnumHand;
import net.minecraft.util.EnumHandSide;
import net.minecraftforge.client.event.RenderLivingEvent;
import net.minecraftforge.client.event.RenderSpecificHandEvent;
import net.minecraftforge.fml.common.eventhandler.EventPriority;
import net.minecraftforge.fml.common.eventhandler.SubscribeEvent;

import mod.azure.ovomorphosis.items.InfectionScannerItem;
import mod.azure.ovomorphosis.items.MagmaSprayerItem;
import mod.azure.ovomorphosis.items.MotionTrackerItem;

public final class HeldItemEvents {

    private HeldItemEvents() {}

    @SubscribeEvent(priority = EventPriority.LOW)
    public static void onRenderHand(RenderSpecificHandEvent event) {
        Minecraft minecraft = Minecraft.getMinecraft();
        AbstractClientPlayer player = minecraft.player;
        ItemStack stack = event.getItemStack();
        boolean tracker = stack.getItem() instanceof MotionTrackerItem;
        if (player == null || !tracker && !isScanning(player, event.getHand(), stack)) {
            return;
        }

        EnumHandSide arm = event.getHand() == EnumHand.MAIN_HAND
            ? player.getPrimaryHand()
            : player.getPrimaryHand().opposite();
        float side = arm == EnumHandSide.RIGHT ? 1.0F : -1.0F;
        float lift = 0.0F;
        float push = 0.0F;
        if (!tracker) {
            float elapsed = stack.getMaxItemUseDuration() - (player.getItemInUseCount() - event.getPartialTicks()
                + 1.0F);
            float charge = Mth.clamp(elapsed / 20.0F, 0.0F, 1.0F);
            lift = charge > 0.1F ? Mth.sin((elapsed - 0.1F) * 1.3F) * (charge - 0.1F) * 0.004F : 0.0F;
            push = charge * 0.04F;
        }

        event.setCanceled(true);
        GlStateManager.pushMatrix();
        GlStateManager.translate(side * -0.5F, -0.2F + lift, -0.3F + push);
        GlStateManager.rotate(side * 10.0F, 0.0F, 1.0F, 0.0F);
        minecraft.getItemRenderer()
            .renderItemInFirstPerson(
                player,
                event.getPartialTicks(),
                event.getInterpolatedPitch(),
                event.getHand(),
                event.getSwingProgress(),
                stack,
                event.getEquipProgress()
            );
        GlStateManager.popMatrix();
    }

    @SubscribeEvent
    public static void beforeRender(RenderLivingEvent.Pre<?> event) {
        EntityLivingBase entity = event.getEntity();
        if (!(entity instanceof EntityPlayer) || !(event.getRenderer().getMainModel() instanceof ModelBiped)) {
            return;
        }

        EntityPlayer player = (EntityPlayer) entity;
        ModelBiped model = (ModelBiped) event.getRenderer().getMainModel();
        boolean rightHanded = player.getPrimaryHand() == EnumHandSide.RIGHT;
        if (isAimed(player, EnumHand.MAIN_HAND)) {
            aim(model, rightHanded);
        }
        if (isAimed(player, EnumHand.OFF_HAND)) {
            aim(model, !rightHanded);
        }
    }

    private static void aim(ModelBiped model, boolean rightArm) {
        if (rightArm) {
            model.rightArmPose = ModelBiped.ArmPose.BOW_AND_ARROW;
        } else {
            model.leftArmPose = ModelBiped.ArmPose.BOW_AND_ARROW;
        }
    }

    private static boolean isAimed(EntityPlayer player, EnumHand hand) {
        ItemStack stack = player.getHeldItem(hand);
        return stack.getItem() instanceof MotionTrackerItem || stack.getItem() instanceof MagmaSprayerItem
            || isScanning(player, hand, stack);
    }

    private static boolean isScanning(EntityPlayer player, EnumHand hand, ItemStack stack) {
        return stack.getItem() instanceof InfectionScannerItem && player.isHandActive()
            && player.getActiveHand() == hand
            && player.getItemInUseCount() > 0;
    }
}
