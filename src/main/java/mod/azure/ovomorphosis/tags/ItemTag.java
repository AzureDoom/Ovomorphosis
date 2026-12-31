package mod.azure.ovomorphosis.tags;

import net.minecraft.item.ItemStack;

public final class ItemTag extends RegistryTag {

    public ItemTag(String name) {
        super(TagKind.ITEMS, name);
    }

    public boolean contains(ItemStack stack) {
        return !stack.isEmpty() && matches(stack.getItem().getRegistryName(), stack.getMetadata());
    }
}
