package mod.azure.ovomorphosis.ai.util;

import net.minecraft.core.BlockPos;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.level.Level;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.Set;

import mod.azure.ovomorphosis.util.ModTags;

public final class ShoreFinder {

    public record Shore(
        BlockPos pos,
        int surface
    ) {}

    private static final int MAX_DEPTH = 48;

    private static final int MAX_RADIUS = 64;

    private static final int BAND = 4;

    private static final int DIRECTIONS = 24;

    private static final int LOW_BANK = 1;

    private static final int HIGH_BANK = 8;

    private ShoreFinder() {}

    public static @Nullable Shore find(Mob mob, Set<BlockPos> rejected) {
        var level = mob.level();
        var surface = findSurface(level, mob.blockPosition());
        var low = search(mob, level, surface, -1, LOW_BANK, rejected);
        return low != null ? low : search(mob, level, surface, LOW_BANK + 1, HIGH_BANK, rejected);
    }

    private static int findSurface(Level level, BlockPos start) {
        var pos = start.mutable();

        for (var depth = 0; depth < MAX_DEPTH && !level.getFluidState(pos).isEmpty(); depth++) {
            pos.move(0, 1, 0);
        }

        return pos.getY();
    }

    private static @Nullable Shore search(
        Mob mob,
        Level level,
        int surface,
        int lowest,
        int highest,
        Set<BlockPos> rejected
    ) {
        var candidates = new ArrayList<BlockPos>();

        for (var radius = 1; radius <= MAX_RADIUS; radius++) {
            for (var direction = 0; direction < DIRECTIONS; direction++) {
                var angle = direction * Math.PI * 2.0D / DIRECTIONS;
                var x = Mth.floor(mob.getX() + Math.cos(angle) * radius);
                var z = Mth.floor(mob.getZ() + Math.sin(angle) * radius);

                for (var height = lowest; height <= highest; height++) {
                    var pos = new BlockPos(x, surface + height, z);

                    if (isLand(level, pos)) {
                        if (!rejected.contains(pos) && !candidates.contains(pos)) {
                            candidates.add(pos);
                        }
                        break;
                    }
                }
            }

            if (radius % BAND == 0 && !candidates.isEmpty()) {
                return new Shore(candidates.get(Math.floorMod(mob.getId() * 7, candidates.size())), surface);
            }
        }

        return null;
    }

    private static boolean isLand(Level level, BlockPos pos) {
        var below = pos.below();
        return level.isLoaded(pos)
            && isDryAndOpen(level, pos)
            && isDryAndOpen(level, pos.above())
            && !level.getBlockState(below).is(ModTags.DANGER_BLOCKS)
            && !level.getBlockState(below).getCollisionShape(level, below).isEmpty();
    }

    private static boolean isDryAndOpen(Level level, BlockPos pos) {
        return level.getFluidState(pos).isEmpty()
            && level.getBlockState(pos).getCollisionShape(level, pos).isEmpty();
    }
}
