package mod.azure.ovomorphosis.registry;

import net.minecraft.creativetab.CreativeTabs;
import net.minecraft.item.ItemStack;

import mod.azure.ovomorphosis.CommonMod;

public final class OvomorphosisTab extends CreativeTabs {

    public static final OvomorphosisTab INSTANCE = new OvomorphosisTab();

    private OvomorphosisTab() {
        super(CommonMod.MOD_ID);
    }

    @Override
    public ItemStack getTabIconItem() {
        return new ItemStack(ItemRegistry.XENOMORPH_SPAWN_EGG);
    }
}
