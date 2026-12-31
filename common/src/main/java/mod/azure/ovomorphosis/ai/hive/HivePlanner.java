package mod.azure.ovomorphosis.ai.hive;

import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.tags.BlockTags;
import net.minecraft.util.Mth;
import net.minecraft.util.RandomSource;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.List;

import mod.azure.ovomorphosis.CommonMod;
import mod.azure.ovomorphosis.ai.util.HiveMemory;

public final class HivePlanner {

    public static final int MAX_TUNNELS = 8;

    private static final int EXPOSED_DEPTH = 6;

    private static final int MIN_BURROW_DEPTH = 13;

    private static final int BURROW_ATTEMPTS = 48;

    private static final int MAX_LEVEL_STEPS = 4;

    private static final double MAX_BURROW_TURN = 1.3D;

    private static final double[] BURROW_DETOURS = { 0.0D, 0.35D, -0.35D, 0.7D, -0.7D, 1.05D, -1.05D };

    private static final double RELOCATE_RANGE_SQR = 32.0D * 32.0D;

    private static final double MOVED_RANGE_SQR = 8.0D * 8.0D;

    private static final int SETTLE_DEPTH = 32;

    private static final int SITE_SEARCH_RADIUS = 24;

    private static final int SITE_SEARCH_STEP = 4;

    private static final int SITE_DIRECTIONS = 8;

    private static final int TUNNEL_ATTEMPTS = 14;

    private static final int MIN_TUNNEL_LENGTH = 12;

    private static final int EXTRA_TUNNEL_LENGTH = 24;

    private static final int MIN_TUNNEL_COVER = 5;

    private static final int MAX_SHALLOW_STEPS = 16;

    private static final float LOOP_CHANCE = 0.3F;

    private static final double LOOP_RANGE_SQR = 56.0D * 56.0D;

    private static final double[] DETOURS = { 0.0D, 0.5D, -0.5D, 1.0D, -1.0D, 1.5D, -1.5D };

    private HivePlanner() {}

    public static List<HiveSection> plan(ServerLevel level, HiveMemory hive, BlockPos worker, RandomSource random) {
        if (!hive.isDomeComplete()) {
            return hive.hasSection(HiveSection.Kind.CHAMBER) ? List.of() : planNest(level, hive, worker, random);
        }

        return hive.countSections(HiveSection.Kind.TUNNEL) < MAX_TUNNELS
            ? planBranch(level, hive, random)
            : List.of();
    }

    private static List<HiveSection> planNest(
        ServerLevel level,
        HiveMemory hive,
        BlockPos worker,
        RandomSource random
    ) {
        var center = hive.getDomeCenter().orElse(worker);

        if (hive.hasEverHadStructure() && HiveTerrain.isGrounded(level, center, HiveSection.Kind.CHAMBER)) {
            return List.of(new HiveSection(HiveSection.Kind.CHAMBER, List.of(center)));
        }

        var stranded = !HiveTerrain.isSupported(level, settleOnFloor(level, center));
        var origin = stranded || center.distSqr(worker) > RELOCATE_RANGE_SQR ? worker : center;

        var missing = missingDepth(level, origin);

        if (missing >= EXPOSED_DEPTH) {
            var burrow = planBurrow(level, origin, missing, random);
            var workerMissing = missingDepth(level, worker);

            if (
                burrow.isEmpty() && workerMissing >= EXPOSED_DEPTH
                    && origin.distSqr(worker) > MOVED_RANGE_SQR
            ) {
                burrow = planBurrow(level, worker, workerMissing, random);
            }

            if (!burrow.isEmpty()) {
                hive.moveDomeCenter(burrow.get(burrow.size() - 1).start());
                return burrow;
            }
        }

        var site = findSite(level, origin);

        if (site == null && !origin.equals(worker)) {
            site = findSite(level, worker);
        }

        if (site == null) {
            return List.of();
        }

        hive.moveDomeCenter(site);
        return List.of(new HiveSection(HiveSection.Kind.CHAMBER, List.of(site)));
    }

    private static @Nullable BlockPos findSite(ServerLevel level, BlockPos origin) {
        var here = settleOnFloor(level, HiveMemory.resolveOpenCenter(level, origin));

        if (HiveTerrain.isGrounded(level, here, HiveSection.Kind.CHAMBER)) {
            return here;
        }

        for (var radius = SITE_SEARCH_STEP; radius <= SITE_SEARCH_RADIUS; radius += SITE_SEARCH_STEP) {
            for (var direction = 0; direction < SITE_DIRECTIONS; direction++) {
                var angle = direction * Math.PI * 2.0D / SITE_DIRECTIONS;
                var column = origin.offset(
                    (int) Math.round(Math.cos(angle) * radius),
                    2,
                    (int) Math.round(Math.sin(angle) * radius)
                );

                if (!level.isLoaded(column) || !HiveTerrain.isOpen(level, column)) {
                    continue;
                }

                var site = settleOnFloor(level, column);

                if (HiveTerrain.isGrounded(level, site, HiveSection.Kind.CHAMBER)) {
                    return site;
                }
            }
        }

        return null;
    }

    private static int missingDepth(ServerLevel level, BlockPos origin) {
        var depth = HiveTerrain.depthBelowSurface(level, origin);
        var wanted = CommonMod.getConfig().hiveDepth;
        return depth < EXPOSED_DEPTH ? Math.max(wanted, MIN_BURROW_DEPTH) : Math.max(0, wanted - depth);
    }

    private static List<HiveSection> planBurrow(
        ServerLevel level,
        BlockPos origin,
        int wanted,
        RandomSource random
    ) {
        List<BlockPos> deepest = List.of();

        for (var attempt = 0; attempt < BURROW_ATTEMPTS && fall(deepest) < wanted; attempt++) {
            var entry = settleOnFloor(
                level,
                origin.offset(random.nextInt(9) - 4, 2, random.nextInt(9) - 4)
            );
            var path = descend(level, entry, random.nextDouble() * Math.PI * 2.0D, wanted, random);

            if (fall(path) > fall(deepest)) {
                deepest = path;
            }
        }

        return deepest.isEmpty()
            ? List.of()
            : List.of(
                new HiveSection(HiveSection.Kind.ENTRANCE, deepest),
                new HiveSection(HiveSection.Kind.CHAMBER, List.of(deepest.get(deepest.size() - 1)))
            );
    }

    private static int fall(List<BlockPos> path) {
        return path.isEmpty() ? 0 : path.get(0).getY() - path.get(path.size() - 1).getY();
    }

    private static List<BlockPos> descend(
        ServerLevel level,
        BlockPos entry,
        double direction,
        int wanted,
        RandomSource random
    ) {
        var path = new ArrayList<BlockPos>();

        if (!HiveTerrain.canTunnelThrough(level, entry)) {
            return path;
        }

        path.add(entry);
        var x = entry.getX() + 0.5D;
        var y = entry.getY();
        var z = entry.getZ() + 0.5D;
        var yaw = direction;
        var levelSteps = 0;

        while (fall(path) < wanted) {
            yaw += random.nextGaussian() * 0.08D;
            var landing = random.nextInt(6) == 0 && levelSteps == 0;
            var next = stepDown(level, x, y, z, yaw, direction, landing, levelSteps < MAX_LEVEL_STEPS);

            if (next == null) {
                break;
            }

            levelSteps = next.y() == y ? levelSteps + 1 : 0;
            x = next.x();
            y = next.y();
            z = next.z();
            yaw = next.yaw();
            path.add(BlockPos.containing(x, y, z));
        }

        var shallowest = Math.min(wanted, MIN_BURROW_DEPTH);

        while (
            !path.isEmpty() && (fall(path) < shallowest
                || HiveTerrain.depthBelowSurface(level, path.get(path.size() - 1)) < shallowest
                || !HiveTerrain.canHollowOut(level, path.get(path.size() - 1), HiveSection.Kind.CHAMBER))
        ) {
            path.remove(path.size() - 1);
        }

        return path;
    }

    private static @Nullable Step stepDown(
        ServerLevel level,
        double x,
        int y,
        double z,
        double yaw,
        double direction,
        boolean landing,
        boolean mayStayLevel
    ) {
        for (var rise : landing ? new int[] { 0, -1 } : mayStayLevel ? new int[] { -1, 0 } : new int[] { -1 }) {
            for (var detour : BURROW_DETOURS) {
                var heading = Mth.clamp(yaw + detour, direction - MAX_BURROW_TURN, direction + MAX_BURROW_TURN);
                var stride = 1.0D / Math.max(Math.abs(Math.cos(heading)), Math.abs(Math.sin(heading)));
                var nextX = x + Math.cos(heading) * stride;
                var nextZ = z + Math.sin(heading) * stride;

                if (HiveTerrain.canTunnelThrough(level, BlockPos.containing(nextX, y + rise, nextZ))) {
                    return new Step(nextX, y + rise, nextZ, heading);
                }
            }
        }

        return null;
    }

    private static BlockPos settleOnFloor(ServerLevel level, BlockPos pos) {
        var settled = pos;

        for (var depth = 0; depth < SETTLE_DEPTH; depth++) {
            var below = settled.below();

            if (
                !level.isLoaded(below)
                    || !HiveTerrain.isOpen(level, below) && !level.getBlockState(below).is(BlockTags.LEAVES)
            ) {
                return settled;
            }

            settled = below;
        }

        return pos;
    }

    private static List<HiveSection> planBranch(ServerLevel level, HiveMemory hive, RandomSource random) {
        var hollows = hive.getSections()
            .stream()
            .filter(section -> section.kind().isHollow() && section.isFinished())
            .toList();
        var chamber = hive.getDomeCenter().orElse(null);

        if (chamber == null) {
            return List.of();
        }

        for (var attempt = 0; attempt < TUNNEL_ATTEMPTS; attempt++) {
            var source = hollows.isEmpty() || random.nextInt(3) == 0
                ? new HiveSection(HiveSection.Kind.CHAMBER, List.of(chamber))
                : hollows.get(random.nextInt(hollows.size()));
            var target = random.nextFloat() < LOOP_CHANCE ? findLoopTarget(hollows, source, random) : null;
            var path = wind(level, hive, source, target, random);

            if (path.size() < MIN_TUNNEL_LENGTH) {
                continue;
            }

            var tunnel = new HiveSection(HiveSection.Kind.TUNNEL, path);

            if (
                target != null && path.get(path.size() - 1).distSqr(target.start()) <= square(
                    target.kind().radius() + 1
                )
            ) {
                return List.of(tunnel);
            }

            var room = path.get(path.size() - 1);
            return isClearOfHollows(hive, room, HiveSection.Kind.ROOM.radius() + 2)
                && HiveTerrain.canHollowOut(level, room, HiveSection.Kind.ROOM)
                    ? List.of(tunnel, new HiveSection(HiveSection.Kind.ROOM, List.of(room)))
                    : List.of(tunnel);
        }

        return List.of();
    }

    private static @Nullable HiveSection findLoopTarget(
        List<HiveSection> hollows,
        HiveSection source,
        RandomSource random
    ) {
        var candidates = hollows.stream()
            .filter(
                section -> !section.start().equals(source.start())
                    && section.start().distSqr(source.start()) <= LOOP_RANGE_SQR
            )
            .toList();
        return candidates.isEmpty() ? null : candidates.get(random.nextInt(candidates.size()));
    }

    private static List<BlockPos> wind(
        ServerLevel level,
        HiveMemory hive,
        HiveSection source,
        @Nullable HiveSection target,
        RandomSource random
    ) {
        var center = source.start();
        var yaw = random.nextDouble() * Math.PI * 2.0D;

        if (target != null) {
            yaw = yawTowards(center.getX() + 0.5D, center.getZ() + 0.5D, target.start());
        }

        var edge = source.kind().radius();
        var x = center.getX() + 0.5D + Math.cos(yaw) * edge;
        var z = center.getZ() + 0.5D + Math.sin(yaw) * edge;
        var y = center.getY();
        var length = MIN_TUNNEL_LENGTH + random.nextInt(EXTRA_TUNNEL_LENGTH + 1);
        var limit = target == null ? length : length * 3;
        var path = new ArrayList<BlockPos>();
        var levelSteps = 0;
        var first = BlockPos.containing(x, y, z);

        if (!HiveTerrain.canTunnelThrough(level, first)) {
            return path;
        }

        path.add(first);

        while (path.size() < limit) {
            if (target != null) {
                if (path.get(path.size() - 1).distSqr(target.start()) <= square(target.kind().radius())) {
                    break;
                }

                var turn = yawTowards(x, z, target.start()) - yaw;
                yaw += Math.atan2(Math.sin(turn), Math.cos(turn)) * 0.4D;
            }

            yaw += random.nextGaussian() * 0.18D;
            levelSteps++;
            var climb = 0;

            var shallow = HiveTerrain.depthBelowSurface(level, path.get(path.size() - 1)) <= MIN_TUNNEL_COVER;

            if (shallow) {
                climb = -1;
            } else if (levelSteps >= 2) {
                climb = target == null
                    ? random.nextInt(4) == 0 ? random.nextInt(3) - 1 : 0
                    : Integer.signum(target.start().getY() - y);
            }

            var next = step(level, hive, source, target, x, y, z, yaw, climb, path.size() < MAX_SHALLOW_STEPS);

            if (next == null) {
                break;
            }

            x = next.x();
            z = next.z();
            yaw = next.yaw();

            if (next.y() != y) {
                y = next.y();
                levelSteps = 0;
            }

            path.add(BlockPos.containing(x, y, z));
        }

        return path;
    }

    private record Step(
        double x,
        int y,
        double z,
        double yaw
    ) {}

    private static @Nullable Step step(
        ServerLevel level,
        HiveMemory hive,
        HiveSection source,
        @Nullable HiveSection target,
        double x,
        int y,
        double z,
        double yaw,
        int climb,
        boolean mayBeShallow
    ) {
        for (var detour : DETOURS) {
            var heading = yaw + detour;
            var stride = 1.0D / Math.max(Math.abs(Math.cos(heading)), Math.abs(Math.sin(heading)));
            var nextX = x + Math.cos(heading) * stride;
            var nextZ = z + Math.sin(heading) * stride;

            for (var rise : climb == 0 ? new int[] { 0, -1 } : new int[] { climb, 0 }) {
                var node = BlockPos.containing(nextX, y + rise, nextZ);

                if (isAllowed(level, hive, source, target, node, mayBeShallow)) {
                    return new Step(nextX, y + rise, nextZ, heading);
                }
            }
        }

        return null;
    }

    private static boolean isAllowed(
        ServerLevel level,
        HiveMemory hive,
        HiveSection source,
        @Nullable HiveSection target,
        BlockPos node,
        boolean mayBeShallow
    ) {
        if (!mayBeShallow && HiveTerrain.depthBelowSurface(level, node) < MIN_TUNNEL_COVER) {
            return false;
        }

        for (var section : hive.getSections()) {
            if (!section.kind().isHollow() || target != null && section.start().equals(target.start())) {
                continue;
            }

            var spacing = section.start().equals(source.start()) ? 0 : 2;

            if (node.distSqr(section.start()) < square(section.kind().radius() + spacing)) {
                return false;
            }
        }

        return HiveTerrain.canTunnelThrough(level, node);
    }

    private static boolean isClearOfHollows(HiveMemory hive, BlockPos center, int radius) {
        return hive.getSections()
            .stream()
            .filter(section -> section.kind().isHollow())
            .noneMatch(section -> section.start().distSqr(center) < square(section.kind().radius() + radius));
    }

    private static double yawTowards(double x, double z, BlockPos target) {
        return Math.atan2(target.getZ() + 0.5D - z, target.getX() + 0.5D - x);
    }

    private static double square(int value) {
        return (double) value * value;
    }
}
