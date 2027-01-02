package mod.azure.ovomorphosis.ai.hive;

import net.minecraft.entity.Entity;
import net.minecraft.entity.player.EntityPlayer;
import net.minecraft.nbt.NBTTagCompound;
import net.minecraft.nbt.NBTTagList;
import net.minecraft.util.math.BlockPos;
import net.minecraft.world.WorldServer;
import net.minecraftforge.common.util.Constants;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import javax.annotation.Nullable;

import mod.azure.ovomorphosis.CommonMod;
import mod.azure.ovomorphosis.ai.util.HiveMemory;
import mod.azure.ovomorphosis.data.OvomorphosisSavedData;

public final class HiveGrudges {

    public static final int RESIN_BROKEN = 1;

    public static final int ALIEN_KILLED = 4;

    public static final int EGG_KILLED = 6;

    private static final int POINTS_TO_RETALIATE = 8;

    private static final long PATIENCE_TICKS = 600L;

    private static final long MEMORY_TICKS = 24000L;

    private static final double NEST_RANGE_SQR = 64.0D * 64.0D;

    private final Map<UUID, Grudge> grudges = new HashMap<>();

    public static void provoke(WorldServer level, BlockPos pos, @Nullable Entity culprit, int points) {
        if (
            !CommonMod.getConfig().hiveRetaliation || !(culprit instanceof EntityPlayer)
                || ((EntityPlayer) culprit).isCreative() || ((EntityPlayer) culprit).isSpectator()
        ) {
            return;
        }

        HiveMemory hive = OvomorphosisSavedData.findNearestHive(level, pos).orElse(null);

        if (hive == null || hive.isOutpost() || hive.isAbandoned()) {
            return;
        }

        BlockPos center = hive.getDomeCenter().orElse(null);

        if (center == null || center.distanceSq(pos) > NEST_RANGE_SQR && !hive.isPlannedInterior(pos)) {
            return;
        }

        hive.grudges().add(culprit.getUniqueID(), points, level.getTotalWorldTime());
        OvomorphosisSavedData.markHiveDirty(level);
    }

    public void add(UUID culprit, int points, long tick) {
        forget(tick);
        Grudge known = grudges.get(culprit);
        grudges.put(culprit, new Grudge(known == null ? points : known.points() + points, tick));
    }

    public List<UUID> getRipe(long tick) {
        forget(tick);
        List<UUID> ripe = new ArrayList<UUID>();

        for (Map.Entry<UUID, Grudge> entry : grudges.entrySet()) {
            Grudge grudge = entry.getValue();

            if (grudge.points() >= POINTS_TO_RETALIATE && tick - grudge.tick() >= PATIENCE_TICKS) {
                ripe.add(entry.getKey());
            }
        }

        return ripe;
    }

    public void settle(UUID culprit) {
        grudges.remove(culprit);
    }

    public void inherit(HiveGrudges former) {
        grudges.putAll(former.grudges);
    }

    public NBTTagList save() {
        NBTTagList list = new NBTTagList();

        for (Map.Entry<UUID, Grudge> entry : grudges.entrySet()) {
            NBTTagCompound saved = new NBTTagCompound();
            saved.setString("player", entry.getKey().toString());
            saved.setInteger("points", entry.getValue().points());
            saved.setLong("tick", entry.getValue().tick());
            list.appendTag(saved);
        }

        return list;
    }

    public void load(NBTTagCompound tag, String key) {
        grudges.clear();
        NBTTagList list = tag.getTagList(key, Constants.NBT.TAG_COMPOUND);

        for (int i = 0; i < list.tagCount(); i++) {
            restore(list.getCompoundTagAt(i));
        }
    }

    private void restore(NBTTagCompound saved) {
        try {
            grudges.put(
                UUID.fromString(saved.getString("player")),
                new Grudge(saved.getInteger("points"), saved.getLong("tick"))
            );
        } catch (IllegalArgumentException exception) {
            CommonMod.LOGGER.warn("Ignoring a hive grudge saved without a valid player");
        }
    }

    private void forget(long tick) {
        grudges.values().removeIf(grudge -> tick - grudge.tick() > MEMORY_TICKS);
    }

    private static final class Grudge {

        private final int points;

        private final long tick;

        private Grudge(int points, long tick) {
            this.points = points;
            this.tick = tick;
        }

        public int points() {
            return points;
        }

        public long tick() {
            return tick;
        }
    }
}
