package mod.azure.ovomorphosis.ai.hive;

import net.minecraft.block.material.Material;
import net.minecraft.block.state.IBlockState;
import net.minecraft.util.math.BlockPos;
import net.minecraft.world.WorldServer;

import mod.azure.ovomorphosis.compat.block.ProtectedBlocks;
import mod.azure.ovomorphosis.util.BlockCompat;
import mod.azure.ovomorphosis.util.ModTags;
import mod.azure.ovomorphosis.util.WorldCompat;

public final class HiveTerrain {

    private static final int FLOOR_MARGIN = 6;

    private static final int GROUND_REACH = 3;

    private static final int CAVE_REACH = 12;

    private static final double MIN_GROUNDED = 0.7D;

    private HiveTerrain() {}

    public static boolean isDiggable(WorldServer level, BlockPos pos) {
        IBlockState state = level.getBlockState(pos);

        if (ModTags.RESIN.contains(state)) {
            return true;
        }

        return ModTags.HIVE_DIGGABLE.contains(state)
            && ProtectedBlocks.hardness(state, level, pos) >= 0.0F
            && level.getTileEntity(pos) == null;
    }

    public static boolean isOpen(WorldServer level, BlockPos pos) {
        IBlockState state = level.getBlockState(pos);
        return BlockCompat.isAir(state) || state.getMaterial().isReplaceable() && !state.getMaterial().isLiquid();
    }

    public static boolean isBuildable(WorldServer level, BlockPos pos) {
        return level.isBlockLoaded(pos)
            && pos.getY() > FLOOR_MARGIN
            && !level.getBlockState(pos).getMaterial().isLiquid()
            && (isOpen(level, pos) || isDiggable(level, pos));
    }

    public static boolean isSupported(WorldServer level, BlockPos pos) {
        return hasNaturalBlock(level, pos, -1, GROUND_REACH)
            || hasNaturalBlock(level, pos, -1, CAVE_REACH) && hasNaturalBlock(level, pos, 1, CAVE_REACH);
    }

    private static boolean hasNaturalBlock(WorldServer level, BlockPos pos, int step, int reach) {
        BlockPos.MutableBlockPos cursor = new BlockPos.MutableBlockPos(pos);

        for (int distance = 1; distance <= reach; distance++) {
            cursor.setPos(cursor.getX() + 0, cursor.getY() + step, cursor.getZ() + 0);

            if (!level.isBlockLoaded(cursor) || level.getBlockState(cursor).getMaterial().isLiquid()) {
                return false;
            }

            IBlockState state = level.getBlockState(cursor);

            if (
                !isOpen(level, cursor) && !ModTags.RESIN.contains(state) && !ModTags.VENT_BLOCKS.contains(state)
                    && state.getMaterial() != Material.LEAVES && !ModTags.LOGS.contains(state)
            ) {
                return true;
            }
        }

        return false;
    }

    public static boolean isGrounded(WorldServer level, BlockPos center, HiveSection.Kind kind) {
        int reach = kind.radius();
        int checked = 0;
        int grounded = 0;

        for (int x = -reach; x <= reach; x += 2) {
            for (int z = -reach; z <= reach; z += 2) {
                if (x * x + z * z > reach * reach) {
                    continue;
                }

                checked++;

                if (isSupported(level, center.add(x, 0, z))) {
                    grounded++;
                }
            }
        }

        return isSupported(level, center) && grounded >= checked * MIN_GROUNDED;
    }

    public static boolean canTunnelThrough(WorldServer level, BlockPos node) {
        if (!isSupported(level, node)) {
            return false;
        }

        for (int x = -2; x <= 2; x++) {
            for (int y = -1; y <= 4; y++) {
                for (int z = -2; z <= 2; z++) {
                    BlockPos pos = node.add(x, y, z);

                    if (!level.isBlockLoaded(pos) || level.getBlockState(pos).getMaterial().isLiquid()) {
                        return false;
                    }
                }
            }
        }

        for (int y = 0; y < 4; y++) {
            for (int x = -1; x <= 1; x++) {
                for (int z = -1; z <= 1; z++) {
                    if (x * z == 0 && !isBuildable(level, node.add(x, y, z))) {
                        return false;
                    }
                }
            }
        }

        return true;
    }

    public static boolean canHollowOut(WorldServer level, BlockPos center, HiveSection.Kind kind) {
        int reach = kind.radius() + 1;
        int checked = 0;
        int refused = 0;

        for (int x = -reach; x <= reach; x += 2) {
            for (int z = -reach; z <= reach; z += 2) {
                if (x * x + z * z > reach * reach) {
                    continue;
                }

                for (int y = -1; y <= kind.height(); y++) {
                    BlockPos pos = center.add(x, y, z);

                    if (!level.isBlockLoaded(pos) || level.getBlockState(pos).getMaterial().isLiquid()) {
                        return false;
                    }

                    checked++;

                    if (!isBuildable(level, pos)) {
                        refused++;
                    }
                }
            }
        }

        return refused * 20 <= checked && isGrounded(level, center, kind);
    }

    public static boolean isBuried(WorldServer level, BlockPos pos, int depth) {
        return !WorldCompat.hasCeiling(level) && depthBelowSurface(level, pos) > depth;
    }

    public static int depthBelowSurface(WorldServer level, BlockPos pos) {
        return WorldCompat.hasCeiling(level)
            ? Integer.MAX_VALUE
            : WorldCompat.getGroundHeight(level, pos.getX(), pos.getZ()) - pos.getY();
    }
}
