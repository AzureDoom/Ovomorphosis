package mod.azure.ovomorphosis.ai.util;

import com.azure.azurecortex.util.McCompat;
import com.google.common.collect.ImmutableList;
import mod.azure.azurelib.util.math.Mth;
import net.minecraft.block.state.IBlockState;
import net.minecraft.entity.Entity;
import net.minecraft.entity.EntityLivingBase;
import net.minecraft.init.Blocks;
import net.minecraft.nbt.NBTTagCompound;
import net.minecraft.nbt.NBTTagList;
import net.minecraft.nbt.NBTUtil;
import net.minecraft.util.math.AxisAlignedBB;
import net.minecraft.util.math.BlockPos;
import net.minecraft.world.World;
import net.minecraft.world.WorldServer;
import net.minecraft.world.chunk.Chunk;
import net.minecraft.world.chunk.storage.ExtendedBlockStorage;
import net.minecraftforge.common.util.Constants;

import java.util.*;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Random;
import javax.annotation.Nullable;

import mod.azure.ovomorphosis.CommonMod;
import mod.azure.ovomorphosis.ai.hive.HiveBuilder;
import mod.azure.ovomorphosis.ai.hive.HiveGrudges;
import mod.azure.ovomorphosis.ai.hive.HiveMigration;
import mod.azure.ovomorphosis.ai.hive.HivePlanner;
import mod.azure.ovomorphosis.ai.hive.HiveRaid;
import mod.azure.ovomorphosis.ai.hive.HiveSection;
import mod.azure.ovomorphosis.ai.hive.HiveTerrain;
import mod.azure.ovomorphosis.ai.hive.HostQuota;
import mod.azure.ovomorphosis.ai.hive.LossMemory;
import mod.azure.ovomorphosis.compat.block.ProtectedBlocks;
import mod.azure.ovomorphosis.config.OvomorphosisConfig;
import mod.azure.ovomorphosis.entities.chestburster.ChestbursterEntity;
import mod.azure.ovomorphosis.entities.facehugger.FacehuggerEntity;
import mod.azure.ovomorphosis.entities.ovomorph.OvomorphEntity;
import mod.azure.ovomorphosis.entities.runner.RunnerEntity;
import mod.azure.ovomorphosis.entities.xenomorph.XenomorphEntity;
import mod.azure.ovomorphosis.infection.EggmorphTracker;
import mod.azure.ovomorphosis.infection.InfectionManager;
import mod.azure.ovomorphosis.registry.BlockRegistry;
import mod.azure.ovomorphosis.util.GriefingRules;
import mod.azure.ovomorphosis.util.LightLevels;
import mod.azure.ovomorphosis.util.MobUtils;
import mod.azure.ovomorphosis.util.ModTags;

public final class HiveMemory {

    private UUID hiveId = UUID.randomUUID();

    private static final int MAX_ENTRIES = 256;

    private static final int MISS_THRESHOLD = 8;

    private static final String NBT_KEY = "pos";

    private final Deque<BlockPos> ownedWebCrosses =
        new ArrayDeque<>();

    public UUID getHiveId() {
        return hiveId;
    }

    private int missCount = 0;

    private BlockPos domeCenter = null;

    private boolean domeComplete = false;

    private int structureBlockCount = 0;

    private boolean everHadStructure = false;

    private static final int PLAN_RETRY_TICKS = 600;

    private static final int MAX_PARALLEL_TUNNELS = 3;

    private final List<HiveSection> sections = new ArrayList<>();

    private final Map<HiveSection, HiveBuilder> builders = new HashMap<>();

    private long nextPlanTime = 0L;

    private static final int CACHE_STAGE = 4;

    private static final int STORAGE_RETRY_TICKS = 1200;

    private static final int OUTPOST_EGGS = 2;

    private static final int OUTPOST_POPULATION = 3;

    private final Map<UUID, BlockPos> posts = new HashMap<>();

    private final HostQuota hosts = new HostQuota();

    private long storageFullUntil = 0L;

    public List<HiveSection> getSections() {
        return Collections.unmodifiableList(sections);
    }

    public boolean hasSection(HiveSection.Kind kind) {
        return countSections(kind) > 0;
    }

    public int countSections(HiveSection.Kind kind) {
        int count = 0;
        for (HiveSection section : sections) {
            if (section.kind() == kind) {
                count++;
            }
        }
        return count;
    }

    public boolean isPlannedInterior(BlockPos pos) {
        for (HiveSection section : sections) {
            if (section.isInterior(pos)) {
                return true;
            }
        }
        return false;
    }

    public boolean hasEverHadStructure() {
        return everHadStructure;
    }

    public boolean hasRoomForStructure() {
        int limit = CommonMod.getConfig().maxHiveStructureBlocks;
        return limit <= 0 || structureBlockCount < limit;
    }

    public boolean hasBuildWork(long gameTime) {
        if (outpost || !hasRoomForStructure()) {
            return false;
        }

        return !domeComplete
            || !availableSections().isEmpty()
            || gameTime >= nextPlanTime && countSections(HiveSection.Kind.TUNNEL) < HivePlanner.MAX_TUNNELS;
    }

    public boolean isFounding(long gameTime) {
        return !domeComplete && hasRoomForStructure()
            && (gameTime >= nextPlanTime || !availableSections().isEmpty());
    }

    public @Nullable HiveBuilder claimBuilder(WorldServer level, BlockPos worker, Random random) {
        if (outpost || !migration.maySettle(this, worker, level.getTotalWorldTime())) {
            return null;
        }

        List<HiveSection> available = availableSections();

        if (available.size() < wantedSections() && level.getTotalWorldTime() >= nextPlanTime) {
            List<HiveSection> planned = HivePlanner.plan(level, this, worker, random);

            if (planned.isEmpty()) {
                nextPlanTime = level.getTotalWorldTime() + PLAN_RETRY_TICKS;
            } else {
                sections.addAll(planned);
                available = availableSections();
            }
        }

        HiveSection nearest = null;
        double nearestDistance = Double.MAX_VALUE;

        for (HiveSection section : available) {
            double distance = section.workFront().distanceSq(worker);

            if (distance < nearestDistance) {
                nearestDistance = distance;
                nearest = section;
            }
        }

        return nearest == null ? null : builders.computeIfAbsent(nearest, HiveBuilder::new);
    }

    public void finishSection(HiveSection section) {
        builders.remove(section);

        if (section.kind() == HiveSection.Kind.CHAMBER) {
            domeComplete = true;
        }
    }

    private int wantedSections() {
        return domeComplete ? Mth.clamp(xenoCount / 2, 1, MAX_PARALLEL_TUNNELS) : 1;
    }

    private List<HiveSection> availableSections() {
        ArrayList<HiveSection> available = new ArrayList<HiveSection>();

        for (int i = 0; i < sections.size(); i++) {
            HiveSection section = sections.get(i);
            boolean ready = i == 0
                || section.kind() == HiveSection.Kind.TUNNEL
                || sections.get(i - 1).isFinished();

            if (ready && !section.isFinished()) {
                available.add(section);
            }
        }

        return available;
    }

    private Optional<HiveSection> mainChamber() {
        return sections.stream().filter(section -> section.kind() == HiveSection.Kind.CHAMBER).findFirst();
    }

    private static final int MAX_VENT_ENTRIES = 128;

    private static final double VENT_LINK_RADIUS = 16.0D;

    private static final double VENT_TRAVERSAL_COST = 20.0D;

    private static final double VENT_DETOUR_ALLOWANCE = 1.9D;

    private static final double MAX_VENT_DETOUR = 24.0D;

    private static final double MIN_VENT_PROGRESS = 12.0D;

    private final Map<BlockPos, HiveVentNode> ventNodes = new LinkedHashMap<>();

    public static final class VentRoute {

        private final BlockPos entrance;

        private final BlockPos exit;

        public VentRoute(BlockPos entrance, BlockPos exit) {
            this.entrance = entrance;
            this.exit = exit;
        }

        public BlockPos entrance() {
            return entrance;
        }

        public BlockPos exit() {
            return exit;
        }
    }

    public void registerVentBlock(BlockPos pos) {
        BlockPos immutable = pos.toImmutable();
        if (ventNodes.containsKey(immutable) || ventNodes.size() >= MAX_VENT_ENTRIES)
            return;

        ventNodes.put(immutable, new HiveVentNode(immutable, ImmutableList.of(), 0L, false));
        everHadStructure = true;
        relinkVentCluster(immutable);
    }

    public void unregisterVentBlock(BlockPos pos) {
        if (ventNodes.remove(pos.toImmutable()) != null) {
            relinkAllVentClusters();
        }
    }

    public boolean syncVentBlocksNear(World level, BlockPos origin, int radius) {
        int verticalRadius = Math.min(radius, 6);
        BlockPos from = origin.add(-radius, -verticalRadius, -radius);
        BlockPos to = origin.add(radius, verticalRadius, radius);
        boolean foundAny = false;

        for (int chunkX = from.getX() >> 4; chunkX <= to.getX() >> 4; chunkX++) {
            for (int chunkZ = from.getZ() >> 4; chunkZ <= to.getZ() >> 4; chunkZ++) {
                Chunk chunk = level.getChunkProvider().getLoadedChunk(chunkX, chunkZ);

                if (chunk == null) {
                    continue;
                }

                for (int sectionY = from.getY() >> 4; sectionY <= to.getY() >> 4; sectionY++) {
                    foundAny |= syncVentSection(chunk, chunkX, sectionY, chunkZ, from, to);
                }
            }
        }

        return foundAny;
    }

    private boolean syncVentSection(
        Chunk chunk,
        int chunkX,
        int sectionY,
        int chunkZ,
        BlockPos from,
        BlockPos to
    ) {
        ExtendedBlockStorage[] sections = chunk.getBlockStorageArray();

        if (sectionY < 0 || sectionY >= sections.length) {
            return false;
        }

        ExtendedBlockStorage section = sections[sectionY];

        if (section == null || section.isEmpty()) {
            return false;
        }

        BlockPos.MutableBlockPos mutable = new BlockPos.MutableBlockPos();
        boolean foundAny = false;

        for (int x = Math.max(from.getX(), chunkX << 4); x <= Math.min(to.getX(), (chunkX << 4) + 15); x++) {
            for (int z = Math.max(from.getZ(), chunkZ << 4); z <= Math.min(to.getZ(), (chunkZ << 4) + 15); z++) {
                for (
                    int y = Math.max(from.getY(), sectionY << 4); y <= Math.min(to.getY(), (sectionY << 4) + 15); y++
                ) {
                    if (
                        ModTags.VENT_BLOCKS.contains(section.get(x & 15, y & 15, z & 15))
                            && ventNodes.size() < MAX_VENT_ENTRIES && !ventNodes.containsKey(mutable.setPos(x, y, z))
                    ) {
                        registerVentBlock(mutable);
                        foundAny = true;
                    }
                }
            }
        }

        return foundAny;
    }

    private void relinkVentCluster(BlockPos seed) {
        double radiusSq = VENT_LINK_RADIUS * VENT_LINK_RADIUS;

        ArrayList<BlockPos> component = createComponent(seed, radiusSq);

        for (BlockPos pos : component) {
            ArrayList<BlockPos> others = new ArrayList<BlockPos>(component.size() - 1);
            for (BlockPos other : component) {
                if (!other.equals(pos))
                    others.add(other);
            }

            HiveVentNode existing = ventNodes.get(pos);
            if (existing != null) {
                ventNodes.put(pos, existing.withLinkedExits(others));
            }
        }
    }

    private ArrayList<BlockPos> createComponent(BlockPos seed, double radiusSq) {
        ArrayList<BlockPos> component = new ArrayList<BlockPos>();
        HashSet<BlockPos> visited = new HashSet<BlockPos>();
        ArrayDeque<BlockPos> queue = new ArrayDeque<BlockPos>();
        queue.add(seed);
        visited.add(seed);

        while (!queue.isEmpty()) {
            BlockPos current = queue.poll();
            component.add(current);

            for (BlockPos candidate : ventNodes.keySet()) {
                if (visited.contains(candidate))
                    continue;
                if (current.distanceSq(candidate) <= radiusSq) {
                    visited.add(candidate);
                    queue.add(candidate);
                }
            }
        }
        return component;
    }

    private void relinkAllVentClusters() {
        HashSet<BlockPos> pending = new HashSet<>(ventNodes.keySet());

        while (!pending.isEmpty()) {
            BlockPos seed = pending.iterator().next();
            relinkVentCluster(seed);

            HiveVentNode node = ventNodes.get(seed);
            if (node != null) {
                node.linkedExits().forEach(pending::remove);
            }
            pending.remove(seed);
        }
    }

    public void evictStaleVentBlocks(World level) {
        boolean removedAny = ventNodes.keySet()
            .removeIf(
                pos -> level.isBlockLoaded(pos) && !ModTags.VENT_BLOCKS.contains(level.getBlockState(pos))
            );
        if (removedAny) {
            relinkAllVentClusters();
        }
    }

    public void markVentUsed(BlockPos pos, long tick) {
        HiveVentNode node = ventNodes.get(pos);
        if (node != null) {
            ventNodes.put(pos, node.withLastUsedTick(tick));
        }
    }

    public void setVentBlocked(BlockPos pos, boolean blocked) {
        HiveVentNode node = ventNodes.get(pos);
        if (node != null) {
            ventNodes.put(pos, node.withBlocked(blocked));
        }
    }

    public Optional<VentRoute> findVentShortcut(World level, BlockPos from, BlockPos to) {
        if (ventNodes.isEmpty())
            return Optional.empty();

        double direct = Math.sqrt(from.distanceSq(to));
        BlockPos bestEntrance = null;
        BlockPos bestExit = null;
        double bestTotal = direct * VENT_DETOUR_ALLOWANCE;

        for (Map.Entry<BlockPos, HiveVentNode> entry : ventNodes.entrySet()) {
            BlockPos entrance = entry.getKey();
            HiveVentNode node = entry.getValue();

            if (node.blocked() || node.linkedExits().isEmpty())
                continue;
            double distToEntrance = Math.sqrt(from.distanceSq(entrance));
            if (distToEntrance >= bestTotal || distToEntrance > MAX_VENT_DETOUR)
                continue;
            if (!isStandingVent(level, entrance))
                continue;

            for (BlockPos exit : node.linkedExits()) {
                HiveVentNode exitNode = ventNodes.get(exit);
                if (exitNode == null || exitNode.blocked())
                    continue;
                if (!isStandingVent(level, exit))
                    continue;

                double remaining = Math.sqrt(exit.distanceSq(to));

                if (remaining > direct - MIN_VENT_PROGRESS)
                    continue;

                double total = distToEntrance + VENT_TRAVERSAL_COST + remaining;
                if (total < bestTotal) {
                    bestTotal = total;
                    bestEntrance = entrance;
                    bestExit = exit;
                }
            }
        }

        return bestEntrance == null ? Optional.empty() : Optional.of(new VentRoute(bestEntrance, bestExit));
    }

    private static boolean isStandingVent(World level, BlockPos pos) {
        return level.isBlockLoaded(pos) && ModTags.VENT_BLOCKS.contains(level.getBlockState(pos));
    }

    public List<BlockPos> getVentExits(BlockPos vent) {
        HiveVentNode node = ventNodes.get(vent);
        return node == null ? ImmutableList.of() : node.linkedExits();
    }

    public Collection<BlockPos> getVentPositions() {
        return Collections.unmodifiableSet(ventNodes.keySet());
    }

    public Collection<BlockPos> getVentPositionsNear(BlockPos origin, double maxRange) {
        double maxRangeSq = maxRange * maxRange;
        List<BlockPos> result = new ArrayList<>();
        for (BlockPos pos : ventNodes.keySet()) {
            if (origin.distanceSq(pos) <= maxRangeSq) {
                result.add(pos);
            }
        }
        return result;
    }

    public void trackOwnedWebCross(BlockPos pos) {
        if (ownedWebCrosses.contains(pos))
            return;

        if (ownedWebCrosses.size() >= MAX_ENTRIES) {
            ownedWebCrosses.pollFirst();
        }

        ownedWebCrosses.addLast(pos.toImmutable());
    }

    public Optional<BlockPos> getDomeCenter() {
        return Optional.ofNullable(domeCenter);
    }

    public void claimDomeCenter(BlockPos pos) {
        if (domeCenter == null) {
            domeCenter = pos.toImmutable();
        }
    }

    public void moveDomeCenter(BlockPos pos) {
        domeCenter = pos.toImmutable();
    }

    private static final int CENTER_SEARCH_RADIUS = 12;

    private static final int CENTER_SEARCH_VERTICAL_RADIUS = 6;

    private static final int CENTER_HEADROOM = 3;

    public static BlockPos resolveOpenCenter(World level, BlockPos preferred) {
        BlockPos immutablePreferred = preferred.toImmutable();

        if (isOpenEnoughForCenter(level, immutablePreferred))
            return immutablePreferred;

        BlockPos best = null;
        double bestDistSq = Double.MAX_VALUE;

        for (int x = -CENTER_SEARCH_RADIUS; x <= CENTER_SEARCH_RADIUS; x++) {
            for (int y = -CENTER_SEARCH_VERTICAL_RADIUS; y <= CENTER_SEARCH_VERTICAL_RADIUS; y++) {
                for (int z = -CENTER_SEARCH_RADIUS; z <= CENTER_SEARCH_RADIUS; z++) {
                    BlockPos candidate = immutablePreferred.add(x, y, z);

                    if (!isOpenEnoughForCenter(level, candidate))
                        continue;

                    double distSq = candidate.distanceSq(immutablePreferred);
                    if (distSq < bestDistSq) {
                        bestDistSq = distSq;
                        best = candidate.toImmutable();
                    }
                }
            }
        }

        return best != null ? best : immutablePreferred;
    }

    private static boolean isOpenEnoughForCenter(World level, BlockPos pos) {
        for (int y = 0; y < CENTER_HEADROOM; y++) {
            BlockPos check = pos.up(y);
            IBlockState state = level.getBlockState(check);

            if (state.getMaterial().isReplaceable())
                continue;

            if (ProtectedBlocks.hardness(state, level, check) < 0f)
                return false;
        }
        return true;
    }

    public static void ensureCenterClear(WorldServer level, BlockPos center, Entity worker) {
        if (
            !HiveTerrain.isOpen(level, center) && HiveTerrain.isDiggable(level, center)
                && GriefingRules.canEntityGrief(level, worker)
        ) {
            level.setBlockState(center, Blocks.AIR.getDefaultState());
        }
    }

    public boolean isDomeComplete() {
        return domeComplete;
    }

    public void incrementStructureBlockCount() {
        structureBlockCount++;
        everHadStructure = true;
        migration.trackStructure(structureBlockCount);
    }

    public void decrementStructureBlockCount() {
        if (structureBlockCount > 0) {
            structureBlockCount--;
        }
    }

    public int getStructureBlockCount() {
        return structureBlockCount;
    }

    public boolean isFullyDestroyed() {
        return everHadStructure && structureBlockCount <= 0 && ventNodes.isEmpty();
    }

    private static final double NEEDS_SCAN_RADIUS = 64.0D;

    private static final long NEEDS_RECOMPUTE_INTERVAL_TICKS = 100L;

    private static final int LIGHT_SAMPLE_LIMIT = 8;

    private static final int FEW_HOSTS_THRESHOLD = 2;

    private static final int HOST_SURPLUS_THRESHOLD = 4;

    private static final int LITTLE_RESIN_THRESHOLD = 6;

    private static final int ILLUMINATED_THRESHOLD = 8;

    private static final int CROWDED_POPULATION_THRESHOLD = 6;

    private static final int THRIVING_XENO_THRESHOLD = 3;

    private static final int SUSTAINED_ATTACK_THRESHOLD = 3;

    private static final int THREAT_FRESH_WINDOW_TICKS = 600;

    private static final int MAX_THREAT_RECORDS = 12;

    private int xenoCount = 0;

    private int ovomorphCount = 0;

    private int restrainedHostCount = 0;

    private int hiveLightLevel = 0;

    private static final long NEVER_COUNTED = Long.MIN_VALUE;

    private static final int DIAGNOSTICS_INTERVAL_TICKS = 1200;

    private long needsRecomputedAtTick = NEVER_COUNTED;

    private long nextDiagnosticsTick;

    public static final class ThreatRecord {

        private final BlockPos pos;

        private final long tick;

        public ThreatRecord(BlockPos pos, long tick) {
            this.pos = pos;
            this.tick = tick;
        }

        public BlockPos pos() {
            return pos;
        }

        public long tick() {
            return tick;
        }
    }

    private final Deque<ThreatRecord> recentThreats = new ArrayDeque<>();

    private final LossMemory losses = new LossMemory();

    private final HiveRaid raid = new HiveRaid();

    private final HiveGrudges grudges = new HiveGrudges();

    private final HiveMigration migration = new HiveMigration();

    private boolean outpost;

    public static final class BreachRecord {

        private final BlockPos pos;

        private final long tick;

        public BreachRecord(BlockPos pos, long tick) {
            this.pos = pos;
            this.tick = tick;
        }

        public BlockPos pos() {
            return pos;
        }

        public long tick() {
            return tick;
        }
    }

    private static final int MAX_PENDING_BREACHES = 32;

    private static final double BREACH_MAX_DIST_FROM_CENTER = 13.0D;

    private final Deque<BreachRecord> pendingBreaches = new ArrayDeque<>();

    public enum NestMaturity {

        HATCHLING,

        GROWING,

        ESTABLISHED,

        THRIVING
    }

    public boolean recomputeNeedsIfDue(World level, long currentTick, Entity worker) {
        if (domeCenter == null)
            return false;

        boolean counted = needsRecomputedAtTick != NEVER_COUNTED;
        long age = counted ? currentTick - needsRecomputedAtTick : -1L;

        if (counted && age >= 0L && age < NEEDS_RECOMPUTE_INTERVAL_TICKS)
            return false;

        needsRecomputedAtTick = currentTick;

        boolean centerRepaired = revalidateDomeCenterIfNeeded(level, worker);

        AxisAlignedBB aabb = new AxisAlignedBB(McCompat.atCenterOf(domeCenter), McCompat.atCenterOf(domeCenter)).grow(
            (NEEDS_SCAN_RADIUS * 2) * 0.5D
        );

        xenoCount = level.getEntitiesWithinAABB(XenomorphEntity.class, aabb).size();
        ovomorphCount = level.getEntitiesWithinAABB(OvomorphEntity.class, aabb).size();
        restrainedHostCount = EggmorphTracker.countActiveNear(level, domeCenter, NEEDS_SCAN_RADIUS);
        hosts.updateCensus(takeCensus(level, aabb));
        hiveLightLevel = computeHiveLightLevel(level);

        evictStaleThreats(currentTick);
        logDiagnostics(currentTick, age);

        return centerRepaired;
    }

    private void logDiagnostics(long currentTick, long previousCensusAge) {
        if (!CommonMod.getConfig().hiveDiagnostics || currentTick < nextDiagnosticsTick) {
            return;
        }

        nextDiagnosticsTick = currentTick + DIAGNOSTICS_INTERVAL_TICKS;
        CommonMod.LOGGER.info(
            "Hive {} at {}: previous census {} ticks ago, {} xenomorphs, {} eggs, {} restrained hosts, {} resin blocks, "
                + "{} sections to build, {} vents, {} breaches, nest {}",
            hiveId,
            domeCenter,
            previousCensusAge,
            xenoCount,
            ovomorphCount,
            restrainedHostCount,
            structureBlockCount,
            availableSections().size(),
            ventNodes.size(),
            pendingBreaches.size(),
            domeComplete ? "founded" : "not founded"
        );
    }

    private boolean revalidateDomeCenterIfNeeded(World level, Entity worker) {
        if (domeCenter == null || outpost || !sections.isEmpty() || isOpenEnoughForCenter(level, domeCenter))
            return false;

        if (
            !(level instanceof WorldServer)
                || !GriefingRules.canEntityGrief(((WorldServer) level), worker)
        )
            return false;

        WorldServer serverLevel = (WorldServer) level;

        BlockPos repaired = resolveOpenCenter(level, domeCenter);
        ensureCenterClear(serverLevel, repaired, worker);
        domeCenter = repaired;
        return true;
    }

    private HostQuota.Census takeCensus(World level, AxisAlignedBB area) {
        int runners = 0;
        int growing = 0;
        int readyEggs = 0;
        int looseHuggers = 0;

        for (
            EntityLivingBase entity : level.getEntitiesWithinAABB(EntityLivingBase.class, area, Entity::isEntityAlive)
        ) {
            if (entity instanceof RunnerEntity) {
                runners++;
            } else if (entity instanceof ChestbursterEntity) {
                growing++;
            } else if (entity instanceof OvomorphEntity) {
                OvomorphEntity egg = (OvomorphEntity) entity;
                readyEggs += egg.isReadyToHatch() ? 1 : 0;
            } else if (entity instanceof FacehuggerEntity) {
                FacehuggerEntity facehugger = (FacehuggerEntity) entity;
                looseHuggers += facehugger.isInfertile() || facehugger.isAttachedToHost() ? 0 : 1;
            } else if (TargetingUtils.isFacehuggerAttached(entity) || InfectionManager.isInfected(entity)) {
                if (ModTags.XENOMORPH_HOST.contains(entity)) {
                    growing++;
                } else {
                    runners++;
                }
            }
        }

        return new HostQuota.Census(xenoCount, runners, growing, readyEggs, looseHuggers, restrainedHostCount);
    }

    public Map<UUID, BlockPos> posts() {
        return posts;
    }

    public HostQuota hosts() {
        return hosts;
    }

    public @Nullable HostQuota.Use neededHost(UUID hunter, long tick) {
        EntityLivingBase quarry = raid.getQuarry(hunter);

        if (quarry != null) {
            return useFor(quarry, hunter);
        }

        int hunters = hasBuildWork(tick) ? (xenoCount + 1) / 2 : xenoCount < 4 ? xenoCount : xenoCount - 1;
        return hosts.needed(
            hunter,
            tick,
            eggTarget(),
            populationTarget(),
            Math.max(1, hunters)
        );
    }

    private int eggTarget() {
        OvomorphosisConfig config = CommonMod.getConfig();
        return outpost
            ? Math.min(OUTPOST_EGGS, config.hiveTargetEggs)
            : config.hiveTargetEggs + xenoCount * config.hiveEggsPerXenomorph;
    }

    private int populationTarget() {
        int target = CommonMod.getConfig().hiveTargetPopulation;
        return outpost ? Math.min(OUTPOST_POPULATION, target) : target;
    }

    @SuppressWarnings("deprecation")
    public HostQuota.Use useFor(EntityLivingBase host, UUID hunter) {
        if (!TargetingUtils.isFacehuggerHost(host) || MobUtils.hasBlockingHelmet(host)) {
            return HostQuota.Use.EGGMORPH;
        }

        return hosts.useFor(
            hunter,
            ModTags.XENOMORPH_HOST.contains(host),
            eggTarget(),
            populationTarget()
        );
    }

    public boolean hasEnoughEggs() {
        HostQuota.Census census = hosts.census();
        return census.readyEggs() + census.restrained() >= eggTarget() + CommonMod.getConfig().hiveTargetEggs;
    }

    public boolean canPlaceCache() {
        return mainChamber().filter(chamber -> chamber.stage() >= CACHE_STAGE).isPresent();
    }

    public void markStorageFull(long tick) {
        storageFullUntil = tick + STORAGE_RETRY_TICKS;
    }

    public boolean isStorageFull(long tick) {
        return tick < storageFullUntil;
    }

    private int computeHiveLightLevel(World level) {
        if (domeCenter == null)
            return 0;

        int brightest = LightLevels.at(level, domeCenter);
        int sampled = 0;
        for (BlockPos pos : ownedWebCrosses) {
            if (sampled >= LIGHT_SAMPLE_LIMIT)
                break;
            brightest = Math.max(brightest, LightLevels.at(level, pos));
            sampled++;
        }
        return brightest;
    }

    public int xenoCount() {
        return xenoCount;
    }

    public int ovomorphCount() {
        return ovomorphCount;
    }

    public int restrainedHostCount() {
        return restrainedHostCount;
    }

    public int hiveLightLevel() {
        return hiveLightLevel;
    }

    public boolean hasFewHosts() {
        return restrainedHostCount < FEW_HOSTS_THRESHOLD;
    }

    public boolean hasHostSurplusWithLittleResin() {
        return restrainedHostCount >= HOST_SURPLUS_THRESHOLD
            && getOwnedWebCrosses().size() < LITTLE_RESIN_THRESHOLD;
    }

    public boolean isHeavilyIlluminated() {
        return hiveLightLevel > ILLUMINATED_THRESHOLD;
    }

    public boolean hasRoomToExpand() {
        return countSections(HiveSection.Kind.TUNNEL) < HivePlanner.MAX_TUNNELS;
    }

    public boolean isCrowded() {
        return (xenoCount + ovomorphCount) >= CROWDED_POPULATION_THRESHOLD;
    }

    public void recordThreat(BlockPos pos, long tick) {
        if (recentThreats.size() >= MAX_THREAT_RECORDS) {
            recentThreats.pollFirst();
        }
        recentThreats.addLast(new ThreatRecord(pos.toImmutable(), tick));
    }

    public int recentThreatCount(long currentTick) {
        int count = 0;
        for (ThreatRecord threat : recentThreats) {
            if (currentTick - threat.tick() <= THREAT_FRESH_WINDOW_TICKS)
                count++;
        }
        return count;
    }

    public boolean isUnderSustainedAttack(long currentTick) {
        return recentThreatCount(currentTick) >= SUSTAINED_ATTACK_THRESHOLD;
    }

    public void recordBreach(World level, BlockPos pos) {
        HiveSection chamber = mainChamber().orElse(null);

        if (
            !domeComplete || chamber == null || chamber.isDoorway(pos) || !chamber.isLining(pos)
                || isPlannedInterior(pos)
        ) {
            return;
        }

        BlockPos immutable = pos.toImmutable();
        for (BreachRecord breach : pendingBreaches) {
            if (breach.pos().equals(immutable))
                return;
        }

        if (pendingBreaches.size() >= MAX_PENDING_BREACHES) {
            pendingBreaches.pollFirst();
        }
        pendingBreaches.addLast(new BreachRecord(immutable, level.getTotalWorldTime()));
    }

    public LossMemory losses() {
        return losses;
    }

    public HiveRaid raid() {
        return raid;
    }

    public HiveGrudges grudges() {
        return grudges;
    }

    public HiveMigration migration() {
        return migration;
    }

    public boolean isAbandoned() {
        return migration.getSuccessor() != null;
    }

    public boolean isOutpost() {
        return outpost;
    }

    public void markOutpost() {
        outpost = true;
        domeComplete = true;
    }

    public void forgetBreach(BlockPos pos) {
        pendingBreaches.removeIf(breach -> breach.pos().equals(pos));
    }

    public Optional<BlockPos> findNearestPendingBreach(World level, BlockPos origin, double maxRange) {
        pendingBreaches.removeIf(
            breach -> ModTags.RESIN.contains(level.getBlockState(breach.pos()))
                || ModTags.VENT_BLOCKS.contains(level.getBlockState(breach.pos()))
                || domeCenter == null
                || Math.sqrt(breach.pos().distanceSq(domeCenter)) > BREACH_MAX_DIST_FROM_CENTER
        );

        double maxRangeSqr = maxRange * maxRange;
        BlockPos best = null;
        double bestDistSqr = Double.MAX_VALUE;

        for (BreachRecord breach : pendingBreaches) {
            double distSqr = origin.distanceSq(breach.pos());
            if (distSqr <= maxRangeSqr && distSqr < bestDistSqr) {
                best = breach.pos();
                bestDistSqr = distSqr;
            }
        }

        return Optional.ofNullable(best);
    }

    private void evictStaleThreats(long currentTick) {
        recentThreats.removeIf(threat -> currentTick - threat.tick() > THREAT_FRESH_WINDOW_TICKS);
    }

    public NestMaturity nestMaturity() {
        if (domeCenter == null)
            return NestMaturity.HATCHLING;
        if (!domeComplete)
            return NestMaturity.GROWING;
        if (!hasSection(HiveSection.Kind.TUNNEL) && xenoCount < THRIVING_XENO_THRESHOLD)
            return NestMaturity.ESTABLISHED;
        return NestMaturity.THRIVING;
    }

    public Optional<BlockPos> findNearestDarkOwnedWebCross(
        World level,
        BlockPos origin,
        double maxRange,
        int maxLight
    ) {
        double maxRangeSqr = maxRange * maxRange;

        BlockPos best = null;
        double bestDistSqr = Double.MAX_VALUE;

        for (BlockPos pos : ownedWebCrosses) {
            double distSqr = origin.distanceSq(pos);

            if (distSqr > maxRangeSqr || !level.isBlockLoaded(pos))
                continue;

            if (
                !(level.getBlockState(pos).getBlock() == BlockRegistry.RESIN_WEB_CROSS)
            ) {
                continue;
            }

            if (LightLevels.at(level, pos) > maxLight)
                continue;

            if (distSqr < bestDistSqr) {
                bestDistSqr = distSqr;
                best = pos;
            }
        }

        return Optional.ofNullable(best);
    }

    public Optional<BlockPos> findNearestOwnedWebCross(
        World level,
        BlockPos origin,
        double maxRange
    ) {
        double maxRangeSqr = maxRange * maxRange;

        BlockPos best = null;
        double bestDistSqr = Double.MAX_VALUE;
        int missesThisCall = 0;

        for (BlockPos pos : ownedWebCrosses) {
            double distSqr = origin.distanceSq(pos);

            if (distSqr > maxRangeSqr || !level.isBlockLoaded(pos))
                continue;

            if (
                !(level.getBlockState(pos).getBlock() == BlockRegistry.RESIN_WEB_CROSS)
            ) {
                missesThisCall++;
                continue;
            }

            if (distSqr < bestDistSqr) {
                bestDistSqr = distSqr;
                best = pos;
            }
        }

        missCount += missesThisCall;

        if (missCount >= MISS_THRESHOLD) {
            evictStaleOwnedWebCrosses(level);
            missCount = 0;
        }

        return Optional.ofNullable(best);
    }

    public void evictStaleOwnedWebCrosses(World level) {
        ownedWebCrosses.removeIf(
            pos -> level.isBlockLoaded(pos) && !(level.getBlockState(pos).getBlock() == BlockRegistry.RESIN_WEB_CROSS)
        );
    }

    public NBTTagCompound save() {
        NBTTagCompound tag = new NBTTagCompound();
        tag.setUniqueId("hiveId", hiveId);
        NBTTagList list = new NBTTagList();
        for (BlockPos pos : ownedWebCrosses) {
            NBTTagCompound entry = new NBTTagCompound();
            entry.setTag(NBT_KEY, NBTUtil.createPosTag(pos));
            list.appendTag(entry);
        }

        tag.setTag("blocks", list);

        if (domeCenter != null) {
            tag.setTag("domeCenter", NBTUtil.createPosTag(domeCenter));
        }
        tag.setBoolean("domeComplete", domeComplete);
        tag.setInteger("structureBlockCount", structureBlockCount);
        tag.setBoolean("everHadStructure", everHadStructure);

        NBTTagList sectionList = new NBTTagList();
        for (HiveSection section : sections) {
            sectionList.appendTag(section.save());
        }
        tag.setTag("sections", sectionList);

        tag.setInteger("xenoCount", xenoCount);
        tag.setInteger("ovomorphCount", ovomorphCount);
        tag.setInteger("restrainedHostCount", restrainedHostCount);
        tag.setInteger("hiveLightLevel", hiveLightLevel);
        tag.setLong("needsRecomputedAtTick", needsRecomputedAtTick);

        NBTTagList threatList = new NBTTagList();
        for (ThreatRecord threat : recentThreats) {
            NBTTagCompound entry = new NBTTagCompound();
            entry.setTag("pos", NBTUtil.createPosTag(threat.pos()));
            entry.setLong("tick", threat.tick());
            threatList.appendTag(entry);
        }
        tag.setTag("threats", threatList);

        NBTTagList breachList = new NBTTagList();
        for (BreachRecord breach : pendingBreaches) {
            NBTTagCompound entry = new NBTTagCompound();
            entry.setTag("pos", NBTUtil.createPosTag(breach.pos()));
            entry.setLong("tick", breach.tick());
            breachList.appendTag(entry);
        }
        tag.setTag("breaches", breachList);

        NBTTagList ventList = new NBTTagList();
        for (HiveVentNode node : ventNodes.values()) {
            NBTTagCompound entry = new NBTTagCompound();
            entry.setTag("pos", NBTUtil.createPosTag(node.position()));
            entry.setLong("lastUsed", node.lastUsedTick());
            ventList.appendTag(entry);
        }
        tag.setTag("vents", ventList);

        tag.setTag("losses", losses.save());
        tag.setBoolean("outpost", outpost);
        tag.setTag("grudges", grudges.save());
        migration.save(tag);
        raid.save(tag);

        return tag;
    }

    public static HiveMemory load(NBTTagCompound tag) {
        HiveMemory memory = new HiveMemory();

        if (tag.hasUniqueId("hiveId")) {
            memory.hiveId = tag.getUniqueId("hiveId");
        }

        if (tag.hasKey("blocks", Constants.NBT.TAG_LIST)) {
            NBTTagList list = tag.getTagList("blocks", Constants.NBT.TAG_COMPOUND);

            for (int i = 0; i < list.tagCount(); i++) {
                memory.trackOwnedWebCross(NBTUtil.getPosFromTag(list.getCompoundTagAt(i)));
            }
        }

        if (tag.hasKey("domeCenter")) {
            memory.domeCenter = NBTUtil.getPosFromTag(tag.getCompoundTag("domeCenter")).toImmutable();
        }

        memory.domeComplete =
            tag.getBoolean("domeComplete");

        memory.structureBlockCount =
            tag.getInteger("structureBlockCount");

        memory.everHadStructure =
            tag.getBoolean("everHadStructure");

        if (tag.hasKey("sections", Constants.NBT.TAG_LIST)) {
            NBTTagList sectionList = tag.getTagList("sections", Constants.NBT.TAG_COMPOUND);
            for (int i = 0; i < sectionList.tagCount(); i++) {
                HiveSection section = HiveSection.load(sectionList.getCompoundTagAt(i));
                if (section != null) {
                    memory.sections.add(section);
                }
            }
        }

        memory.outpost = tag.getBoolean("outpost");

        if (
            memory.domeComplete && !memory.outpost && memory.domeCenter != null
                && !memory.hasSection(HiveSection.Kind.CHAMBER)
        ) {
            memory.sections.add(0, HiveSection.finished(HiveSection.Kind.CHAMBER, memory.domeCenter));
        }

        memory.xenoCount = tag.getInteger("xenoCount");
        memory.ovomorphCount = tag.getInteger("ovomorphCount");
        memory.restrainedHostCount = tag.getInteger("restrainedHostCount");
        memory.hiveLightLevel = tag.getInteger("hiveLightLevel");
        memory.needsRecomputedAtTick = tag.getLong("needsRecomputedAtTick");

        if (tag.hasKey("threats", Constants.NBT.TAG_LIST)) {
            NBTTagList threatList = tag.getTagList("threats", Constants.NBT.TAG_COMPOUND);
            for (int i = 0; i < threatList.tagCount(); i++) {
                NBTTagCompound entry = threatList.getCompoundTagAt(i);
                BlockPos pos = NBTUtil.getPosFromTag(entry.getCompoundTag("pos"));
                memory.recentThreats.addLast(new ThreatRecord(pos, entry.getLong("tick")));
            }
        }

        if (tag.hasKey("breaches", Constants.NBT.TAG_LIST)) {
            NBTTagList breachList = tag.getTagList("breaches", Constants.NBT.TAG_COMPOUND);
            for (int i = 0; i < breachList.tagCount(); i++) {
                NBTTagCompound entry = breachList.getCompoundTagAt(i);
                BlockPos pos = NBTUtil.getPosFromTag(entry.getCompoundTag("pos"));
                memory.pendingBreaches.addLast(new BreachRecord(pos, entry.getLong("tick")));
            }
        }

        if (tag.hasKey("vents", Constants.NBT.TAG_LIST)) {
            NBTTagList ventList = tag.getTagList("vents", Constants.NBT.TAG_COMPOUND);
            for (int i = 0; i < ventList.tagCount(); i++) {
                NBTTagCompound entry = ventList.getCompoundTagAt(i);
                BlockPos pos = NBTUtil.getPosFromTag(entry.getCompoundTag("pos"));
                memory.ventNodes.put(pos, new HiveVentNode(pos, ImmutableList.of(), entry.getLong("lastUsed"), false));
            }
            memory.relinkAllVentClusters();
        }

        if (memory.structureBlockCount > 0 || !memory.ventNodes.isEmpty()) {
            memory.everHadStructure = true;
        }

        memory.losses.load(tag, "losses");
        memory.grudges.load(tag, "grudges");
        memory.migration.load(tag);
        memory.migration.trackStructure(memory.structureBlockCount);
        memory.raid.load(tag);

        return memory;
    }

    public Collection<BlockPos> getOwnedWebCrosses() {
        return Collections.unmodifiableCollection(ownedWebCrosses);
    }
}
