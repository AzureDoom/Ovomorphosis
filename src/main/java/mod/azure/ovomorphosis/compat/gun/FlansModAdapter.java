package mod.azure.ovomorphosis.compat.gun;

import net.minecraft.entity.player.EntityPlayer;
import net.minecraft.item.ItemStack;
import net.minecraft.nbt.NBTTagCompound;
import net.minecraft.nbt.NBTTagList;
import net.minecraft.util.EnumHand;
import net.minecraft.world.WorldServer;
import net.minecraftforge.common.util.Constants;
import net.minecraftforge.event.entity.EntityJoinWorldEvent;
import net.minecraftforge.fml.common.eventhandler.SubscribeEvent;
import net.minecraftforge.fml.common.gameevent.PlayerEvent;
import net.minecraftforge.fml.common.gameevent.TickEvent;

import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

import mod.azure.ovomorphosis.ai.util.GunfireAlarm;

public final class FlansModAdapter implements GunAdapter {

    private static final String AMMO_TAG = "ammo";

    private static final int UNKNOWN = -1;

    private final Class<?> gun = Reflection.find("com.flansmod.common.guns.ItemGun");

    private final Class<?> gunType = Reflection.find("com.flansmod.common.guns.GunType");

    private final Method getType = Reflection.method(gun, "GetType");

    private final Method getBarrel = Reflection.method(gunType, "getBarrel", ItemStack.class);

    private final Field silencer = Reflection.field(
        Reflection.find("com.flansmod.common.guns.AttachmentType"),
        "silencer"
    );

    private final Map<UUID, Magazine[]> magazines = new HashMap<>();

    @Override
    public boolean isGun(ItemStack stack) {
        return gun.isInstance(stack.getItem());
    }

    @Override
    public boolean isSuppressed(ItemStack stack) {
        Object type = Reflection.call(getType, stack.getItem());
        Object barrel = type == null ? null : Reflection.call(getBarrel, type, stack);
        return barrel != null && Boolean.TRUE.equals(Reflection.get(silencer, barrel));
    }

    @SubscribeEvent
    public void onPlayerTick(TickEvent.PlayerTickEvent event) {
        if (event.phase != TickEvent.Phase.END || !(event.player.world instanceof WorldServer)) {
            return;
        }

        EntityPlayer player = event.player;
        Magazine[] held = magazines.get(player.getUniqueID());
        for (EnumHand hand : EnumHand.values()) {
            ItemStack stack = player.getHeldItem(hand);
            if (!isGun(stack)) {
                if (held != null) {
                    held[hand.ordinal()] = null;
                }
                continue;
            }

            if (held == null) {
                held = new Magazine[EnumHand.values().length];
                magazines.put(player.getUniqueID(), held);
            }

            Magazine previous = held[hand.ordinal()];
            Magazine current = Magazine.read(stack, player.inventory.currentItem);
            held[hand.ordinal()] = current;
            if (previous != null && previous.wasFiredInto(current)) {
                GunfireAlarm.report((WorldServer) player.world, player, stack);
            }
        }
    }

    @SubscribeEvent
    public void onPlayerLoggedOut(PlayerEvent.PlayerLoggedOutEvent event) {
        magazines.remove(event.player.getUniqueID());
    }

    @SubscribeEvent
    public void onPlayerJoinWorld(EntityJoinWorldEvent event) {
        if (event.getEntity() instanceof EntityPlayer && !event.getWorld().isRemote) {
            magazines.remove(event.getEntity().getUniqueID());
        }
    }

    private static final class Magazine {

        private final Object item;

        private final int slot;

        private final int spentRounds;

        private final int stacks;

        private Magazine(Object item, int slot, int spentRounds, int stacks) {
            this.item = item;
            this.slot = slot;
            this.spentRounds = spentRounds;
            this.stacks = stacks;
        }

        private static Magazine read(ItemStack stack, int slot) {
            NBTTagCompound tag = stack.getTagCompound();
            if (tag == null || !tag.hasKey(AMMO_TAG, Constants.NBT.TAG_LIST)) {
                return new Magazine(stack.getItem(), slot, UNKNOWN, 0);
            }
            NBTTagList ammo = tag.getTagList(AMMO_TAG, Constants.NBT.TAG_COMPOUND);
            int spent = 0;
            int stacks = 0;
            for (int i = 0; i < ammo.tagCount(); i++) {
                ItemStack rounds = new ItemStack(ammo.getCompoundTagAt(i));
                if (!rounds.isEmpty()) {
                    spent += rounds.getItemDamage();
                    stacks++;
                }
            }
            return new Magazine(stack.getItem(), slot, spent, stacks);
        }

        private boolean wasFiredInto(Magazine current) {
            return item == current.item && slot == current.slot && stacks == current.stacks && spentRounds != UNKNOWN
                && current.spentRounds > spentRounds;
        }
    }
}
