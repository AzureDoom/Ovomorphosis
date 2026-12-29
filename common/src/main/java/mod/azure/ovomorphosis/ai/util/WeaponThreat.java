package mod.azure.ovomorphosis.ai.util;

import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.NumericTag;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.item.CrossbowItem;
import net.minecraft.world.item.ItemStack;

import java.util.Locale;

import mod.azure.ovomorphosis.CommonMod;
import mod.azure.ovomorphosis.util.ModTags;

public final class WeaponThreat {

    private static final int UNKNOWN = -1;

    private WeaponThreat() {}

    public static boolean isHeavilyArmed(LivingEntity target) {
        if (isLoadedWeapon(target.getMainHandItem()) || isLoadedWeapon(target.getOffhandItem())) {
            return true;
        }

        return !target.getMainHandItem().isEmpty()
            && target.getAttributes().hasAttribute(Attributes.ATTACK_DAMAGE)
            && target.getAttributeValue(Attributes.ATTACK_DAMAGE) >= CommonMod.getConfig().heavyWeaponDamage;
    }

    public static boolean isGun(ItemStack stack) {
        return !stack.isEmpty() && !(stack.getItem() instanceof CrossbowItem)
            && (stack.is(ModTags.LOUD_WEAPONS) || stack.is(ModTags.SUPPRESSED_WEAPONS) || readAmmo(stack) != UNKNOWN);
    }

    public static boolean isSuppressed(ItemStack stack) {
        if (stack.is(ModTags.SUPPRESSED_WEAPONS)) {
            return true;
        }

        var tag = stack.getTag();
        return tag != null && mentionsSuppressor(tag);
    }

    private static boolean isLoadedWeapon(ItemStack stack) {
        if (stack.isEmpty()) {
            return false;
        }

        if (stack.getItem() instanceof CrossbowItem) {
            return CrossbowItem.isCharged(stack);
        }

        var ammo = readAmmo(stack);

        if (ammo != UNKNOWN) {
            return ammo > 0;
        }

        return stack.is(ModTags.HEAVY_WEAPONS)
            && (!stack.isDamageableItem() || stack.getDamageValue() < stack.getMaxDamage() - 1);
    }

    private static int readAmmo(ItemStack stack) {
        var tag = stack.getTag();
        return tag == null ? UNKNOWN : readAmmo(tag);
    }

    private static int readAmmo(CompoundTag tag) {
        var loaded = UNKNOWN;

        for (var key : tag.getAllKeys()) {
            if (isAmmoName(key) && tag.get(key) instanceof NumericTag count) {
                loaded = Math.max(loaded, count.getAsInt());
            }
        }

        return loaded;
    }

    private static boolean mentionsSuppressor(CompoundTag tag) {
        for (var key : tag.getAllKeys()) {
            var value = tag.get(key);

            if (value instanceof NumericTag count) {
                if (isSuppressorName(key) && count.getAsInt() > 0) {
                    return true;
                }
            } else if (value != null && isSuppressorName(value.toString())) {
                return true;
            }
        }

        return false;
    }

    private static boolean isSuppressorName(String name) {
        var lower = name.toLowerCase(Locale.ROOT);
        return lower.contains("silenc") || lower.contains("suppress");
    }

    private static boolean isAmmoName(String name) {
        var lower = name.toLowerCase(Locale.ROOT);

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
