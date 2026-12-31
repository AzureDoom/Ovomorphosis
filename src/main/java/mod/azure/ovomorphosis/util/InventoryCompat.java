package mod.azure.ovomorphosis.util;

import net.minecraft.inventory.IInventory;
import net.minecraft.item.ItemStack;
import net.minecraft.nbt.NBTTagCompound;
import net.minecraft.nbt.NBTTagList;

import java.util.ArrayList;
import java.util.List;

public final class InventoryCompat {

    private InventoryCompat() {}

    public static NBTTagList save(IInventory inventory) {
        NBTTagList list = new NBTTagList();
        for (int slot = 0; slot < inventory.getSizeInventory(); slot++) {
            ItemStack stack = inventory.getStackInSlot(slot);
            if (!stack.isEmpty()) {
                list.appendTag(stack.writeToNBT(new NBTTagCompound()));
            }
        }
        return list;
    }

    public static void load(IInventory inventory, NBTTagList list) {
        inventory.clear();
        int slots = Math.min(list.tagCount(), inventory.getSizeInventory());
        for (int slot = 0; slot < slots; slot++) {
            inventory.setInventorySlotContents(slot, new ItemStack(list.getCompoundTagAt(slot)));
        }
    }

    public static List<ItemStack> removeAll(IInventory inventory) {
        List<ItemStack> removed = new ArrayList<>();
        for (int slot = 0; slot < inventory.getSizeInventory(); slot++) {
            ItemStack stack = inventory.removeStackFromSlot(slot);
            if (!stack.isEmpty()) {
                removed.add(stack);
            }
        }
        return removed;
    }
}
