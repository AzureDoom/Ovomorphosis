package mod.azure.ovomorphosis.ai.hive;

import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.levelgen.Heightmap;

import mod.azure.ovomorphosis.util.ModTags;

public final class HiveTerrain {

    private static final int FLOOR_MARGIN = 6;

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

    public static boolean canTunnelThrough(ServerLevel level, BlockPos node) {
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

        return refused * 20 <= checked;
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
