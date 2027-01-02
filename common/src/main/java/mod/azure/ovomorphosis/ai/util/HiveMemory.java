package mod.azure.ovomorphosis.ai.util;

import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.NbtUtils;
import net.minecraft.nbt.Tag;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.util.Mth;
import net.minecraft.util.RandomSource;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.*;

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
import mod.azure.ovomorphosis.entities.chestburster.ChestbursterEntity;
import mod.azure.ovomorphosis.entities.facehugger.FacehuggerEntity;
import mod.azure.ovomorphosis.entities.ovomorph.OvomorphEntity;
import mod.azure.ovomorphosis.entities.runner.RunnerEntity;
import mod.azure.ovomorphosis.entities.xenomorph.XenomorphEntity;
import mod.azure.ovomorphosis.infection.EggmorphTracker;
import mod.azure.ovomorphosis.infection.InfectionManager;
import mod.azure.ovomorphosis.registry.BlockRegistry;
import mod.azure.ovomorphosis.services.XenoServices;
import mod.azure.ovomorphosis.util.MobUtils;
import mod.azure.ovomorphosis.util.ModTags;

/**
 * Per-mob cache of known {@code RESIN_WEB_CROSS} positions.
 */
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

    /**
     * Center of the shared hive dome. Claimed once, by whichever xenomorph first attempts to expand the hive with no
     * existing structure recorded; every subsequent {@code BuildHiveAction} activation — by any xenomorph — builds
     * toward this same dome/tunnel network rather than each mob starting its own.
     */
    private BlockPos domeCenter = null;

    /** Once {@code true}, building moves on from the main chamber to tunnels and rooms. */
    private boolean domeComplete = false;

    /**
     * Live count of resin structure blocks (per {@link ModTags#RESIN} — dome shell, tunnels, web crosses; vents are
     * tracked separately via {@link #ventNodes}) currently standing anywhere near this hive. Incremented by
     * {@code AbstractResinBlock#onPlace} and decremented by {@code AbstractResinBlock#onRemove} for every such block
     * attributed to this hive, regardless of who placed or broke it. Never allowed below zero.
     */
    private int structureBlockCount = 0;

    /**
     * Once {@code true}, this hive has had at least one resin structure block or vent block registered to it at some
     * point. Guards {@link #isFullyDestroyed()} so a brand-new hive that simply hasn't built anything yet isn't
     * mistaken for one that was built up and then torn back down to nothing.
     */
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
        var count = 0;
        for (var section : sections) {
            if (section.kind() == kind) {
                count++;
            }
        }
        return count;
    }

    public boolean isPlannedInterior(BlockPos pos) {
        for (var section : sections) {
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
        var limit = CommonMod.getConfig().maxHiveStructureBlocks;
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

    public @Nullable HiveBuilder claimBuilder(ServerLevel level, BlockPos worker, RandomSource random) {
        if (outpost || !migration.maySettle(this, worker, level.getGameTime())) {
            return null;
        }

        var available = availableSections();

        if (available.size() < wantedSections() && level.getGameTime() >= nextPlanTime) {
            var planned = HivePlanner.plan(level, this, worker, random);

            if (planned.isEmpty()) {
                nextPlanTime = level.getGameTime() + PLAN_RETRY_TICKS;
            } else {
                sections.addAll(planned);
                available = availableSections();
            }
        }

        HiveSection nearest = null;
        var nearestDistance = Double.MAX_VALUE;

        for (var section : available) {
            var distance = section.workFront().distSqr(worker);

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
        var available = new ArrayList<HiveSection>();

        for (var i = 0; i < sections.size(); i++) {
            var section = sections.get(i);
            var ready = i == 0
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

    /** Safety cap mirroring {@link #MAX_ENTRIES}; a hive's vent network is expected to stay well under this. */
    private static final int MAX_VENT_ENTRIES = 128;

    /**
     * Transitive linking radius: two vent blocks within this many blocks of each other (directly, or through a chain of
     * other vent blocks each within range of the next) are considered part of the same vent network, and are therefore
     * valid entrance/exit pairs for each other. Deliberately generous relative to block-to-block adjacency since vent
     * blocks placed during hive construction (see {@code HiveBuilder}) won't always end up literally touching.
     */
    private static final double VENT_LINK_RADIUS = 16.0D;

    /**
     * Flat cost added to a vent route's distance estimate, representing the time/risk of the crawl-through itself. This
     * is what the "10 + ventTraversalCost + 12 vs. 80" comparison in {@link #findVentShortcut} actually is — everything
     * else is straight-line distance. Kept modest rather than representing the literal traversal-tick duration
     * ({@code VentTraversalAction}'s own timing is separate) — a cost too close to that duration would make vents
     * mathematically unable to ever win at the shorter distances they're most useful for.
     */
    private static final double VENT_TRAVERSAL_COST = 20.0D;

    private static final double VENT_DETOUR_ALLOWANCE = 1.9D;

    private static final double MAX_VENT_DETOUR = 24.0D;

    private static final double MIN_VENT_PROGRESS = 12.0D;

    private final Map<BlockPos, HiveVentNode> ventNodes = new LinkedHashMap<>();

    /**
     * A found vent shortcut: enter at {@code entrance}, emerge at {@code exit}. Both are guaranteed to be in the same
     * linked network (see {@link #relinkVentCluster}), and were valid, unblocked, live vent blocks at query time.
     */
    public record VentRoute(
        BlockPos entrance,
        BlockPos exit
    ) {}

    /**
     * Records {@code pos} as a vent block belonging to this hive. Safe to call redundantly. Triggers
     * {@link #relinkVentCluster} so the new block (and anything it bridges together) is immediately reflected in
     * {@link #findVentShortcut} results.
     *
     * @param pos the vent block's position (stored as an immutable copy)
     */
    public void registerVentBlock(BlockPos pos) {
        var immutable = pos.immutable();
        if (ventNodes.containsKey(immutable) || ventNodes.size() >= MAX_VENT_ENTRIES)
            return;

        ventNodes.put(immutable, new HiveVentNode(immutable, List.of(), 0L, false));
        everHadStructure = true;
        relinkVentCluster(immutable);
    }

    /**
     * Removes {@code pos} from this hive's known vent blocks (called when a vent block is broken), then re-links the
     * remainder so no stale reference to it lingers in another node's {@link HiveVentNode#linkedExits()}.
     */
    public void unregisterVentBlock(BlockPos pos) {
        if (ventNodes.remove(pos.immutable()) != null) {
            relinkAllVentClusters();
        }
    }

    /**
     * Scans a bounded box around {@code origin} for {@link ModTags#VENT_BLOCKS}-tagged positions not yet known to this
     * hive, and registers any found. This is a safety net for vent blocks that predate/bypass the normal placement hook
     * (e.g. hand-placed before this scan existed, or placed by worldgen/a structure) — ordinarily, placing a tagged
     * vent block registers it immediately via its block class, and this never has anything to find.
     * <p>
     * Bounded to a modest box (not a full sphere) and meant to be called sparingly (gate behind a cooldown) since it is
     * a real block-state scan, not a cheap registry lookup like {@link #findNearestOwnedWebCross}.
     * <p>
     * Callers must mark the owning {@code OvomorphosisSavedData} dirty (e.g.
     * {@code OvomorphosisSavedData.markHiveDirty}) when this returns {@code true} — mutating this object in place
     * doesn't do that on its own, and a discovered vent that's never flushed to disk will appear to work for the rest
     * of the session but silently vanish on reload.
     *
     * @param level  the level to scan
     * @param origin center of the scan box
     * @param radius horizontal radius of the scan box, in blocks; the vertical range is a fixed, smaller band
     * @return {@code true} if at least one new vent block was found and registered
     */
    public boolean syncVentBlocksNear(Level level, BlockPos origin, int radius) {
        var verticalRadius = Math.min(radius, 6);
        var from = origin.offset(-radius, -verticalRadius, -radius);
        var to = origin.offset(radius, verticalRadius, radius);
        var foundAny = false;

        for (var chunkX = from.getX() >> 4; chunkX <= to.getX() >> 4; chunkX++) {
            for (var chunkZ = from.getZ() >> 4; chunkZ <= to.getZ() >> 4; chunkZ++) {
                var chunk = level.getChunkSource().getChunkNow(chunkX, chunkZ);

                if (chunk == null) {
                    continue;
                }

                for (var sectionY = from.getY() >> 4; sectionY <= to.getY() >> 4; sectionY++) {
                    foundAny |= syncVentSection(chunk, chunkX, sectionY, chunkZ, from, to);
                }
            }
        }

        return foundAny;
    }

    private boolean syncVentSection(
        LevelChunk chunk,
        int chunkX,
        int sectionY,
        int chunkZ,
        BlockPos from,
        BlockPos to
    ) {
        var index = chunk.getSectionIndexFromSectionY(sectionY);

        if (index < 0 || index >= chunk.getSections().length) {
            return false;
        }

        var section = chunk.getSections()[index];

        if (section.hasOnlyAir() || !section.maybeHas(state -> state.is(ModTags.VENT_BLOCKS))) {
            return false;
        }

        var mutable = new BlockPos.MutableBlockPos();
        var foundAny = false;

        for (var x = Math.max(from.getX(), chunkX << 4); x <= Math.min(to.getX(), (chunkX << 4) + 15); x++) {
            for (var z = Math.max(from.getZ(), chunkZ << 4); z <= Math.min(to.getZ(), (chunkZ << 4) + 15); z++) {
                for (
                    var y = Math.max(from.getY(), sectionY << 4); y <= Math.min(to.getY(), (sectionY << 4) + 15); y++
                ) {
                    if (
                        section.getBlockState(x & 15, y & 15, z & 15).is(ModTags.VENT_BLOCKS)
                            && ventNodes.size() < MAX_VENT_ENTRIES && !ventNodes.containsKey(mutable.set(x, y, z))
                    ) {
                        registerVentBlock(mutable);
                        foundAny = true;
                    }
                }
            }
        }

        return foundAny;
    }

    /**
     * Recomputes {@link HiveVentNode#linkedExits()} for every vent block transitively within {@link #VENT_LINK_RADIUS}
     * of {@code seed} (i.e. the whole connected network {@code seed} belongs to), so each node's linked-exits list
     * stays an accurate cache rather than going stale as more vent blocks register nearby over time.
     */
    private void relinkVentCluster(BlockPos seed) {
        var radiusSq = VENT_LINK_RADIUS * VENT_LINK_RADIUS;

        var component = createComponent(seed, radiusSq);

        for (var pos : component) {
            var others = new ArrayList<BlockPos>(component.size() - 1);
            for (var other : component) {
                if (!other.equals(pos))
                    others.add(other);
            }

            var existing = ventNodes.get(pos);
            if (existing != null) {
                ventNodes.put(pos, existing.withLinkedExits(others));
            }
        }
    }

    private @NotNull ArrayList<BlockPos> createComponent(BlockPos seed, double radiusSq) {
        var component = new ArrayList<BlockPos>();
        var visited = new HashSet<BlockPos>();
        var queue = new ArrayDeque<BlockPos>();
        queue.add(seed);
        visited.add(seed);

        while (!queue.isEmpty()) {
            var current = queue.poll();
            component.add(current);

            for (var candidate : ventNodes.keySet()) {
                if (visited.contains(candidate))
                    continue;
                if (current.distSqr(candidate) <= radiusSq) {
                    visited.add(candidate);
                    queue.add(candidate);
                }
            }
        }
        return component;
    }

    /** Re-links every currently-known vent network from scratch. Used after a bulk change such as eviction/load. */
    private void relinkAllVentClusters() {
        var pending = new HashSet<>(ventNodes.keySet());

        while (!pending.isEmpty()) {
            var seed = pending.iterator().next();
            relinkVentCluster(seed);

            var node = ventNodes.get(seed);
            if (node != null) {
                node.linkedExits().forEach(pending::remove);
            }
            pending.remove(seed);
        }
    }

    /**
     * Removes vent entries whose live block no longer carries {@link ModTags#VENT_BLOCKS} (broken, replaced, etc.),
     * then re-links the remaining networks so stale entries can't linger in some other node's
     * {@link HiveVentNode#linkedExits()} list.
     */
    public void evictStaleVentBlocks(Level level) {
        var removedAny = ventNodes.keySet()
            .removeIf(
                pos -> level.isLoaded(pos) && !level.getBlockState(pos).is(ModTags.VENT_BLOCKS)
            );
        if (removedAny) {
            relinkAllVentClusters();
        }
    }

    /** Marks {@code pos} as used at {@code tick} — currently informational only (surfaced for future tuning/debug). */
    public void markVentUsed(BlockPos pos, long tick) {
        var node = ventNodes.get(pos);
        if (node != null) {
            ventNodes.put(pos, node.withLastUsedTick(tick));
        }
    }

    /**
     * Marks {@code pos} as temporarily unusable (or usable again) — set by {@code VentTraversalAction} while a player
     * has line of sight on this position, so no mob (this one or another) tries to use a watched vent and make the
     * traversal look like obvious teleportation.
     */
    public void setVentBlocked(BlockPos pos, boolean blocked) {
        var node = ventNodes.get(pos);
        if (node != null) {
            ventNodes.put(pos, node.withBlocked(blocked));
        }
    }

    public Optional<VentRoute> findVentShortcut(Level level, BlockPos from, BlockPos to) {
        if (ventNodes.isEmpty())
            return Optional.empty();

        var direct = Math.sqrt(from.distSqr(to));
        BlockPos bestEntrance = null;
        BlockPos bestExit = null;
        var bestTotal = direct * VENT_DETOUR_ALLOWANCE;

        for (var entry : ventNodes.entrySet()) {
            var entrance = entry.getKey();
            var node = entry.getValue();

            if (node.blocked() || node.linkedExits().isEmpty())
                continue;
            var distToEntrance = Math.sqrt(from.distSqr(entrance));
            if (distToEntrance >= bestTotal || distToEntrance > MAX_VENT_DETOUR)
                continue;
            if (!isStandingVent(level, entrance))
                continue;

            for (var exit : node.linkedExits()) {
                var exitNode = ventNodes.get(exit);
                if (exitNode == null || exitNode.blocked())
                    continue;
                if (!isStandingVent(level, exit))
                    continue;

                var remaining = Math.sqrt(exit.distSqr(to));

                if (remaining > direct - MIN_VENT_PROGRESS)
                    continue;

                var total = distToEntrance + VENT_TRAVERSAL_COST + remaining;
                if (total < bestTotal) {
                    bestTotal = total;
                    bestEntrance = entrance;
                    bestExit = exit;
                }
            }
        }

        return bestEntrance == null ? Optional.empty() : Optional.of(new VentRoute(bestEntrance, bestExit));
    }

    private static boolean isStandingVent(Level level, BlockPos pos) {
        return level.isLoaded(pos) && level.getBlockState(pos).is(ModTags.VENT_BLOCKS);
    }

    public List<BlockPos> getVentExits(BlockPos vent) {
        var node = ventNodes.get(vent);
        return node == null ? List.of() : node.linkedExits();
    }

    public Collection<BlockPos> getVentPositions() {
        return Collections.unmodifiableSet(ventNodes.keySet());
    }

    /** Vent positions known to this hive within {@code maxRange} of {@code origin} — used to place ambient rattle. */
    public Collection<BlockPos> getVentPositionsNear(BlockPos origin, double maxRange) {
        var maxRangeSq = maxRange * maxRange;
        List<BlockPos> result = new ArrayList<>();
        for (var pos : ventNodes.keySet()) {
            if (origin.distSqr(pos) <= maxRangeSq) {
                result.add(pos);
            }
        }
        return result;
    }

    /**
     * Records a single cross-block position. Oldest entry is evicted when the deque is full.
     *
     * @param pos the position to remember (stored as an immutable copy)
     */
    public void trackOwnedWebCross(BlockPos pos) {
        if (ownedWebCrosses.contains(pos))
            return;

        if (ownedWebCrosses.size() >= MAX_ENTRIES) {
            ownedWebCrosses.pollFirst();
        }

        ownedWebCrosses.addLast(pos.immutable());
    }

    /**
     * Returns the shared dome center, if one has been claimed yet.
     *
     * @return the dome center, or empty if no xenomorph has started building yet
     */
    public Optional<BlockPos> getDomeCenter() {
        return Optional.ofNullable(domeCenter);
    }

    /**
     * Claims {@code pos} as the shared dome center. A no-op if a center is already claimed — first claim wins, so all
     * xenomorphs converge on one structure rather than each mob starting its own dome wherever it happens to be.
     *
     * @param pos the candidate center (typically the claiming mob's current position)
     */
    public void claimDomeCenter(BlockPos pos) {
        if (domeCenter == null) {
            domeCenter = pos.immutable();
        }
    }

    public void moveDomeCenter(BlockPos pos) {
        domeCenter = pos.immutable();
    }

    /**
     * Search radius (in blocks, horizontal axes) {@link #resolveOpenCenter} expands outward through when
     * {@code preferred} itself doesn't qualify as a usable dome center.
     */
    private static final int CENTER_SEARCH_RADIUS = 12;

    /** Vertical half-range {@link #resolveOpenCenter} searches, applied both above and below {@code preferred}. */
    private static final int CENTER_SEARCH_VERTICAL_RADIUS = 6;

    /**
     * Vertical clearance, in blocks starting at the candidate position itself, that must all be diggable/replaceable
     * for a position to count as open enough to serve as a dome center. This is what "the center of the dome area"
     * actually needs to mean in practice: not merely a coordinate, but a spot with room to stand in and be reached,
     * rather than one that happens to land inside solid rock or bedrock.
     */
    private static final int CENTER_HEADROOM = 3;

    /**
     * Finds the best available dome-center position at or near {@code preferred}: somewhere with enough open headroom
     * to actually be reached and built around, instead of embedded in solid/unbreakable material. {@code preferred}
     * (typically the claiming mob's own position) is checked first and returned as-is if it already qualifies, since
     * that's the common case; otherwise this searches outward in expanding cubes up to {@link #CENTER_SEARCH_RADIUS}
     * for the closest qualifying position. If nothing in range qualifies (e.g. the whole area is solid bedrock), falls
     * back to {@code preferred} itself rather than failing outright.
     *
     * @param level     the level to check block state against
     * @param preferred the candidate center to prefer
     * @return the chosen center, as an immutable position
     */
    public static BlockPos resolveOpenCenter(Level level, BlockPos preferred) {
        var immutablePreferred = preferred.immutable();

        if (isOpenEnoughForCenter(level, immutablePreferred))
            return immutablePreferred;

        BlockPos best = null;
        var bestDistSq = Double.MAX_VALUE;

        for (var x = -CENTER_SEARCH_RADIUS; x <= CENTER_SEARCH_RADIUS; x++) {
            for (var y = -CENTER_SEARCH_VERTICAL_RADIUS; y <= CENTER_SEARCH_VERTICAL_RADIUS; y++) {
                for (var z = -CENTER_SEARCH_RADIUS; z <= CENTER_SEARCH_RADIUS; z++) {
                    var candidate = immutablePreferred.offset(x, y, z);

                    if (!isOpenEnoughForCenter(level, candidate))
                        continue;

                    var distSq = candidate.distSqr(immutablePreferred);
                    if (distSq < bestDistSq) {
                        bestDistSq = distSq;
                        best = candidate.immutable();
                    }
                }
            }
        }

        return best != null ? best : immutablePreferred;
    }

    /**
     * {@code true} if {@code pos} and {@link #CENTER_HEADROOM} blocks directly above it are all either naturally
     * replaceable or otherwise diggable (i.e. not bedrock or another unbreakable block). Guards against a claimed dome
     * center landing somewhere that can never actually be opened up into standable space.
     */
    private static boolean isOpenEnoughForCenter(Level level, BlockPos pos) {
        for (var y = 0; y < CENTER_HEADROOM; y++) {
            var check = pos.above(y);
            var state = level.getBlockState(check);

            if (state.canBeReplaced())
                continue;

            if (state.getDestroySpeed(level, check) < 0f)
                return false;
        }
        return true;
    }

    public static void ensureCenterClear(ServerLevel level, BlockPos center, Entity worker) {
        if (
            !HiveTerrain.isOpen(level, center) && HiveTerrain.isDiggable(level, center)
                && XenoServices.COMMON_REGISTRY.canEntityGrief(level, worker)
        ) {
            level.setBlockAndUpdate(center, Blocks.CAVE_AIR.defaultBlockState());
        }
    }

    /** @return {@code true} once the dome shell is considered fully built and tunnel-building should begin */
    public boolean isDomeComplete() {
        return domeComplete;
    }

    /**
     * Records that a resin structure block was just placed and now belongs to this hive. Called from
     * {@code AbstractResinBlock#onPlace} for every non-vent {@link ModTags#RESIN} block attributed to this hive.
     */
    public void incrementStructureBlockCount() {
        structureBlockCount++;
        everHadStructure = true;
        migration.trackStructure(structureBlockCount);
    }

    /**
     * Records that a resin structure block belonging to this hive was destroyed. Called from
     * {@code AbstractResinBlock#onRemove}. Floored at zero so an out-of-order or duplicate removal can never make the
     * count go negative.
     */
    public void decrementStructureBlockCount() {
        if (structureBlockCount > 0) {
            structureBlockCount--;
        }
    }

    /**
     * @return the live count of resin structure blocks (dome shell, tunnels, web crosses; vents excluded) currently
     *         standing anywhere near this hive. Used to enforce {@code OvomorphosisConfig#maxHiveStructureBlocks} — a
     *         hard cap on how large a single hive can grow.
     */
    public int getStructureBlockCount() {
        return structureBlockCount;
    }

    /**
     * @return {@code true} once this hive has, at some point, actually had structure ({@link #everHadStructure}), and
     *         every resin structure block and vent it had has since been destroyed — meaning nothing of it remains
     *         standing in the world for a newly created xenomorph to find. Used by
     *         {@code OvomorphosisSavedData#removeHiveIfDestroyed} to drop the hive from save data once this becomes
     *         true, so future xenomorphs can't bind to a hive that no longer physically exists.
     */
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

    /** A single recorded incursion — used to detect repeated attacks on the hive rather than one-off skirmishes. */
    public record ThreatRecord(
        BlockPos pos,
        long tick
    ) {}

    private final Deque<ThreatRecord> recentThreats = new ArrayDeque<>();

    private final LossMemory losses = new LossMemory();

    private final HiveRaid raid = new HiveRaid();

    private final HiveGrudges grudges = new HiveGrudges();

    private final HiveMigration migration = new HiveMigration();

    private boolean outpost;

    /**
     * A single recorded hive breach — a dome-shell resin block that was removed (broken by a player, an explosion,
     * etc.). See {@link #recordBreach}/{@link #findNearestPendingBreach}. Recorded regardless of whether the dome is
     * complete yet, though in practice it matters most post-completion — {@code HiveBuilder} already fills any gap in
     * the shell as a matter of course while the dome is still under construction.
     */
    public record BreachRecord(
        BlockPos pos,
        long tick
    ) {}

    private static final int MAX_PENDING_BREACHES = 32;

    private static final double BREACH_MAX_DIST_FROM_CENTER = 13.0D;

    private final Deque<BreachRecord> pendingBreaches = new ArrayDeque<>();

    /**
     * Coarse lifecycle stage of the hive, derived from its structural completeness and population rather than stored
     * directly — always current, never stale. Used to bias baseline behavior: a {@code HATCHLING} hive should bootstrap
     * population aggressively, while a {@code THRIVING} one has more established territory worth holding.
     */
    public enum NestMaturity {
        /** No dome has been claimed/started yet. */
        HATCHLING,
        /** Dome shell is under construction. */
        GROWING,
        /** Dome complete, but population and tunnel network are still small. */
        ESTABLISHED,
        /** Dome complete, tunnels extending, and population past {@link #THRIVING_XENO_THRESHOLD}. */
        THRIVING
    }

    /**
     * Refreshes {@link #xenoCount}, {@link #ovomorphCount}, {@link #restrainedHostCount}, and {@link #hiveLightLevel}
     * by scanning around the dome center, and re-validates the dome center itself — but only if
     * {@link #NEEDS_RECOMPUTE_INTERVAL_TICKS} have passed since the last refresh. Safe to call every planning cycle
     * from any xenomorph sharing this hive; the throttle is on the shared instance, so many mobs calling this
     * frequently still only triggers one actual scan per interval.
     *
     * @param level       the level to scan (must be the hive's dimension)
     * @param currentTick the current game tick, used both to throttle and to evict stale threat records
     * @return {@code true} if the dome center was moved/re-cleared this call — the caller should mark the owning save
     *         data dirty so the repaired position actually persists
     */
    public boolean recomputeNeedsIfDue(Level level, long currentTick, Entity worker) {
        if (domeCenter == null)
            return false;

        var counted = needsRecomputedAtTick != NEVER_COUNTED;
        var age = counted ? currentTick - needsRecomputedAtTick : -1L;

        if (counted && age >= 0L && age < NEEDS_RECOMPUTE_INTERVAL_TICKS)
            return false;

        needsRecomputedAtTick = currentTick;

        var centerRepaired = revalidateDomeCenterIfNeeded(level, worker);

        var aabb = AABB.ofSize(
            Vec3.atCenterOf(domeCenter),
            NEEDS_SCAN_RADIUS * 2,
            NEEDS_SCAN_RADIUS * 2,
            NEEDS_SCAN_RADIUS * 2
        );

        xenoCount = level.getEntitiesOfClass(XenomorphEntity.class, aabb).size();
        ovomorphCount = level.getEntitiesOfClass(OvomorphEntity.class, aabb).size();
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

    /**
     * Re-checks the claimed {@link #domeCenter} against {@link #isOpenEnoughForCenter} and repairs it in place — via
     * {@link #resolveOpenCenter} and {@link #ensureCenterClear} — if it no longer qualifies. Covers two cases: a center
     * that was persisted before dome-center validation existed (loaded straight off disk by {@link #load} with no
     * checks applied), and one that qualified when claimed but has since been buried again (terrain regen, a player
     * filling it in, etc.). Piggybacks on {@link #recomputeNeedsIfDue}'s existing throttle rather than needing its own
     * cooldown state, since a stale/buried center isn't something that needs checking every single tick.
     *
     * @return {@code true} if the center was actually moved/re-cleared
     */
    private boolean revalidateDomeCenterIfNeeded(Level level, Entity worker) {
        if (domeCenter == null || outpost || !sections.isEmpty() || isOpenEnoughForCenter(level, domeCenter))
            return false;

        if (
            !(level instanceof ServerLevel serverLevel)
                || !XenoServices.COMMON_REGISTRY.canEntityGrief(serverLevel, worker)
        )
            return false;

        var repaired = resolveOpenCenter(level, domeCenter);
        ensureCenterClear(serverLevel, repaired, worker);
        domeCenter = repaired;
        return true;
    }

    private HostQuota.Census takeCensus(Level level, AABB area) {
        var runners = 0;
        var growing = 0;
        var readyEggs = 0;
        var looseHuggers = 0;

        for (var entity : level.getEntitiesOfClass(LivingEntity.class, area, LivingEntity::isAlive)) {
            if (entity instanceof RunnerEntity) {
                runners++;
            } else if (entity instanceof ChestbursterEntity) {
                growing++;
            } else if (entity instanceof OvomorphEntity egg) {
                readyEggs += egg.isReadyToHatch() ? 1 : 0;
            } else if (entity instanceof FacehuggerEntity facehugger) {
                looseHuggers += facehugger.isInfertile() || facehugger.isAttachedToHost() ? 0 : 1;
            } else if (TargetingUtils.isFacehuggerAttached(entity) || InfectionManager.isInfected(entity)) {
                if (entity.getType().is(ModTags.XENOMORPH_HOST)) {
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
        var quarry = raid.getQuarry(hunter);

        if (quarry != null) {
            return useFor(quarry, hunter);
        }

        var hunters = hasBuildWork(tick) ? (xenoCount + 1) / 2 : xenoCount < 4 ? xenoCount : xenoCount - 1;
        return hosts.needed(
            hunter,
            tick,
            eggTarget(),
            populationTarget(),
            Math.max(1, hunters)
        );
    }

    private int eggTarget() {
        var config = CommonMod.getConfig();
        return outpost
            ? Math.min(OUTPOST_EGGS, config.hiveTargetEggs)
            : config.hiveTargetEggs + xenoCount * config.hiveEggsPerXenomorph;
    }

    private int populationTarget() {
        var target = CommonMod.getConfig().hiveTargetPopulation;
        return outpost ? Math.min(OUTPOST_POPULATION, target) : target;
    }

    @SuppressWarnings("deprecation")
    public HostQuota.Use useFor(LivingEntity host, UUID hunter) {
        if (!TargetingUtils.isFacehuggerHost(host) || MobUtils.hasBlockingHelmet(host)) {
            return HostQuota.Use.EGGMORPH;
        }

        return hosts.useFor(
            hunter,
            host.getType().is(ModTags.XENOMORPH_HOST),
            eggTarget(),
            populationTarget()
        );
    }

    public boolean hasEnoughEggs() {
        var census = hosts.census();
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

    private int computeHiveLightLevel(Level level) {
        if (domeCenter == null)
            return 0;

        var brightest = level.getMaxLocalRawBrightness(domeCenter);
        var sampled = 0;
        for (var pos : ownedWebCrosses) {
            if (sampled >= LIGHT_SAMPLE_LIMIT)
                break;
            brightest = Math.max(brightest, level.getMaxLocalRawBrightness(pos));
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

    /** Few hosts currently being converted — the hive should prioritize hunting/capturing over other goals. */
    public boolean hasFewHosts() {
        return restrainedHostCount < FEW_HOSTS_THRESHOLD;
    }

    /**
     * Plenty of hosts already restrained, but not much resin infrastructure to route more captures toward — the hive
     * should prioritize construction (placing resin / expanding) over capturing yet more hosts it has nowhere to put.
     */
    public boolean hasHostSurplusWithLittleResin() {
        return restrainedHostCount >= HOST_SURPLUS_THRESHOLD
            && getOwnedWebCrosses().size() < LITTLE_RESIN_THRESHOLD;
    }

    /** The hive's core has been exposed to enough light that killing light sources should take priority. */
    public boolean isHeavilyIlluminated() {
        return hiveLightLevel > ILLUMINATED_THRESHOLD;
    }

    public boolean hasRoomToExpand() {
        return countSections(HiveSection.Kind.TUNNEL) < HivePlanner.MAX_TUNNELS;
    }

    /**
     * The hive's combined xenomorph + ovomorph population has grown large relative to
     * {@link #CROWDED_POPULATION_THRESHOLD}. Combine with {@link #hasRoomToExpand()} to decide whether the response
     * should be "extend tunnels outward" specifically, versus just generally needing more room.
     */
    public boolean isCrowded() {
        return (xenoCount + ovomorphCount) >= CROWDED_POPULATION_THRESHOLD;
    }

    /**
     * Records a single incursion near the hive (e.g. a hostile target found near hive territory during goal planning).
     * Bounded to {@link #MAX_THREAT_RECORDS}, oldest evicted first — this only needs to answer "has this been happening
     * repeatedly lately", not keep a full history.
     */
    public void recordThreat(BlockPos pos, long tick) {
        if (recentThreats.size() >= MAX_THREAT_RECORDS) {
            recentThreats.pollFirst();
        }
        recentThreats.addLast(new ThreatRecord(pos.immutable(), tick));
    }

    /** @return how many recorded threats are still within {@link #THREAT_FRESH_WINDOW_TICKS} of {@code currentTick} */
    public int recentThreatCount(long currentTick) {
        var count = 0;
        for (var threat : recentThreats) {
            if (currentTick - threat.tick() <= THREAT_FRESH_WINDOW_TICKS)
                count++;
        }
        return count;
    }

    /** The hive has been attacked repeatedly and recently enough that defensive aggression should increase. */
    public boolean isUnderSustainedAttack(long currentTick) {
        return recentThreatCount(currentTick) >= SUSTAINED_ATTACK_THRESHOLD;
    }

    public void recordBreach(Level level, BlockPos pos) {
        var chamber = mainChamber().orElse(null);

        if (
            !domeComplete || chamber == null || chamber.isDoorway(pos) || !chamber.isLining(pos)
                || isPlannedInterior(pos)
        ) {
            return;
        }

        var immutable = pos.immutable();
        for (var breach : pendingBreaches) {
            if (breach.pos().equals(immutable))
                return;
        }

        if (pendingBreaches.size() >= MAX_PENDING_BREACHES) {
            pendingBreaches.pollFirst();
        }
        pendingBreaches.addLast(new BreachRecord(immutable, level.getGameTime()));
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

    /**
     * Prunes any pending breach whose position has since been repaired (now genuinely resin again — see
     * {@link ModTags#RESIN}) or that no longer belongs to the dome-shell band at all (e.g. the dome was reset/moved),
     * then returns whichever remains that's within {@code maxRange} of {@code origin}, if any.
     */
    public Optional<BlockPos> findNearestPendingBreach(Level level, BlockPos origin, double maxRange) {
        pendingBreaches.removeIf(
            breach -> level.getBlockState(breach.pos()).is(ModTags.RESIN)
                || level.getBlockState(breach.pos()).is(ModTags.VENT_BLOCKS)
                || domeCenter == null
                || Math.sqrt(breach.pos().distSqr(domeCenter)) > BREACH_MAX_DIST_FROM_CENTER
        );

        var maxRangeSqr = maxRange * maxRange;
        BlockPos best = null;
        var bestDistSqr = Double.MAX_VALUE;

        for (var breach : pendingBreaches) {
            var distSqr = origin.distSqr(breach.pos());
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

    /**
     * Coarse lifecycle stage derived from structural completeness and population — see {@link NestMaturity}. Recomputed
     * from existing state each call rather than stored, so it's always consistent with the current dome/
     * tunnel/population state without needing separate persistence or invalidation.
     */
    public NestMaturity nestMaturity() {
        if (domeCenter == null)
            return NestMaturity.HATCHLING;
        if (!domeComplete)
            return NestMaturity.GROWING;
        if (!hasSection(HiveSection.Kind.TUNNEL) && xenoCount < THRIVING_XENO_THRESHOLD)
            return NestMaturity.ESTABLISHED;
        return NestMaturity.THRIVING;
    }

    /**
     * Like {@link #findNearestOwnedWebCross}, but additionally requires the candidate to be dark enough to serve as a
     * genuine hideout rather than just "the closest bit of hive". This is what lets low-health retreat logic route a
     * wounded xenomorph toward known cover instead of merely running away — something a vanilla mob's health-based
     * fleeing has no equivalent of, since it has no memory of where its territory's dark spots are.
     * <p>
     * Returns {@code Optional.empty()} if no owned web cross in range meets the darkness threshold; callers should fall
     * back to {@link #findNearestOwnedWebCross} in that case rather than treating this as "no hive nearby at all".
     *
     * @param level    the level to read block/light state from
     * @param origin   the position to search outward from
     * @param maxRange maximum search radius in blocks
     * @param maxLight maximum local raw light level (0-15) a candidate position may have to still count as "dark"
     * @return the nearest sufficiently dark owned web cross within range, if any
     */
    public Optional<BlockPos> findNearestDarkOwnedWebCross(
        Level level,
        BlockPos origin,
        double maxRange,
        int maxLight
    ) {
        var maxRangeSqr = maxRange * maxRange;

        BlockPos best = null;
        var bestDistSqr = Double.MAX_VALUE;

        for (var pos : ownedWebCrosses) {
            var distSqr = origin.distSqr(pos);

            if (distSqr > maxRangeSqr || !level.isLoaded(pos))
                continue;

            if (
                !level.getBlockState(pos)
                    .is(BlockRegistry.RESIN_WEB_CROSS.get())
            ) {
                continue;
            }

            if (level.getMaxLocalRawBrightness(pos) > maxLight)
                continue;

            if (distSqr < bestDistSqr) {
                bestDistSqr = distSqr;
                best = pos;
            }
        }

        return Optional.ofNullable(best);
    }

    public Optional<BlockPos> findNearestOwnedWebCross(
        Level level,
        BlockPos origin,
        double maxRange
    ) {
        var maxRangeSqr = maxRange * maxRange;

        BlockPos best = null;
        var bestDistSqr = Double.MAX_VALUE;
        var missesThisCall = 0;

        for (var pos : ownedWebCrosses) {
            var distSqr = origin.distSqr(pos);

            if (distSqr > maxRangeSqr || !level.isLoaded(pos))
                continue;

            if (
                !level.getBlockState(pos)
                    .is(BlockRegistry.RESIN_WEB_CROSS.get())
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

    public void evictStaleOwnedWebCrosses(Level level) {
        ownedWebCrosses.removeIf(
            pos -> level.isLoaded(pos) && !level.getBlockState(pos).is(BlockRegistry.RESIN_WEB_CROSS.get())
        );
    }

    public CompoundTag save() {
        var tag = new CompoundTag();
        tag.putUUID("hiveId", hiveId);
        var list = new ListTag();
        for (var pos : ownedWebCrosses) {
            var entry = new CompoundTag();
            entry.put(NBT_KEY, NbtUtils.writeBlockPos(pos));
            list.add(entry);
        }

        tag.put("blocks", list);

        if (domeCenter != null) {
            tag.put("domeCenter", NbtUtils.writeBlockPos(domeCenter));
        }
        tag.putBoolean("domeComplete", domeComplete);
        tag.putInt("structureBlockCount", structureBlockCount);
        tag.putBoolean("everHadStructure", everHadStructure);

        var sectionList = new ListTag();
        for (var section : sections) {
            sectionList.add(section.save());
        }
        tag.put("sections", sectionList);

        tag.putInt("xenoCount", xenoCount);
        tag.putInt("ovomorphCount", ovomorphCount);
        tag.putInt("restrainedHostCount", restrainedHostCount);
        tag.putInt("hiveLightLevel", hiveLightLevel);
        tag.putLong("needsRecomputedAtTick", needsRecomputedAtTick);

        var threatList = new ListTag();
        for (var threat : recentThreats) {
            var entry = new CompoundTag();
            entry.put("pos", NbtUtils.writeBlockPos(threat.pos()));
            entry.putLong("tick", threat.tick());
            threatList.add(entry);
        }
        tag.put("threats", threatList);

        var breachList = new ListTag();
        for (var breach : pendingBreaches) {
            var entry = new CompoundTag();
            entry.put("pos", NbtUtils.writeBlockPos(breach.pos()));
            entry.putLong("tick", breach.tick());
            breachList.add(entry);
        }
        tag.put("breaches", breachList);

        var ventList = new ListTag();
        for (var node : ventNodes.values()) {
            var entry = new CompoundTag();
            entry.put("pos", NbtUtils.writeBlockPos(node.position()));
            entry.putLong("lastUsed", node.lastUsedTick());
            ventList.add(entry);
        }
        tag.put("vents", ventList);

        tag.put("losses", losses.save());
        tag.putBoolean("outpost", outpost);
        tag.put("grudges", grudges.save());
        migration.save(tag);
        raid.save(tag);

        return tag;
    }

    public static HiveMemory load(CompoundTag tag) {
        var memory = new HiveMemory();

        if (tag.hasUUID("hiveId")) {
            memory.hiveId = tag.getUUID("hiveId");
        }

        if (tag.contains("blocks", Tag.TAG_LIST)) {
            var list = tag.getList("blocks", Tag.TAG_COMPOUND);

            for (var i = 0; i < list.size(); i++) {
                NbtUtils.readBlockPos(
                    list.getCompound(i),
                    NBT_KEY
                ).ifPresent(memory::trackOwnedWebCross);
            }
        }

        if (tag.contains("domeCenter")) {
            NbtUtils.readBlockPos(tag, "domeCenter")
                .ifPresent(
                    pos -> memory.domeCenter = pos.immutable()
                );
        }

        memory.domeComplete =
            tag.getBoolean("domeComplete");

        memory.structureBlockCount =
            tag.getInt("structureBlockCount");

        memory.everHadStructure =
            tag.getBoolean("everHadStructure");

        if (tag.contains("sections", Tag.TAG_LIST)) {
            var sectionList = tag.getList("sections", Tag.TAG_COMPOUND);
            for (var i = 0; i < sectionList.size(); i++) {
                var section = HiveSection.load(sectionList.getCompound(i));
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
            memory.sections.addFirst(HiveSection.finished(HiveSection.Kind.CHAMBER, memory.domeCenter));
        }

        memory.xenoCount = tag.getInt("xenoCount");
        memory.ovomorphCount = tag.getInt("ovomorphCount");
        memory.restrainedHostCount = tag.getInt("restrainedHostCount");
        memory.hiveLightLevel = tag.getInt("hiveLightLevel");
        memory.needsRecomputedAtTick = tag.getLong("needsRecomputedAtTick");

        if (tag.contains("threats", Tag.TAG_LIST)) {
            var threatList = tag.getList("threats", Tag.TAG_COMPOUND);
            for (var i = 0; i < threatList.size(); i++) {
                var entry = threatList.getCompound(i);
                var pos = NbtUtils.readBlockPos(entry, "pos").orElse(null);
                if (pos == null)
                    continue;
                memory.recentThreats.addLast(new ThreatRecord(pos, entry.getLong("tick")));
            }
        }

        if (tag.contains("breaches", Tag.TAG_LIST)) {
            var breachList = tag.getList("breaches", Tag.TAG_COMPOUND);
            for (var i = 0; i < breachList.size(); i++) {
                var entry = breachList.getCompound(i);
                var pos = NbtUtils.readBlockPos(entry, "pos").orElse(null);
                if (pos == null)
                    continue;
                memory.pendingBreaches.addLast(new BreachRecord(pos, entry.getLong("tick")));
            }
        }

        if (tag.contains("vents", Tag.TAG_LIST)) {
            var ventList = tag.getList("vents", Tag.TAG_COMPOUND);
            for (var i = 0; i < ventList.size(); i++) {
                var entry = ventList.getCompound(i);
                var pos = NbtUtils.readBlockPos(entry, "pos").orElse(null);
                if (pos == null)
                    continue;
                memory.ventNodes.put(pos, new HiveVentNode(pos, List.of(), entry.getLong("lastUsed"), false));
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
