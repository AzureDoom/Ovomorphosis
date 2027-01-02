package mod.azure.ovomorphosis.data;

import net.minecraft.entity.Entity;
import net.minecraft.nbt.NBTTagCompound;
import net.minecraft.nbt.NBTTagList;
import net.minecraft.nbt.NBTUtil;
import net.minecraft.util.math.BlockPos;
import net.minecraft.world.WorldServer;
import net.minecraft.world.storage.MapStorage;
import net.minecraft.world.storage.WorldSavedData;
import net.minecraftforge.common.util.Constants;

import java.util.*;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import javax.annotation.Nullable;

import mod.azure.ovomorphosis.ai.util.HiveMemory;
import mod.azure.ovomorphosis.infection.EggmorphTracker;
import mod.azure.ovomorphosis.infection.InfectionManager;
import mod.azure.ovomorphosis.infection.InfectionState;
import mod.azure.ovomorphosis.util.BlockBreakProgressManager;

public final class OvomorphosisSavedData extends WorldSavedData {

    private UUID hiveId = UUID.randomUUID();

    private final Map<Integer, List<HiveMemory>> hives = new HashMap<>();

    private static final double HIVE_JOIN_RADIUS = 256.0D;

    private static final int MAX_MOVES = 16;

    private static final double HIVE_JOIN_RADIUS_SQR = HIVE_JOIN_RADIUS * HIVE_JOIN_RADIUS;

    private static final String DATA_NAME = "ovomorphosis_data";

    public OvomorphosisSavedData() {
        this(DATA_NAME);
    }

    public OvomorphosisSavedData(String name) {
        super(name);
    }

    public static OvomorphosisSavedData get(WorldServer level) {
        MapStorage storage = level.getMapStorage();
        OvomorphosisSavedData existing = (OvomorphosisSavedData) storage.getOrLoadData(
            OvomorphosisSavedData.class,
            DATA_NAME
        );

        if (existing != null) {
            return existing;
        }

        OvomorphosisSavedData created = createEmpty();
        storage.setData(DATA_NAME, created);
        return created;
    }

    public static HiveMemory getOrCreateHive(WorldServer level, BlockPos origin, Entity founder) {
        OvomorphosisSavedData data = get(level);
        int dimension = level.provider.getDimension();

        List<HiveMemory> dimensionHives = data.hives.computeIfAbsent(
            dimension,
            key -> new ArrayList<>()
        );

        List<HiveMemory> living = new ArrayList<>(dimensionHives);
        living.removeIf(HiveMemory::isAbandoned);

        HiveMemory nearest = getNearest(origin, living);

        if (nearest != null)
            return nearest;

        HiveMemory created = new HiveMemory();
        BlockPos center = HiveMemory.resolveOpenCenter(level, origin);
        HiveMemory.ensureCenterClear(level, center, founder);
        created.claimDomeCenter(center);

        dimensionHives.add(created);
        data.markDirty();

        return created;
    }

    public static HiveMemory foundHive(WorldServer level, BlockPos center, boolean outpost) {
        OvomorphosisSavedData data = get(level);
        HiveMemory founded = new HiveMemory();
        founded.claimDomeCenter(center);

        if (outpost) {
            founded.markOutpost();
        }

        data.hives.computeIfAbsent(level.provider.getDimension(), key -> new ArrayList<>()).add(founded);
        data.markDirty();
        return founded;
    }

    public static Optional<HiveMemory> findNearestHive(WorldServer level, BlockPos origin) {
        OvomorphosisSavedData data = get(level);
        List<HiveMemory> dimensionHives = data.hives.get(level.provider.getDimension());
        if (dimensionHives == null)
            return Optional.empty();

        return Optional.ofNullable(getNearest(origin, dimensionHives));
    }

    private static @Nullable HiveMemory getNearest(BlockPos origin, List<HiveMemory> dimensionHives) {
        HiveMemory nearest = null;
        double nearestDistanceSq = Double.MAX_VALUE;

        for (HiveMemory hive : dimensionHives) {
            BlockPos center = hive.getDomeCenter().orElse(null);
            if (center == null)
                continue;

            double distanceSq = center.distanceSq(origin);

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

    private static void resetRuntimeState() {
        EggmorphTracker.clearAll();
        InfectionManager.clearAll();
        BlockBreakProgressManager.clearAll();
    }

    @Override
    public NBTTagCompound writeToNBT(NBTTagCompound tag) {
        tag.setUniqueId("hiveId", hiveId);
        tag.setTag("eggmorph", saveEggmorph());
        tag.setTag("infections", saveInfections());
        tag.setTag("hives", saveHives());
        return tag;
    }

    private NBTTagCompound saveHives() {
        NBTTagCompound root = new NBTTagCompound();
        NBTTagList list = new NBTTagList();

        for (Map.Entry<Integer, List<HiveMemory>> dimensionEntry : hives.entrySet()) {
            Integer dimension = dimensionEntry.getKey();

            for (HiveMemory hive : dimensionEntry.getValue()) {
                NBTTagCompound hiveTag = new NBTTagCompound();

                hiveTag.setInteger("dimension", dimension);

                hiveTag.setTag("data", hive.save());

                list.appendTag(hiveTag);
            }
        }

        root.setTag("entries", list);
        return root;
    }

    public static void markHiveDirty(WorldServer level) {
        get(level).markDirty();
    }

    public static boolean removeHiveIfDestroyed(WorldServer level, HiveMemory hive) {
        if (!hive.isFullyDestroyed())
            return false;

        OvomorphosisSavedData data = get(level);
        List<HiveMemory> dimensionHives = data.hives.get(level.provider.getDimension());

        if (dimensionHives != null && dimensionHives.remove(hive)) {
            data.markDirty();
            return true;
        }

        return false;
    }

    @Override
    public void readFromNBT(NBTTagCompound tag) {
        resetRuntimeState();
        hives.clear();

        if (tag.hasUniqueId("hiveId"))
            hiveId = tag.getUniqueId("hiveId");

        loadEggmorph(tag.getTagList("eggmorph", Constants.NBT.TAG_COMPOUND));
        loadInfections(tag.getTagList("infections", Constants.NBT.TAG_COMPOUND));
        loadHives(tag.getCompoundTag("hives"));
    }

    private void loadHives(NBTTagCompound root) {
        NBTTagList list = root.getTagList("entries", Constants.NBT.TAG_COMPOUND);

        for (int i = 0; i < list.tagCount(); i++) {
            NBTTagCompound entry = list.getCompoundTagAt(i);

            if (entry.hasKey("dimension") && entry.hasKey("data", Constants.NBT.TAG_COMPOUND)) {
                hives.computeIfAbsent(entry.getInteger("dimension"), key -> new ArrayList<>())
                    .add(HiveMemory.load(entry.getCompoundTag("data")));
            }
        }
    }

    private static NBTTagList saveEggmorph() {
        NBTTagList list = new NBTTagList();
        for (EggmorphTracker.SavedEntry entry : EggmorphTracker.snapshotForSave()) {
            NBTTagCompound compound = new NBTTagCompound();
            compound.setInteger("dimension", entry.dimension());
            compound.setTag("pos", NBTUtil.createPosTag(entry.pos()));
            compound.setUniqueId("uuid", entry.entityId());
            compound.setString("phase", entry.phase());
            compound.setInteger("ticks", entry.ticks());
            compound.setBoolean("hadNoGravity", entry.hadNoGravity());
            list.appendTag(compound);
        }
        return list;
    }

    private static void loadEggmorph(NBTTagList list) {
        for (int i = 0; i < list.tagCount(); i++) {
            NBTTagCompound compound = list.getCompoundTagAt(i);

            if (!compound.hasUniqueId("uuid") || !compound.hasKey("dimension"))
                continue;

            BlockPos pos = NBTUtil.getPosFromTag(compound.getCompoundTag("pos"));
            int dimension = compound.getInteger("dimension");

            EggmorphTracker.restorePending(
                new EggmorphTracker.SavedEntry(
                    dimension,
                    pos,
                    compound.getUniqueId("uuid"),
                    compound.getString("phase"),
                    compound.getInteger("ticks"),
                    compound.getBoolean("hadNoGravity")
                )
            );
        }
    }

    private static NBTTagList saveInfections() {
        NBTTagList list = new NBTTagList();
        for (Map.Entry<UUID, InfectionState> entry : InfectionManager.snapshotForSave().entrySet()) {
            NBTTagCompound compound = new NBTTagCompound();
            compound.setUniqueId("uuid", entry.getKey());
            compound.setInteger("duration", entry.getValue().duration);
            compound.setInteger("ticks", entry.getValue().ticks);
            compound.setInteger("ticksSinceLastDamage", entry.getValue().ticksSinceLastDamage);
            compound.setBoolean("hasBurst", entry.getValue().hasBurst);
            if (entry.getValue().lastKnownPos != null)
                compound.setTag("lastKnownPos", NBTUtil.createPosTag(entry.getValue().lastKnownPos));
            if (entry.getValue().dimension != null)
                compound.setInteger("dimension", entry.getValue().dimension);
            compound.setBoolean("isPlayer", entry.getValue().isPlayer);
            list.appendTag(compound);
        }
        return list;
    }

    private static void loadInfections(NBTTagList list) {
        for (int i = 0; i < list.tagCount(); i++) {
            NBTTagCompound compound = list.getCompoundTagAt(i);
            UUID uuid = compound.getUniqueId("uuid");
            InfectionState state = new InfectionState(compound.getInteger("duration"));
            state.ticks = compound.getInteger("ticks");
            state.ticksSinceLastDamage = compound.getInteger("ticksSinceLastDamage");
            state.hasBurst = compound.getBoolean("hasBurst");
            if (compound.hasKey("lastKnownPos", Constants.NBT.TAG_COMPOUND)) {
                state.lastKnownPos = NBTUtil.getPosFromTag(compound.getCompoundTag("lastKnownPos"));
            }
            if (compound.hasKey("dimension"))
                state.dimension = compound.getInteger("dimension");
            state.isPlayer = compound.getBoolean("isPlayer");
            InfectionManager.restore(uuid, state);
        }
    }

    public static @Nullable HiveMemory findHiveById(
        WorldServer level,
        UUID hiveId
    ) {
        HiveMemory hive = findRecord(level, hiveId);

        for (int move = 0; move < MAX_MOVES && hive != null && hive.isAbandoned(); move++) {
            hive = findRecord(level, hive.migration().getSuccessor());
        }

        return hive;
    }

    public static @Nullable HiveMemory findRecord(
        WorldServer level,
        @Nullable UUID hiveId
    ) {
        OvomorphosisSavedData data = get(level);

        List<HiveMemory> dimensionHives =
            data.hives.get(level.provider.getDimension());

        if (dimensionHives == null)
            return null;

        for (HiveMemory hive : dimensionHives) {
            if (hive.getHiveId().equals(hiveId))
                return hive;
        }

        return null;
    }
}
