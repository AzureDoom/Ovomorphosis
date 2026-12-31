package mod.azure.ovomorphosis.util;

import net.minecraft.item.ItemStack;
import net.minecraft.nbt.NBTTagCompound;
import net.minecraft.util.text.ITextComponent;
import net.minecraft.util.text.TextFormatting;

public final class ItemCompat {

    private ItemCompat() {}

    public static NBTTagCompound getOrCreateTag(ItemStack stack) {
        NBTTagCompound tag = stack.getTagCompound();
        if (tag == null) {
            tag = new NBTTagCompound();
            stack.setTagCompound(tag);
        }
        return tag;
    }

    public static ITextComponent styled(ITextComponent component, TextFormatting color) {
        component.getStyle().setColor(color);
        return component;
    }
}
