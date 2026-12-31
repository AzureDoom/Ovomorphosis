package mod.azure.ovomorphosis.ai.hive;

import net.minecraft.block.state.IBlockState;
import net.minecraft.util.EnumFacing;
import net.minecraft.util.math.BlockPos;
import net.minecraft.world.World;

import java.util.Collection;
import java.util.Random;
import javax.annotation.Nullable;

import mod.azure.ovomorphosis.entities.AbstractAlienEntity;
import mod.azure.ovomorphosis.util.BlockCompat;
import mod.azure.ovomorphosis.util.ModTags;

public final class HiveRoost {

    private static final int SEARCH_RADIUS = 4;

    private static final double SPACING_SQR = 3.0D * 3.0D;

    private HiveRoost() {}

    public static @Nullable BlockPos find(AbstractAlienEntity mob, Collection<BlockPos> taken) {
        World level = mob.world;
        BlockPos origin = new BlockPos(mob);
        Random random = mob.getRNG();
        BlockPos best = null;
        double bestScore = Double.MAX_VALUE;

        for (
            BlockPos.MutableBlockPos pos : BlockPos.getAllInBoxMutable(
                origin.add(-SEARCH_RADIUS, -1, -SEARCH_RADIUS),
                origin.add(SEARCH_RADIUS, SEARCH_RADIUS, SEARCH_RADIUS)
            )
        ) {
            if (!isRoost(level, pos)) {
                continue;
            }

            BlockPos spot = pos.toImmutable();

            if (taken.stream().anyMatch(other -> other.distanceSq(spot) < SPACING_SQR)) {
                continue;
            }

            double score = Math.sqrt(spot.distanceSq(origin)) + random.nextDouble() * 4.0D;

            if (score < bestScore) {
                bestScore = score;
                best = spot;
            }
        }

        return best;
    }

    private static boolean isRoost(World level, BlockPos pos) {
        if (!level.isBlockLoaded(pos) || !BlockCompat.isAir(level.getBlockState(pos))) {
            return false;
        }

        for (EnumFacing direction : EnumFacing.values()) {
            if (direction != EnumFacing.DOWN && isResinWall(level, pos.offset(direction))) {
                return true;
            }
        }

        return false;
    }

    private static boolean isResinWall(World level, BlockPos pos) {
        IBlockState state = level.getBlockState(pos);
        return ModTags.RESIN.contains(state) && state.isFullCube();
    }
}
