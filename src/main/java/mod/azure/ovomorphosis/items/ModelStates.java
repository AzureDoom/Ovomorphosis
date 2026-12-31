package mod.azure.ovomorphosis.items;

import net.minecraft.entity.EntityLivingBase;
import net.minecraft.item.IItemPropertyGetter;
import net.minecraft.item.Item;
import net.minecraft.item.ItemStack;
import net.minecraft.nbt.NBTTagCompound;
import net.minecraft.world.World;
import net.minecraftforge.fml.relauncher.Side;
import net.minecraftforge.fml.relauncher.SideOnly;

import javax.annotation.Nullable;

import mod.azure.ovomorphosis.CommonMod;
import mod.azure.ovomorphosis.util.ItemCompat;

final class ModelStates {

    static final String TAG = "CustomModelData";

    private ModelStates() {}

    static void addTo(Item item) {
        item.addPropertyOverride(CommonMod.modResource("model_data"), new IItemPropertyGetter() {

            @SideOnly(Side.CLIENT)
            @Override
            public float apply(ItemStack stack, @Nullable World world, @Nullable EntityLivingBase entity) {
                return get(stack);
            }
        });
    }

    static int get(ItemStack stack) {
        NBTTagCompound tag = stack.getTagCompound();
        return tag == null ? 0 : tag.getInteger(TAG);
    }

    static void set(ItemStack stack, int state) {
        if (state > 0) {
            ItemCompat.getOrCreateTag(stack).setInteger(TAG, state);
            return;
        }
        NBTTagCompound tag = stack.getTagCompound();
        if (tag != null) {
            tag.removeTag(TAG);
            clearIfEmpty(stack);
        }
    }

    static void clearIfEmpty(ItemStack stack) {
        NBTTagCompound tag = stack.getTagCompound();
        if (tag != null && tag.hasNoTags()) {
            stack.setTagCompound(null);
        }
    }
}
