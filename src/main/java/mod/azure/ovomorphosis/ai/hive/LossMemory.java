package mod.azure.ovomorphosis.ai.hive;

import com.google.common.collect.ImmutableList;
import net.minecraft.nbt.NBTTagCompound;
import net.minecraft.nbt.NBTTagList;
import net.minecraft.util.math.BlockPos;
import net.minecraftforge.common.util.Constants;

import java.util.ArrayList;
import java.util.List;
import java.util.stream.Collectors;

public final class LossMemory {

    public static final int AVOID_RADIUS = 4;

    private static final int LOSSES_TO_LEARN = 2;

    private static final int MAX_PLACES = 16;

    private static final long MEMORY_TICKS = 24000L;

    private static final double SAME_PLACE_SQR = 6.0D * 6.0D;

    private final List<Loss> losses = new ArrayList<>();

    public void record(BlockPos pos, long tick) {
        forget(tick);

        for (int i = 0; i < losses.size(); i++) {
            Loss loss = losses.get(i);

            if (loss.pos().distanceSq(pos) <= SAME_PLACE_SQR) {
                losses.set(i, new Loss(loss.pos(), loss.count() + 1, tick));
                return;
            }
        }

        if (losses.size() >= MAX_PLACES) {
            losses.remove(0);
        }

        losses.add(new Loss(pos.toImmutable(), 1, tick));
    }

    public List<BlockPos> getKillZones(long tick) {
        if (losses.isEmpty()) {
            return ImmutableList.of();
        }

        forget(tick);
        return losses.stream()
            .filter(loss -> loss.count() >= LOSSES_TO_LEARN)
            .map(Loss::pos)
            .collect(Collectors.toList());
    }

    public NBTTagList save() {
        NBTTagList list = new NBTTagList();

        for (Loss loss : losses) {
            NBTTagCompound entry = new NBTTagCompound();
            entry.setInteger("x", loss.pos().getX());
            entry.setInteger("y", loss.pos().getY());
            entry.setInteger("z", loss.pos().getZ());
            entry.setInteger("count", loss.count());
            entry.setLong("tick", loss.tick());
            list.appendTag(entry);
        }

        return list;
    }

    public void load(NBTTagCompound tag, String key) {
        losses.clear();
        NBTTagList list = tag.getTagList(key, Constants.NBT.TAG_COMPOUND);

        for (int i = 0; i < list.tagCount(); i++) {
            NBTTagCompound entry = list.getCompoundTagAt(i);
            losses.add(
                new Loss(
                    new BlockPos(entry.getInteger("x"), entry.getInteger("y"), entry.getInteger("z")),
                    entry.getInteger("count"),
                    entry.getLong("tick")
                )
            );
        }
    }

    private void forget(long tick) {
        losses.removeIf(loss -> tick - loss.tick() > MEMORY_TICKS);
    }

    private static final class Loss {

        private final BlockPos pos;

        private final int count;

        private final long tick;

        private Loss(BlockPos pos, int count, long tick) {
            this.pos = pos;
            this.count = count;
            this.tick = tick;
        }

        public BlockPos pos() {
            return pos;
        }

        public int count() {
            return count;
        }

        public long tick() {
            return tick;
        }
    }
}
