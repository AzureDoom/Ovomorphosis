package mod.azure.ovomorphosis.ai.hive;

import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.util.Mth;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayDeque;
import java.util.Deque;
import java.util.HashSet;
import java.util.Set;
import java.util.UUID;

import mod.azure.ovomorphosis.CommonMod;
import mod.azure.ovomorphosis.ai.util.HiveMemory;
import mod.azure.ovomorphosis.data.OvomorphosisSavedData;
import mod.azure.ovomorphosis.entities.AbstractAlienEntity;

public final class HiveMigration {

    private static final int MARCH_TICKS = 6000;

    private static final long CASUALTY_TICKS = 12000L;

    private static final int MIN_CASUALTIES = 3;

    private static final int MIN_STRUCTURE = 80;

    private static final float WRECKED_FRACTION = 0.4F;

    private static final int SITE_DIRECTIONS = 16;

    private static final int[] SITE_DISTANCES = { 96, 128, 160 };

    private static final double MIN_PLAYER_DISTANCE_SQR = 48.0D * 48.0D;

    private static final double ARRIVAL_RANGE_SQR = 24.0D * 24.0D;

    private static final double SETTLE_RANGE_SQR = 32.0D * 32.0D;

    private final Deque<Long> casualties = new ArrayDeque<>();

    private final Set<UUID> stragglers = new HashSet<>();

    private int peakStructure;

    private long marchUntil;

    private @Nullable UUID former;

    private @Nullable UUID successor;

    public void trackStructure(int blocks) {
        peakStructure = Math.max(peakStructure, blocks);
    }

    public void recordCasualty(long tick) {
        casualties.addLast(tick);
    }

    public @Nullable UUID getFormer() {
        return former;
    }

    public @Nullable UUID getSuccessor() {
        return successor;
    }

    public boolean isMarching(long tick) {
        return tick < marchUntil;
    }

    public void leaveBehind(UUID straggler) {
        stragglers.add(straggler);
    }

    public boolean isMigrant(AbstractAlienEntity mob, HiveMemory hive, long tick) {
        return isMarching(tick) && !stragglers.contains(mob.getUUID())
            && distanceTo(hive, mob.blockPosition()) > ARRIVAL_RANGE_SQR;
    }

    public boolean maySettle(HiveMemory hive, BlockPos worker, long tick) {
        return !isMarching(tick) || distanceTo(hive, worker) <= SETTLE_RANGE_SQR;
    }

    public boolean tryLeave(ServerLevel level, HiveMemory hive, long tick) {
        if (!CommonMod.getConfig().hiveMigration || hive.isOutpost() || hive.isAbandoned() || !isRuined(hive, tick)) {
            return false;
        }

        var center = hive.getDomeCenter().orElse(null);
        var site = center == null ? null : findSite(level, center);

        if (site == null) {
            return false;
        }

        var founded = OvomorphosisSavedData.foundHive(level, site, false);
        founded.migration().former = hive.getHiveId();
        founded.migration().marchUntil = tick + MARCH_TICKS;
        founded.raid().inherit(hive.raid(), tick);
        founded.grudges().inherit(hive.grudges());
        successor = founded.getHiveId();
        casualties.clear();
        OvomorphosisSavedData.markHiveDirty(level);
        HiveRaid.screech(level, center);
        return true;
    }

    public void save(CompoundTag tag) {
        tag.putInt("peakStructure", peakStructure);
        tag.putLong("marchUntil", marchUntil);

        if (former != null) {
            tag.putString("formerHive", former.toString());
        }

        if (successor != null) {
            tag.putString("successorHive", successor.toString());
        }
    }

    public void load(CompoundTag tag) {
        peakStructure = tag.getIntOr("peakStructure", 0);
        marchUntil = tag.getLongOr("marchUntil", 0L);
        former = readId(tag.getStringOr("formerHive", ""));
        successor = readId(tag.getStringOr("successorHive", ""));
    }

    private static @Nullable UUID readId(String saved) {
        try {
            return saved.isEmpty() ? null : UUID.fromString(saved);
        } catch (IllegalArgumentException exception) {
            return null;
        }
    }

    private boolean isRuined(HiveMemory hive, long tick) {
        if (!hive.isDomeComplete()) {
            return false;
        }

        casualties.removeIf(casualty -> tick - casualty > CASUALTY_TICKS);

        return casualties.size() >= MIN_CASUALTIES && casualties.size() > hive.xenoCount()
            || peakStructure >= MIN_STRUCTURE && hive.getStructureBlockCount() < peakStructure * WRECKED_FRACTION;
    }

    private static double distanceTo(HiveMemory hive, BlockPos pos) {
        var center = hive.getDomeCenter().orElse(null);

        if (center == null) {
            return 0.0D;
        }

        var offsetX = (double) center.getX() - pos.getX();
        var offsetZ = (double) center.getZ() - pos.getZ();
        return offsetX * offsetX + offsetZ * offsetZ;
    }

    private static @Nullable BlockPos findSite(ServerLevel level, BlockPos center) {
        if (level.dimensionType().hasCeiling()) {
            return null;
        }

        BlockPos best = null;
        var bestScore = MIN_PLAYER_DISTANCE_SQR;
        var turn = level.getRandom().nextDouble() * Math.PI * 2.0D;

        for (var distance : SITE_DISTANCES) {
            for (var direction = 0; direction < SITE_DIRECTIONS; direction++) {
                var angle = turn + direction * Math.PI * 2.0D / SITE_DIRECTIONS;
                var column = new BlockPos(
                    Mth.floor(center.getX() + Math.cos(angle) * distance),
                    center.getY(),
                    Mth.floor(center.getZ() + Math.sin(angle) * distance)
                );

                if (!level.isLoaded(column)) {
                    continue;
                }

                var site = HiveMarch.onSurface(level, column);

                if (!HiveTerrain.isOpen(level, site) || !HiveTerrain.isDiggable(level, site.below())) {
                    continue;
                }

                var score = distanceToPlayers(level, site);

                if (score > bestScore) {
                    bestScore = score;
                    best = site;
                }
            }
        }

        return best;
    }

    private static double distanceToPlayers(ServerLevel level, BlockPos site) {
        var nearest = Double.MAX_VALUE;

        for (var player : level.players()) {
            nearest = Math.min(nearest, site.distSqr(player.blockPosition()));
        }

        return nearest;
    }
}
