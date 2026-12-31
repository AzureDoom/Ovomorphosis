package mod.azure.ovomorphosis.level;

import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.ChunkPos;
import net.minecraft.world.World;

import java.util.Collections;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

public final class ResinWebRegistry {

    private static final ConcurrentHashMap<Integer, ConcurrentHashMap<Long, Set<BlockPos>>> REGISTRY =
        new ConcurrentHashMap<>();

    private ResinWebRegistry() {}

    public static void register(World level, BlockPos pos) {
        chunkSet(level.provider.getDimension(), ChunkPos.asLong(pos.getX() >> 4, pos.getZ() >> 4)).add(
            pos.toImmutable()
        );
    }

    public static void unregister(World level, BlockPos pos) {
        ConcurrentHashMap<Long, Set<BlockPos>> dimMap = REGISTRY.get(level.provider.getDimension());
        if (dimMap == null)
            return;
        Set<BlockPos> set = dimMap.get(ChunkPos.asLong(pos.getX() >> 4, pos.getZ() >> 4));
        if (set != null)
            set.remove(pos);
    }

    public static void clearDimension(Integer dimension) {
        REGISTRY.remove(dimension);
    }

    public static Set<BlockPos> queryNearby(
        Integer dimension,
        BlockPos origin,
        double rangeBlocks
    ) {
        ConcurrentHashMap<Long, Set<BlockPos>> dimMap = REGISTRY.get(dimension);
        if (dimMap == null || dimMap.isEmpty())
            return Collections.emptySet();

        double rangeSq = rangeBlocks * rangeBlocks;
        int chunkRadius = (int) Math.ceil(rangeBlocks / 16.0);
        int originChunkX = origin.getX() >> 4;
        int originChunkZ = origin.getZ() >> 4;
        Set<BlockPos> result = ConcurrentHashMap.newKeySet();

        for (int cx = originChunkX - chunkRadius; cx <= originChunkX + chunkRadius; cx++) {
            for (int cz = originChunkZ - chunkRadius; cz <= originChunkZ + chunkRadius; cz++) {
                Set<BlockPos> set = dimMap.get(ChunkPos.asLong(cx, cz));
                if (set == null)
                    continue;
                for (BlockPos pos : set) {
                    if (origin.distanceSq(pos) <= rangeSq) {
                        result.add(pos);
                    }
                }
            }
        }

        return result;
    }

    public static Optional<BlockPos> findNearest(
        Integer dimension,
        BlockPos origin,
        double rangeBlocks
    ) {
        ConcurrentHashMap<Long, Set<BlockPos>> dimMap = REGISTRY.get(dimension);
        if (dimMap == null || dimMap.isEmpty())
            return Optional.empty();

        double rangeSq = rangeBlocks * rangeBlocks;
        int chunkRadius = (int) Math.ceil(rangeBlocks / 16.0);
        int originChunkX = origin.getX() >> 4;
        int originChunkZ = origin.getZ() >> 4;

        BlockPos best = null;
        double bestSq = Double.MAX_VALUE;

        for (int cx = originChunkX - chunkRadius; cx <= originChunkX + chunkRadius; cx++) {
            for (int cz = originChunkZ - chunkRadius; cz <= originChunkZ + chunkRadius; cz++) {
                Set<BlockPos> set = dimMap.get(ChunkPos.asLong(cx, cz));
                if (set == null)
                    continue;
                for (BlockPos pos : set) {
                    double dSq = origin.distanceSq(pos);
                    if (dSq <= rangeSq && dSq < bestSq) {
                        bestSq = dSq;
                        best = pos;
                    }
                }
            }
        }

        return Optional.ofNullable(best);
    }

    private static Set<BlockPos> chunkSet(Integer dimension, long chunkKey) {
        return REGISTRY
            .computeIfAbsent(dimension, k -> new ConcurrentHashMap<>())
            .computeIfAbsent(chunkKey, k -> ConcurrentHashMap.newKeySet());
    }
}
