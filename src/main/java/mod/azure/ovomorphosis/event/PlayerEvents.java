package mod.azure.ovomorphosis.event;

import net.minecraft.entity.Entity;
import net.minecraft.entity.passive.EntityVillager;
import net.minecraft.entity.player.EntityPlayer;
import net.minecraft.entity.player.EntityPlayerMP;
import net.minecraft.item.ItemStack;
import net.minecraft.util.EnumActionResult;
import net.minecraft.util.EnumHand;
import net.minecraftforge.event.entity.player.AttackEntityEvent;
import net.minecraftforge.event.entity.player.PlayerInteractEvent;
import net.minecraftforge.fml.common.eventhandler.Event;
import net.minecraftforge.fml.common.eventhandler.EventPriority;
import net.minecraftforge.fml.common.eventhandler.SubscribeEvent;
import net.minecraftforge.fml.common.gameevent.PlayerEvent;
import net.minecraftforge.fml.common.gameevent.TickEvent;

import mod.azure.ovomorphosis.compat.light.HeldLights;
import mod.azure.ovomorphosis.entities.facehugger.FacehuggerEntity;
import mod.azure.ovomorphosis.items.InfectionScannerItem;
import mod.azure.ovomorphosis.items.MagmaSprayerItem;
import mod.azure.ovomorphosis.network.OvomorphosisNetwork;
import mod.azure.ovomorphosis.util.EntityCompat;

public final class PlayerEvents {

    private PlayerEvents() {}

    @SubscribeEvent
    public static void onLogin(PlayerEvent.PlayerLoggedInEvent event) {
        if (event.player instanceof EntityPlayerMP) {
            OvomorphosisNetwork.sendHeadData((EntityPlayerMP) event.player);
        }
    }

    @SubscribeEvent
    public static void onTick(TickEvent.PlayerTickEvent event) {
        if (event.phase != TickEvent.Phase.END || event.player.world.isRemote) {
            return;
        }
        HeldLights.tick(event.player);
    }

    @SubscribeEvent
    public static void onAttack(AttackEntityEvent event) {
        if (isFacehugged(event.getEntityPlayer())) {
            event.getEntityPlayer().resetActiveHand();
        }
    }

    @SubscribeEvent(priority = EventPriority.HIGH)
    public static void onInteract(PlayerInteractEvent.EntityInteract event) {
        denyEntityUse(event, event.getTarget());
    }

    @SubscribeEvent(priority = EventPriority.HIGH)
    public static void onInteractAt(PlayerInteractEvent.EntityInteractSpecific event) {
        denyEntityUse(event, event.getTarget());
    }

    private static void denyEntityUse(PlayerInteractEvent event, Entity target) {
        EntityPlayer player = event.getEntityPlayer();
        if (isFacehugged(player)) {
            cancel(event, EnumActionResult.FAIL);
            return;
        }
        if (hasScannerPriority(player)) {
            cancel(event, EnumActionResult.PASS);
            return;
        }
        if (
            target instanceof EntityVillager
                && player.getHeldItem(event.getHand()).getItem() instanceof MagmaSprayerItem
        ) {
            cancel(event, EnumActionResult.PASS);
        }
    }

    @SubscribeEvent(priority = EventPriority.HIGH)
    public static void onBlockUse(PlayerInteractEvent.RightClickBlock event) {
        if (isFacehugged(event.getEntityPlayer())) {
            return;
        }
        if (hasScannerPriority(event.getEntityPlayer())) {
            event.setUseBlock(Event.Result.DENY);
        }
    }

    private static void cancel(PlayerInteractEvent event, EnumActionResult result) {
        event.setCanceled(true);
        if (event instanceof PlayerInteractEvent.EntityInteract) {
            ((PlayerInteractEvent.EntityInteract) event).setCancellationResult(result);
        } else {
            ((PlayerInteractEvent.EntityInteractSpecific) event).setCancellationResult(result);
        }
    }

    private static boolean isFacehugged(EntityPlayer player) {
        return player.isBeingRidden() && EntityCompat.isCarrying(player, FacehuggerEntity.class);
    }

    private static boolean hasScannerPriority(EntityPlayer player) {
        ItemStack main = player.getHeldItem(EnumHand.MAIN_HAND);
        return main.getItem() instanceof InfectionScannerItem
            || main.isEmpty() && player.getHeldItem(EnumHand.OFF_HAND).getItem() instanceof InfectionScannerItem;
    }
}
