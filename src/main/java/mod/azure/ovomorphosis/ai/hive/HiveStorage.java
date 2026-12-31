package mod.azure.ovomorphosis.ai.hive;

import net.minecraft.block.Block;
import net.minecraft.block.state.IBlockState;
import net.minecraft.entity.EntityLiving;
import net.minecraft.entity.EntityLivingBase;
import net.minecraft.inventory.IInventory;
import net.minecraft.inventory.InventoryBasic;
import net.minecraft.item.ItemStack;
import net.minecraft.util.EnumFacing;
import net.minecraft.util.math.AxisAlignedBB;
import net.minecraft.util.math.BlockPos;
import net.minecraft.world.WorldServer;

import java.util.ArrayList;
import java.util.List;
import javax.annotation.Nullable;

import mod.azure.ovomorphosis.ai.util.HiveMemory;
import mod.azure.ovomorphosis.entities.CargoCarrier;
import mod.azure.ovomorphosis.registry.BlockRegistry;
import mod.azure.ovomorphosis.util.ModTags;

public final class HiveStorage {

    private static final int SPACING = 2;

    private static final int NEARLY_FULL_SLOTS = 3;

    private static final int[] HEIGHTS = { 0, 1, -1 };

    private HiveStorage() {}

    public static void collect(WorldServer level, EntityLiving digger, BlockPos pos, IBlockState state) {
        boolean valuable = !ModTags.WEAK_BLOCKS.contains(state);

        for (ItemStack drop : state.getBlock().getDrops(level, pos, state, 0)) {
            ItemStack rest = digger instanceof CargoCarrier ? insert(((CargoCarrier) digger).getCargo(), drop) : drop;

            if (valuable && !rest.isEmpty()) {
                Block.spawnAsEntity(level, pos, rest);
            }
        }
    }

    public static boolean isNearlyFull(InventoryBasic cargo) {
        int free = 0;

        for (int slot = 0; slot < cargo.getSizeInventory(); slot++) {
            if (cargo.getStackInSlot(slot).isEmpty() && ++free > NEARLY_FULL_SLOTS) {
                return false;
            }
        }

        return true;
    }

    public static boolean hasCache(WorldServer level, HiveMemory hive) {
        BlockPos center = hive.getDomeCenter().orElse(null);
        return center == null || !level.isBlockLoaded(center)
            || cacheCells(center).stream().anyMatch(cell -> isCache(level, cell));
    }

    public static @Nullable BlockPos findSpot(WorldServer level, HiveMemory hive, InventoryBasic cargo) {
        BlockPos center = hive.getDomeCenter().orElse(null);

        if (center == null || !level.isBlockLoaded(center)) {
            return null;
        }

        List<BlockPos> cells = cacheCells(center);

        for (BlockPos cell : cells) {
            if (
                level.getTileEntity(cell) instanceof IInventory && isCache(level, cell) && canTake(
                    ((IInventory) level.getTileEntity(cell)),
                    cargo
                )
            ) {
                return cell;
            }
        }

        for (BlockPos cell : cells) {
            if (isCacheSite(level, cell)) {
                return cell;
            }
        }

        return null;
    }

    public static boolean store(WorldServer level, BlockPos cell, InventoryBasic cargo) {
        if (!isCache(level, cell)) {
            if (!isCacheSite(level, cell)) {
                return false;
            }

            level.setBlockState(cell, BlockRegistry.RESIN_CACHE.getDefaultState());
        }

        if (!(level.getTileEntity(cell) instanceof IInventory)) {
            return false;
        }

        IInventory cache = (IInventory) level.getTileEntity(cell);

        for (int slot = 0; slot < cargo.getSizeInventory(); slot++) {
            ItemStack stack = cargo.getStackInSlot(slot);

            if (!stack.isEmpty()) {
                cargo.setInventorySlotContents(slot, insert(cache, stack.copy()));
            }
        }

        cache.markDirty();
        return true;
    }

    public static ItemStack insert(IInventory container, ItemStack stack) {
        ItemStack rest = stack.copy();

        for (int slot = 0; slot < container.getSizeInventory() && !rest.isEmpty(); slot++) {
            ItemStack held = container.getStackInSlot(slot);

            if (held.isEmpty() || !ItemStack.areItemStackTagsEqual(held, rest) && ItemStack.areItemsEqual(held, rest)) {
                continue;
            }

            int moved = Math.min(rest.getCount(), held.getMaxStackSize() - held.getCount());

            if (moved > 0) {
                held.grow(moved);
                rest.shrink(moved);
            }
        }

        for (int slot = 0; slot < container.getSizeInventory() && !rest.isEmpty(); slot++) {
            if (container.getStackInSlot(slot).isEmpty()) {
                container.setInventorySlotContents(slot, rest.splitStack(rest.getMaxStackSize()));
            }
        }

        return rest;
    }

    private static boolean canTake(IInventory cache, InventoryBasic cargo) {
        for (int slot = 0; slot < cache.getSizeInventory(); slot++) {
            ItemStack held = cache.getStackInSlot(slot);

            if (held.isEmpty()) {
                return true;
            }

            if (held.getCount() >= held.getMaxStackSize()) {
                continue;
            }

            for (int carried = 0; carried < cargo.getSizeInventory(); carried++) {
                if (
                    ItemStack.areItemStackTagsEqual(held, cargo.getStackInSlot(carried)) && ItemStack.areItemsEqual(
                        held,
                        cargo.getStackInSlot(carried)
                    )
                ) {
                    return true;
                }
            }
        }

        return false;
    }

    private static boolean isCache(WorldServer level, BlockPos cell) {
        return (level.getBlockState(cell).getBlock() == BlockRegistry.RESIN_CACHE);
    }

    private static boolean isCacheSite(WorldServer level, BlockPos cell) {
        BlockPos below = cell.down();
        return HiveTerrain.isOpen(level, cell)
            && level.getBlockState(below).isSideSolid(level, below, EnumFacing.UP)
            && !isCache(level, below)
            && level.getEntitiesWithinAABB(EntityLivingBase.class, new AxisAlignedBB(cell)).isEmpty();
    }

    private static List<BlockPos> cacheCells(BlockPos center) {
        ArrayList<BlockPos> cells = new ArrayList<BlockPos>();

        for (int height : HEIGHTS) {
            cells.add(center.add(SPACING, height, SPACING));
            cells.add(center.add(-SPACING, height, -SPACING));
            cells.add(center.add(SPACING, height, -SPACING));
            cells.add(center.add(-SPACING, height, SPACING));
        }

        return cells;
    }
}
