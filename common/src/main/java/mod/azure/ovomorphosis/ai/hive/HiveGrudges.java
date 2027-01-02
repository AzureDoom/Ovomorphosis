package mod.azure.ovomorphosis.ai.hive;

import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.player.Player;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import mod.azure.ovomorphosis.CommonMod;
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

    public static void provoke(ServerLevel level, BlockPos pos, @Nullable Entity culprit, int points) {
        if (
            !CommonMod.getConfig().hiveRetaliation || !(culprit instanceof Player)
                || ((Player) culprit).isCreative() || ((Player) culprit).isSpectator()
        ) {
            return;
        }

        var hive = OvomorphosisSavedData.findNearestHive(level, pos).orElse(null);

        if (hive == null || hive.isOutpost() || hive.isAbandoned()) {
            return;
        }

        var center = hive.getDomeCenter().orElse(null);

        if (center == null || center.distSqr(pos) > NEST_RANGE_SQR && !hive.isPlannedInterior(pos)) {
            return;
        }

        hive.grudges().add(culprit.getUUID(), points, level.getGameTime());
        OvomorphosisSavedData.markHiveDirty(level);
    }

    public void add(UUID culprit, int points, long tick) {
        forget(tick);
        var known = grudges.get(culprit);
        grudges.put(culprit, new Grudge(known == null ? points : known.points() + points, tick));
    }

    public List<UUID> getRipe(long tick) {
        forget(tick);
        var ripe = new ArrayList<UUID>();

        for (var entry : grudges.entrySet()) {
            var grudge = entry.getValue();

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

    public ListTag save() {
        var list = new ListTag();

        for (var entry : grudges.entrySet()) {
            var saved = new CompoundTag();
            saved.putString("player", entry.getKey().toString());
            saved.putInt("points", entry.getValue().points());
            saved.putLong("tick", entry.getValue().tick());
            list.add(saved);
        }

        return list;
    }

    public void load(CompoundTag tag, String key) {
        grudges.clear();
        var list = tag.getList(key, Tag.TAG_COMPOUND);

        for (var i = 0; i < list.size(); i++) {
            restore(list.getCompound(i));
        }
    }

    private void restore(CompoundTag saved) {
        try {
            grudges.put(
                UUID.fromString(saved.getString("player")),
                new Grudge(saved.getInt("points"), saved.getLong("tick"))
            );
        } catch (IllegalArgumentException exception) {
            CommonMod.LOGGER.warn("Ignoring a hive grudge saved without a valid player");
        }
    }

    private void forget(long tick) {
        grudges.values().removeIf(grudge -> tick - grudge.tick() > MEMORY_TICKS);
    }

    private record Grudge(
        int points,
        long tick
    ) {}
}
