package mod.azure.ovomorphosis.ai.hive;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.Container;
import net.minecraft.world.SimpleContainer;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.AABB;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.List;

import mod.azure.ovomorphosis.ai.util.HiveMemory;
import mod.azure.ovomorphosis.entities.CargoCarrier;
import mod.azure.ovomorphosis.registry.BlockRegistry;
import mod.azure.ovomorphosis.util.ModTags;

public final class HiveStorage {

    private static final int SPACING = 2;

    private static final int NEARLY_FULL_SLOTS = 3;

    private static final int[] HEIGHTS = { 0, 1, -1 };

    private HiveStorage() {}

    public static void collect(ServerLevel level, Mob digger, BlockPos pos, BlockState state) {
        var valuable = !state.is(ModTags.WEAK_BLOCKS);

        for (var drop : Block.getDrops(state, level, pos, null, digger, ItemStack.EMPTY)) {
            var rest = digger instanceof CargoCarrier carrier ? insert(carrier.getCargo(), drop) : drop;

            if (valuable && !rest.isEmpty()) {
                Block.popResource(level, pos, rest);
            }
        }
    }

    public static boolean isNearlyFull(SimpleContainer cargo) {
        var free = 0;

        for (var slot = 0; slot < cargo.getContainerSize(); slot++) {
            if (cargo.getItem(slot).isEmpty() && ++free > NEARLY_FULL_SLOTS) {
                return false;
            }
        }

        return true;
    }

    public static boolean hasCache(ServerLevel level, HiveMemory hive) {
        var center = hive.getDomeCenter().orElse(null);
        return center == null || !level.isLoaded(center)
            || cacheCells(center).stream().anyMatch(cell -> isCache(level, cell));
    }

    public static @Nullable BlockPos findSpot(ServerLevel level, HiveMemory hive, SimpleContainer cargo) {
        var center = hive.getDomeCenter().orElse(null);

        if (center == null || !level.isLoaded(center)) {
            return null;
        }

        var cells = cacheCells(center);

        for (var cell : cells) {
            if (
                level.getBlockEntity(cell) instanceof Container cache && isCache(level, cell) && canTake(cache, cargo)
            ) {
                return cell;
            }
        }

        for (var cell : cells) {
            if (isCacheSite(level, cell)) {
                return cell;
            }
        }

        return null;
    }

    public static boolean store(ServerLevel level, BlockPos cell, SimpleContainer cargo) {
        if (!isCache(level, cell)) {
            if (!isCacheSite(level, cell)) {
                return false;
            }

            level.setBlockAndUpdate(cell, BlockRegistry.RESIN_CACHE.get().defaultBlockState());
        }

        if (!(level.getBlockEntity(cell) instanceof Container cache)) {
            return false;
        }

        for (var slot = 0; slot < cargo.getContainerSize(); slot++) {
            var stack = cargo.getItem(slot);

            if (!stack.isEmpty()) {
                cargo.setItem(slot, insert(cache, stack.copy()));
            }
        }

        cache.setChanged();
        return true;
    }

    public static ItemStack insert(Container container, ItemStack stack) {
        var rest = stack.copy();

        for (var slot = 0; slot < container.getContainerSize() && !rest.isEmpty(); slot++) {
            var held = container.getItem(slot);

            if (held.isEmpty() || !ItemStack.isSameItemSameComponents(held, rest)) {
                continue;
            }

            var moved = Math.min(rest.getCount(), held.getMaxStackSize() - held.getCount());

            if (moved > 0) {
                held.grow(moved);
                rest.shrink(moved);
            }
        }

        for (var slot = 0; slot < container.getContainerSize() && !rest.isEmpty(); slot++) {
            if (container.getItem(slot).isEmpty()) {
                container.setItem(slot, rest.split(rest.getMaxStackSize()));
            }
        }

        return rest;
    }

    private static boolean canTake(Container cache, SimpleContainer cargo) {
        for (var slot = 0; slot < cache.getContainerSize(); slot++) {
            var held = cache.getItem(slot);

            if (held.isEmpty()) {
                return true;
            }

            if (held.getCount() >= held.getMaxStackSize()) {
                continue;
            }

            for (var carried = 0; carried < cargo.getContainerSize(); carried++) {
                if (ItemStack.isSameItemSameComponents(held, cargo.getItem(carried))) {
                    return true;
                }
            }
        }

        return false;
    }

    private static boolean isCache(ServerLevel level, BlockPos cell) {
        return level.getBlockState(cell).is(BlockRegistry.RESIN_CACHE.get());
    }

    private static boolean isCacheSite(ServerLevel level, BlockPos cell) {
        var below = cell.below();
        return HiveTerrain.isOpen(level, cell)
            && level.getBlockState(below).isFaceSturdy(level, below, Direction.UP)
            && !isCache(level, below)
            && level.getEntitiesOfClass(LivingEntity.class, new AABB(cell)).isEmpty();
    }

    private static List<BlockPos> cacheCells(BlockPos center) {
        var cells = new ArrayList<BlockPos>();

        for (var height : HEIGHTS) {
            cells.add(center.offset(SPACING, height, SPACING));
            cells.add(center.offset(-SPACING, height, -SPACING));
            cells.add(center.offset(SPACING, height, -SPACING));
            cells.add(center.offset(-SPACING, height, SPACING));
        }

        return cells;
    }
}
