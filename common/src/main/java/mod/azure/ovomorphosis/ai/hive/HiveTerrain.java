package mod.azure.ovomorphosis.ai.hive;

import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.tags.BlockTags;
import net.minecraft.world.level.levelgen.Heightmap;

import mod.azure.ovomorphosis.util.ModTags;

public final class HiveTerrain {

    private static final int FLOOR_MARGIN = 6;

    private static final int GROUND_REACH = 3;

    private static final int CAVE_REACH = 12;

    private static final double MIN_GROUNDED = 0.7D;

    private HiveTerrain() {}

    public static boolean isDiggable(ServerLevel level, BlockPos pos) {
        var state = level.getBlockState(pos);

        if (state.is(ModTags.RESIN)) {
            return true;
        }

        return state.is(ModTags.HIVE_DIGGABLE)
            && state.getDestroySpeed(level, pos) >= 0.0F
            && level.getBlockEntity(pos) == null;
    }

    public static boolean isOpen(ServerLevel level, BlockPos pos) {
        var state = level.getBlockState(pos);
        return state.isAir() || state.canBeReplaced() && state.getFluidState().isEmpty();
    }

    public static boolean isBuildable(ServerLevel level, BlockPos pos) {
        return level.isLoaded(pos)
            && pos.getY() > level.getMinBuildHeight() + FLOOR_MARGIN
            && level.getFluidState(pos).isEmpty()
            && (isOpen(level, pos) || isDiggable(level, pos));
    }

    public static boolean isSupported(ServerLevel level, BlockPos pos) {
        return hasNaturalBlock(level, pos, -1, GROUND_REACH)
            || hasNaturalBlock(level, pos, -1, CAVE_REACH) && hasNaturalBlock(level, pos, 1, CAVE_REACH);
    }

    private static boolean hasNaturalBlock(ServerLevel level, BlockPos pos, int step, int reach) {
        var cursor = pos.mutable();

        for (var distance = 1; distance <= reach; distance++) {
            cursor.move(0, step, 0);

            if (!level.isLoaded(cursor) || !level.getFluidState(cursor).isEmpty()) {
                return false;
            }

            var state = level.getBlockState(cursor);

            if (
                !isOpen(level, cursor) && !state.is(ModTags.RESIN) && !state.is(ModTags.VENT_BLOCKS)
                    && !state.is(BlockTags.LEAVES) && !state.is(BlockTags.LOGS)
            ) {
                return true;
            }
        }

        return false;
    }

    public static boolean isGrounded(ServerLevel level, BlockPos center, HiveSection.Kind kind) {
        var reach = kind.radius();
        var checked = 0;
        var grounded = 0;

        for (var x = -reach; x <= reach; x += 2) {
            for (var z = -reach; z <= reach; z += 2) {
                if (x * x + z * z > reach * reach) {
                    continue;
                }

                checked++;

                if (isSupported(level, center.offset(x, 0, z))) {
                    grounded++;
                }
            }
        }

        return isSupported(level, center) && grounded >= checked * MIN_GROUNDED;
    }

    public static boolean canTunnelThrough(ServerLevel level, BlockPos node) {
        if (!isSupported(level, node)) {
            return false;
        }

        for (var x = -2; x <= 2; x++) {
            for (var y = -1; y <= 4; y++) {
                for (var z = -2; z <= 2; z++) {
                    var pos = node.offset(x, y, z);

                    if (!level.isLoaded(pos) || !level.getFluidState(pos).isEmpty()) {
                        return false;
                    }
                }
            }
        }

        for (var y = 0; y < 4; y++) {
            for (var x = -1; x <= 1; x++) {
                for (var z = -1; z <= 1; z++) {
                    if (x * z == 0 && !isBuildable(level, node.offset(x, y, z))) {
                        return false;
                    }
                }
            }
        }

        return true;
    }

    public static boolean canHollowOut(ServerLevel level, BlockPos center, HiveSection.Kind kind) {
        var reach = kind.radius() + 1;
        var checked = 0;
        var refused = 0;

        for (var x = -reach; x <= reach; x += 2) {
            for (var z = -reach; z <= reach; z += 2) {
                if (x * x + z * z > reach * reach) {
                    continue;
                }

                for (var y = -1; y <= kind.height(); y++) {
                    var pos = center.offset(x, y, z);

                    if (!level.isLoaded(pos) || !level.getFluidState(pos).isEmpty()) {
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

    public static boolean isBuried(ServerLevel level, BlockPos pos, int depth) {
        return !level.dimensionType().hasCeiling() && depthBelowSurface(level, pos) > depth;
    }

    public static int depthBelowSurface(ServerLevel level, BlockPos pos) {
        return level.dimensionType().hasCeiling()
            ? Integer.MAX_VALUE
            : level.getHeight(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, pos.getX(), pos.getZ()) - pos.getY();
    }
}
