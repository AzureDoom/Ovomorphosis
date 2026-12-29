package mod.azure.ovomorphosis.ai.hive;

import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;

import java.util.ArrayList;
import java.util.List;

public final class LossMemory {

    public static final int AVOID_RADIUS = 4;

    private static final int LOSSES_TO_LEARN = 2;

    private static final int MAX_PLACES = 16;

    private static final long MEMORY_TICKS = 24000L;

    private static final double SAME_PLACE_SQR = 6.0D * 6.0D;

    private final List<Loss> losses = new ArrayList<>();

    public void record(BlockPos pos, long tick) {
        forget(tick);

        for (var i = 0; i < losses.size(); i++) {
            var loss = losses.get(i);

            if (loss.pos().distSqr(pos) <= SAME_PLACE_SQR) {
                losses.set(i, new Loss(loss.pos(), loss.count() + 1, tick));
                return;
            }
        }

        if (losses.size() >= MAX_PLACES) {
            losses.remove(0);
        }

        losses.add(new Loss(pos.immutable(), 1, tick));
    }

    public List<BlockPos> getKillZones(long tick) {
        if (losses.isEmpty()) {
            return List.of();
        }

        forget(tick);
        return losses.stream().filter(loss -> loss.count() >= LOSSES_TO_LEARN).map(Loss::pos).toList();
    }

    public ListTag save() {
        var list = new ListTag();

        for (var loss : losses) {
            var entry = new CompoundTag();
            entry.putInt("x", loss.pos().getX());
            entry.putInt("y", loss.pos().getY());
            entry.putInt("z", loss.pos().getZ());
            entry.putInt("count", loss.count());
            entry.putLong("tick", loss.tick());
            list.add(entry);
        }

        return list;
    }

    public void load(CompoundTag tag, String key) {
        losses.clear();
        tag.getListOrEmpty(key)
            .compoundStream()
            .forEach(
                entry -> losses.add(
                    new Loss(
                        new BlockPos(entry.getIntOr("x", 0), entry.getIntOr("y", 0), entry.getIntOr("z", 0)),
                        entry.getIntOr("count", 1),
                        entry.getLongOr("tick", 0L)
                    )
                )
            );
    }

    private void forget(long tick) {
        losses.removeIf(loss -> tick - loss.tick() > MEMORY_TICKS);
    }

    private record Loss(
        BlockPos pos,
        int count,
        long tick
    ) {}
}
