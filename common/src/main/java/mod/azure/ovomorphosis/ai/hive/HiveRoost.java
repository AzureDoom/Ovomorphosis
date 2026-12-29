package mod.azure.ovomorphosis.ai.hive;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.level.Level;
import org.jetbrains.annotations.Nullable;

import java.util.Collection;

import mod.azure.ovomorphosis.entities.AbstractAlienEntity;
import mod.azure.ovomorphosis.util.ModTags;

public final class HiveRoost {

    private static final int SEARCH_RADIUS = 4;

    private static final double SPACING_SQR = 3.0D * 3.0D;

    private HiveRoost() {}

    public static @Nullable BlockPos find(AbstractAlienEntity mob, Collection<BlockPos> taken) {
        var level = mob.level();
        var origin = mob.blockPosition();
        var random = mob.getRandom();
        BlockPos best = null;
        var bestScore = Double.MAX_VALUE;

        for (
            var pos : BlockPos.betweenClosed(
                origin.offset(-SEARCH_RADIUS, -1, -SEARCH_RADIUS),
                origin.offset(SEARCH_RADIUS, SEARCH_RADIUS, SEARCH_RADIUS)
            )
        ) {
            if (!isRoost(level, pos)) {
                continue;
            }

            var spot = pos.immutable();

            if (taken.stream().anyMatch(other -> other.distSqr(spot) < SPACING_SQR)) {
                continue;
            }

            var score = Math.sqrt(spot.distSqr(origin)) + random.nextDouble() * 4.0D;

            if (score < bestScore) {
                bestScore = score;
                best = spot;
            }
        }

        return best;
    }

    private static boolean isRoost(Level level, BlockPos pos) {
        if (!level.isLoaded(pos) || !level.getBlockState(pos).isAir()) {
            return false;
        }

        for (var direction : Direction.values()) {
            if (direction != Direction.DOWN && isResinWall(level, pos.relative(direction))) {
                return true;
            }
        }

        return false;
    }

    private static boolean isResinWall(Level level, BlockPos pos) {
        var state = level.getBlockState(pos);
        return state.is(ModTags.RESIN) && state.isCollisionShapeFullBlock(level, pos);
    }
}
