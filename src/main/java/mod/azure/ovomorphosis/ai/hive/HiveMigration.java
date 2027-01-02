package mod.azure.ovomorphosis.ai.hive;

import mod.azure.azurelib.util.math.Mth;
import net.minecraft.entity.player.EntityPlayer;
import net.minecraft.nbt.NBTTagCompound;
import net.minecraft.util.math.BlockPos;
import net.minecraft.world.WorldServer;

import java.util.ArrayDeque;
import java.util.Deque;
import java.util.HashSet;
import java.util.Set;
import java.util.UUID;
import javax.annotation.Nullable;

import mod.azure.ovomorphosis.CommonMod;
import mod.azure.ovomorphosis.ai.util.HiveMemory;
import mod.azure.ovomorphosis.data.OvomorphosisSavedData;
import mod.azure.ovomorphosis.entities.AbstractAlienEntity;
import mod.azure.ovomorphosis.util.WorldCompat;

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
        return isMarching(tick) && !stragglers.contains(mob.getUniqueID())
            && distanceTo(hive, new BlockPos(mob)) > ARRIVAL_RANGE_SQR;
    }

    public boolean maySettle(HiveMemory hive, BlockPos worker, long tick) {
        return !isMarching(tick) || distanceTo(hive, worker) <= SETTLE_RANGE_SQR;
    }

    public boolean tryLeave(WorldServer level, HiveMemory hive, long tick) {
        if (!CommonMod.getConfig().hiveMigration || hive.isOutpost() || hive.isAbandoned() || !isRuined(hive, tick)) {
            return false;
        }

        BlockPos center = hive.getDomeCenter().orElse(null);
        BlockPos site = center == null ? null : findSite(level, center);

        if (site == null) {
            return false;
        }

        HiveMemory founded = OvomorphosisSavedData.foundHive(level, site, false);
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

    public void save(NBTTagCompound tag) {
        tag.setInteger("peakStructure", peakStructure);
        tag.setLong("marchUntil", marchUntil);

        if (former != null) {
            tag.setString("formerHive", former.toString());
        }

        if (successor != null) {
            tag.setString("successorHive", successor.toString());
        }
    }

    public void load(NBTTagCompound tag) {
        peakStructure = tag.getInteger("peakStructure");
        marchUntil = tag.getLong("marchUntil");
        former = readId(tag.getString("formerHive"));
        successor = readId(tag.getString("successorHive"));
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
        BlockPos center = hive.getDomeCenter().orElse(null);

        if (center == null) {
            return 0.0D;
        }

        double offsetX = (double) center.getX() - pos.getX();
        double offsetZ = (double) center.getZ() - pos.getZ();
        return offsetX * offsetX + offsetZ * offsetZ;
    }

    private static @Nullable BlockPos findSite(WorldServer level, BlockPos center) {
        if (WorldCompat.hasCeiling(level)) {
            return null;
        }

        BlockPos best = null;
        double bestScore = MIN_PLAYER_DISTANCE_SQR;
        double turn = level.rand.nextDouble() * Math.PI * 2.0D;

        for (int distance : SITE_DISTANCES) {
            for (int direction = 0; direction < SITE_DIRECTIONS; direction++) {
                double angle = turn + direction * Math.PI * 2.0D / SITE_DIRECTIONS;
                BlockPos column = new BlockPos(
                    Mth.floor(center.getX() + Math.cos(angle) * distance),
                    center.getY(),
                    Mth.floor(center.getZ() + Math.sin(angle) * distance)
                );

                if (!level.isBlockLoaded(column)) {
                    continue;
                }

                BlockPos site = HiveMarch.onSurface(level, column);

                if (!HiveTerrain.isOpen(level, site) || !HiveTerrain.isDiggable(level, site.down())) {
                    continue;
                }

                double score = distanceToPlayers(level, site);

                if (score > bestScore) {
                    bestScore = score;
                    best = site;
                }
            }
        }

        return best;
    }

    private static double distanceToPlayers(WorldServer level, BlockPos site) {
        double nearest = Double.MAX_VALUE;

        for (EntityPlayer player : level.playerEntities) {
            nearest = Math.min(nearest, site.distanceSq(new BlockPos(player)));
        }

        return nearest;
    }
}
