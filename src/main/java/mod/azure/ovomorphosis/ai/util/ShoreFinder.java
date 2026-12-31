package mod.azure.ovomorphosis.ai.util;

import com.azure.azurecortex.util.McCompat;
import mod.azure.azurelib.util.math.Mth;
import net.minecraft.entity.EntityLiving;
import net.minecraft.util.math.BlockPos;
import net.minecraft.world.World;

import java.util.ArrayList;
import java.util.Set;
import javax.annotation.Nullable;

import mod.azure.ovomorphosis.util.ModTags;

public final class ShoreFinder {

    public static final class Shore {

        private final BlockPos pos;

        private final int surface;

        public Shore(BlockPos pos, int surface) {
            this.pos = pos;
            this.surface = surface;
        }

        public BlockPos pos() {
            return pos;
        }

        public int surface() {
            return surface;
        }
    }

    private static final int MAX_DEPTH = 48;

    private static final int MAX_RADIUS = 64;

    private static final int BAND = 4;

    private static final int DIRECTIONS = 24;

    private static final int LOW_BANK = 1;

    private static final int HIGH_BANK = 8;

    private ShoreFinder() {}

    public static @Nullable Shore find(EntityLiving mob, Set<BlockPos> rejected) {
        World level = mob.world;
        int surface = findSurface(level, new BlockPos(mob));
        Shore low = search(mob, level, surface, -1, LOW_BANK, rejected);
        return low != null ? low : search(mob, level, surface, LOW_BANK + 1, HIGH_BANK, rejected);
    }

    private static int findSurface(World level, BlockPos start) {
        BlockPos.MutableBlockPos pos = new BlockPos.MutableBlockPos(start);

        for (int depth = 0; depth < MAX_DEPTH && level.getBlockState(pos).getMaterial().isLiquid(); depth++) {
            pos.setPos(pos.getX() + 0, pos.getY() + 1, pos.getZ() + 0);
        }

        return pos.getY();
    }

    private static @Nullable Shore search(
        EntityLiving mob,
        World level,
        int surface,
        int lowest,
        int highest,
        Set<BlockPos> rejected
    ) {
        ArrayList<BlockPos> candidates = new ArrayList<BlockPos>();

        for (int radius = 1; radius <= MAX_RADIUS; radius++) {
            for (int direction = 0; direction < DIRECTIONS; direction++) {
                double angle = direction * Math.PI * 2.0D / DIRECTIONS;
                int x = Mth.floor(mob.posX + Math.cos(angle) * radius);
                int z = Mth.floor(mob.posZ + Math.sin(angle) * radius);

                for (int height = lowest; height <= highest; height++) {
                    BlockPos pos = new BlockPos(x, surface + height, z);

                    if (isLand(level, pos)) {
                        if (!rejected.contains(pos) && !candidates.contains(pos)) {
                            candidates.add(pos);
                        }
                        break;
                    }
                }
            }

            if (radius % BAND == 0 && !candidates.isEmpty()) {
                return new Shore(candidates.get(Math.floorMod(mob.getEntityId() * 7, candidates.size())), surface);
            }
        }

        return null;
    }

    private static boolean isLand(World level, BlockPos pos) {
        BlockPos below = pos.down();
        return level.isBlockLoaded(pos)
            && isDryAndOpen(level, pos)
            && isDryAndOpen(level, pos.up())
            && !ModTags.DANGER_BLOCKS.contains(level.getBlockState(below))
            && !McCompat.hasNoCollision(level, below);
    }

    private static boolean isDryAndOpen(World level, BlockPos pos) {
        return !level.getBlockState(pos).getMaterial().isLiquid()
            && McCompat.hasNoCollision(level, pos);
    }
}
