package mod.azure.ovomorphosis.ai.util;

import net.minecraft.entity.EntityLivingBase;
import net.minecraft.entity.SharedMonsterAttributes;
import net.minecraft.item.ItemStack;
import net.minecraft.nbt.NBTBase;
import net.minecraft.nbt.NBTPrimitive;
import net.minecraft.nbt.NBTTagCompound;

import java.util.Locale;

import mod.azure.ovomorphosis.CommonMod;
import mod.azure.ovomorphosis.compat.gun.GunCompat;
import mod.azure.ovomorphosis.util.EntityCompat;
import mod.azure.ovomorphosis.util.ModTags;

public final class WeaponThreat {

    private static final int UNKNOWN = -1;

    private WeaponThreat() {}

    public static boolean isHeavilyArmed(EntityLivingBase target) {
        if (isLoadedWeapon(target.getHeldItemMainhand()) || isLoadedWeapon(target.getHeldItemOffhand())) {
            return true;
        }

        return !target.getHeldItemMainhand().isEmpty()
            && EntityCompat.hasAttribute(target, SharedMonsterAttributes.ATTACK_DAMAGE)
            && EntityCompat.getAttributeValue(target, SharedMonsterAttributes.ATTACK_DAMAGE) >= CommonMod
                .getConfig().heavyWeaponDamage;
    }

    public static boolean isGun(ItemStack stack) {
        return !stack.isEmpty()
            && (ModTags.LOUD_WEAPONS.contains(stack) || ModTags.SUPPRESSED_WEAPONS.contains(stack) || readAmmo(
                stack
            ) != UNKNOWN || GunCompat.isGun(stack));
    }

    public static boolean isSuppressed(ItemStack stack) {
        if (ModTags.SUPPRESSED_WEAPONS.contains(stack)) {
            return true;
        }

        if (GunCompat.isSuppressed(stack)) {
            return true;
        }
        NBTTagCompound tag = stack.getTagCompound();
        return tag != null && mentionsSuppressor(tag);
    }

    private static boolean isLoadedWeapon(ItemStack stack) {
        if (stack.isEmpty()) {
            return false;
        }

        int ammo = readAmmo(stack);

        if (ammo != UNKNOWN) {
            return ammo > 0;
        }

        return ModTags.HEAVY_WEAPONS.contains(stack)
            && (!stack.isItemStackDamageable() || stack.getItemDamage() < stack.getMaxDamage() - 1);
    }

    private static int readAmmo(ItemStack stack) {
        NBTTagCompound tag = stack.getTagCompound();
        return tag == null ? UNKNOWN : readAmmo(tag);
    }

    private static int readAmmo(NBTTagCompound tag) {
        int loaded = UNKNOWN;

        for (String key : tag.getKeySet()) {
            if (isAmmoName(key) && tag.getTag(key) instanceof NBTPrimitive) {
                NBTPrimitive count = (NBTPrimitive) tag.getTag(key);
                loaded = Math.max(loaded, count.getInt());
            }
        }

        return loaded;
    }

    private static boolean mentionsSuppressor(NBTTagCompound tag) {
        for (String key : tag.getKeySet()) {
            NBTBase value = tag.getTag(key);

            if (value instanceof NBTPrimitive) {
                NBTPrimitive count = (NBTPrimitive) value;
                if (isSuppressorName(key) && count.getInt() > 0) {
                    return true;
                }
            } else if (value != null && isSuppressorName(value.toString())) {
                return true;
            }
        }

        return false;
    }

    private static boolean isSuppressorName(String name) {
        String lower = name.toLowerCase(Locale.ROOT);
        return lower.contains("silenc") || lower.contains("suppress");
    }

    private static boolean isAmmoName(String name) {
        String lower = name.toLowerCase(Locale.ROOT);

        if (
            lower.contains("max") || lower.contains("capacity") || lower.contains("reserve") || lower.contains("type")
                || lower.contains("dummy")
        ) {
            return false;
        }

        return lower.contains("ammo") || lower.contains("shots") || lower.contains("rounds")
            || lower.contains("bullets") || lower.contains("magazine") || lower.contains("bulletinbarrel");
    }
}
