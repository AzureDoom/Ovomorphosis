package mod.azure.ovomorphosis.data;

import net.minecraft.core.BlockPos;
import net.minecraft.core.HolderLookup;
import net.minecraft.core.registries.Registries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.NbtUtils;
import net.minecraft.nbt.Tag;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.util.datafix.DataFixTypes;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.saveddata.SavedData;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.*;

import mod.azure.ovomorphosis.ai.util.HiveMemory;
import mod.azure.ovomorphosis.infection.EggmorphTracker;
import mod.azure.ovomorphosis.infection.InfectionManager;
import mod.azure.ovomorphosis.infection.InfectionState;
import mod.azure.ovomorphosis.util.BlockBreakProgressManager;

public final class OvomorphosisSavedData extends SavedData {

    private UUID hiveId = UUID.randomUUID();

    private final Map<ResourceKey<Level>, List<HiveMemory>> hives = new HashMap<>();

    private static final double HIVE_JOIN_RADIUS = 256.0D;

    private static final int MAX_MOVES = 16;

    private static final double HIVE_JOIN_RADIUS_SQR = HIVE_JOIN_RADIUS * HIVE_JOIN_RADIUS;

    public static OvomorphosisSavedData get(ServerLevel level) {
        var overworld = level.getServer().overworld();
        return overworld.getDataStorage()
            .computeIfAbsent(
                new SavedData.Factory<>(
                    OvomorphosisSavedData::createEmpty,
                    (tag, provider) -> load(tag),
                    DataFixTypes.SAVED_DATA_RANDOM_SEQUENCES
                ),
                "ovomorphosis_data"
            );
    }

    public static HiveMemory getOrCreateHive(ServerLevel level, BlockPos origin, Entity founder) {
        var data = get(level);
        var dimension = level.dimension();

        var dimensionHives = data.hives.computeIfAbsent(
            dimension,
            key -> new ArrayList<>()
        );

        var living = new ArrayList<>(dimensionHives);
        living.removeIf(HiveMemory::isAbandoned);

        var nearest = getNearest(origin, living);

        if (nearest != null)
            return nearest;

        var created = new HiveMemory();
        var center = HiveMemory.resolveOpenCenter(level, origin);
        HiveMemory.ensureCenterClear(level, center, founder);
        created.claimDomeCenter(center);

        dimensionHives.add(created);
        data.setDirty();

        return created;
    }

    public static HiveMemory foundHive(ServerLevel level, BlockPos center, boolean outpost) {
        var data = get(level);
        var founded = new HiveMemory();
        founded.claimDomeCenter(center);

        if (outpost) {
            founded.markOutpost();
        }

        data.hives.computeIfAbsent(level.dimension(), key -> new ArrayList<>()).add(founded);
        data.setDirty();
        return founded;
    }

    /**
     * Finds the nearest existing hive to {@code origin} within the usual join radius, without creating one if none is
     * found — unlike {@link #getOrCreateHive}, which is meant for the AI's own hive-expansion logic and would
     * spuriously spawn a brand-new (dome-less) hive entry if used for something like a block-placement hook.
     */
    public static Optional<HiveMemory> findNearestHive(ServerLevel level, BlockPos origin) {
        var data = get(level);
        var dimensionHives = data.hives.get(level.dimension());
        if (dimensionHives == null)
            return Optional.empty();

        return Optional.ofNullable(getNearest(origin, dimensionHives));
    }

    private static @Nullable HiveMemory getNearest(BlockPos origin, List<HiveMemory> dimensionHives) {
        HiveMemory nearest = null;
        var nearestDistanceSq = Double.MAX_VALUE;
        for (var hive : dimensionHives) {
            var center = hive.getDomeCenter().orElse(null);
            if (center == null)
                continue;

            var distanceSq = center.distSqr(origin);

            if (
                distanceSq <= HIVE_JOIN_RADIUS_SQR
                    && distanceSq < nearestDistanceSq
            ) {
                nearest = hive;
                nearestDistanceSq = distanceSq;
            }
        }
        return nearest;
    }

    private static OvomorphosisSavedData createEmpty() {
        resetRuntimeState();
        return new OvomorphosisSavedData();
    }

    /**
     * Clears all static, per-server runtime state. Called whenever a server's saved data is first created or loaded.
     */
    private static void resetRuntimeState() {
        EggmorphTracker.clearAll();
        InfectionManager.clearAll();
        BlockBreakProgressManager.clearAll();
    }

    @Override
    public @NotNull CompoundTag save(CompoundTag tag, HolderLookup.@NotNull Provider provider) {
        tag.putUUID("hiveId", hiveId);
        tag.put("eggmorph", saveEggmorph());
        tag.put("infections", saveInfections());
        tag.put("hives", saveHives());
        return tag;
    }

    private CompoundTag saveHives() {
        var root = new CompoundTag();
        var list = new ListTag();

        for (var dimensionEntry : hives.entrySet()) {
            var dimension = dimensionEntry.getKey();

            for (var hive : dimensionEntry.getValue()) {
                var hiveTag = new CompoundTag();

                hiveTag.putString(
                    "dimension",
                    dimension.location().toString()
                );

                hiveTag.put("data", hive.save());

                list.add(hiveTag);
            }
        }

        root.put("entries", list);
        return root;
    }

    public static void markHiveDirty(ServerLevel level) {
        get(level).setDirty();
    }

    /**
     * Drops {@code hive} from {@code level}'s dimension once every block it ever had has been destroyed (see
     * {@link HiveMemory#isFullyDestroyed()}), so it no longer shows up for {@link #findNearestHive} or
     * {@link #getOrCreateHive} — meaning a newly spawned or freshly hatched xenomorph can no longer bind to a hive that
     * no longer physically exists in the world (see {@code XenomorphEntity#ensureHiveAssignment}), and one that later
     * rebuilds there simply creates a fresh hive entry instead.
     * <p>
     * A no-op (returning {@code false}) if the hive still has structure left, or is somehow no longer present in the
     * dimension's list.
     *
     * @return {@code true} if the hive was actually removed
     */
    public static boolean removeHiveIfDestroyed(ServerLevel level, HiveMemory hive) {
        if (!hive.isFullyDestroyed())
            return false;

        var data = get(level);
        var dimensionHives = data.hives.get(level.dimension());

        if (dimensionHives != null && dimensionHives.remove(hive)) {
            data.setDirty();
            return true;
        }

        return false;
    }

    private static OvomorphosisSavedData load(CompoundTag tag) {
        var data = new OvomorphosisSavedData();
        resetRuntimeState();
        if (tag.hasUUID("hiveId"))
            data.hiveId = tag.getUUID("hiveId");
        if (tag.contains("eggmorph", Tag.TAG_LIST))
            loadEggmorph(tag.getList("eggmorph", Tag.TAG_COMPOUND));
        if (tag.contains("infections", Tag.TAG_LIST))
            loadInfections(tag.getList("infections", Tag.TAG_COMPOUND));
        if (tag.contains("hives", Tag.TAG_COMPOUND)) {
            data.loadHives(tag.getCompound("hives"));
        } else if (tag.contains("hiveMemory", Tag.TAG_COMPOUND)) {
            var legacyHive = HiveMemory.load(tag.getCompound("hiveMemory"));

            data.hives
                .computeIfAbsent(
                    Level.OVERWORLD,
                    key -> new ArrayList<>()
                )
                .add(legacyHive);
            data.setDirty();
        }
        return data;
    }

    private void loadHives(CompoundTag root) {
        hives.clear();

        var list = root.getList("entries", Tag.TAG_COMPOUND);

        for (var i = 0; i < list.size(); i++) {
            var entry = list.getCompound(i);

            if (
                !entry.contains("dimension", Tag.TAG_STRING)
                    || !entry.contains("data", Tag.TAG_COMPOUND)
            ) {
                continue;
            }

            var dimension = parseDimension(entry.getString("dimension"));

            if (dimension == null)
                continue;

            var hive = HiveMemory.load(
                entry.getCompound("data")
            );

            hives.computeIfAbsent(
                dimension,
                key -> new ArrayList<>()
            ).add(hive);
        }
    }

    private static ListTag saveEggmorph() {
        var list = new ListTag();
        for (var entry : EggmorphTracker.snapshotForSave()) {
            var compound = new CompoundTag();
            compound.putString("dimension", entry.dimension().location().toString());
            compound.put("pos", NbtUtils.writeBlockPos(entry.pos()));
            compound.putUUID("uuid", entry.entityId());
            compound.putString("phase", entry.phase());
            compound.putInt("ticks", entry.ticks());
            compound.putBoolean("hadNoGravity", entry.hadNoGravity());
            list.add(compound);
        }
        return list;
    }

    private static void loadEggmorph(ListTag list) {
        for (var i = 0; i < list.size(); i++) {
            var compound = list.getCompound(i);

            if (!compound.hasUUID("uuid") || !compound.contains("dimension", Tag.TAG_STRING))
                continue;

            var pos = NbtUtils.readBlockPos(compound, "pos").orElse(null);
            var dimension = parseDimension(compound.getString("dimension"));
            if (pos == null || dimension == null)
                continue;

            EggmorphTracker.restorePending(
                new EggmorphTracker.SavedEntry(
                    dimension,
                    pos,
                    compound.getUUID("uuid"),
                    compound.getString("phase"),
                    compound.getInt("ticks"),
                    compound.getBoolean("hadNoGravity")
                )
            );
        }
    }

    private static @Nullable ResourceKey<Level> parseDimension(String raw) {
        var location = ResourceLocation.tryParse(raw);
        return location == null ? null : ResourceKey.create(Registries.DIMENSION, location);
    }

    private static ListTag saveInfections() {
        var list = new ListTag();
        for (var entry : InfectionManager.snapshotForSave().entrySet()) {
            var compound = new CompoundTag();
            compound.putUUID("uuid", entry.getKey());
            compound.putInt("duration", entry.getValue().duration);
            compound.putInt("ticks", entry.getValue().ticks);
            compound.putInt("ticksSinceLastDamage", entry.getValue().ticksSinceLastDamage);
            compound.putBoolean("hasBurst", entry.getValue().hasBurst);
            if (entry.getValue().lastKnownPos != null)
                compound.put("lastKnownPos", NbtUtils.writeBlockPos(entry.getValue().lastKnownPos));
            if (entry.getValue().dimension != null)
                compound.putString("dimension", entry.getValue().dimension.location().toString());
            compound.putBoolean("isPlayer", entry.getValue().isPlayer);
            list.add(compound);
        }
        return list;
    }

    private static void loadInfections(ListTag list) {
        for (var i = 0; i < list.size(); i++) {
            var compound = list.getCompound(i);
            var uuid = compound.getUUID("uuid");
            var state = new InfectionState(compound.getInt("duration"));
            state.ticks = compound.getInt("ticks");
            state.ticksSinceLastDamage = compound.getInt("ticksSinceLastDamage");
            state.hasBurst = compound.getBoolean("hasBurst");
            if (compound.contains("lastKnownPos"))
                state.lastKnownPos = NbtUtils.readBlockPos(compound, "lastKnownPos")
                    .orElse(BlockPos.ZERO);
            if (compound.contains("dimension", Tag.TAG_STRING))
                state.dimension = parseDimension(compound.getString("dimension"));
            state.isPlayer = compound.getBoolean("isPlayer");
            InfectionManager.restore(uuid, state);
        }
    }

    public static @Nullable HiveMemory findHiveById(
        ServerLevel level,
        UUID hiveId
    ) {
        var hive = findRecord(level, hiveId);

        for (var move = 0; move < MAX_MOVES && hive != null && hive.isAbandoned(); move++) {
            hive = findRecord(level, hive.migration().getSuccessor());
        }

        return hive;
    }

    public static @Nullable HiveMemory findRecord(
        ServerLevel level,
        @Nullable UUID hiveId
    ) {
        var data = get(level);

        var dimensionHives =
            data.hives.get(level.dimension());

        if (dimensionHives == null)
            return null;

        for (var hive : dimensionHives) {
            if (hive.getHiveId().equals(hiveId))
                return hive;
        }

        return null;
    }
}
