package mod.azure.ovomorphosis.ai.hive;

import com.google.common.collect.ImmutableList;
import mod.azure.azurelib.util.math.Mth;
import net.minecraft.block.material.Material;
import net.minecraft.util.math.BlockPos;
import net.minecraft.world.WorldServer;

import java.util.ArrayList;
import java.util.List;
import java.util.Random;
import java.util.stream.Collectors;
import javax.annotation.Nullable;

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

    public static List<HiveSection> plan(WorldServer level, HiveMemory hive, BlockPos worker, Random random) {
        if (!hive.isDomeComplete()) {
            return hive.hasSection(HiveSection.Kind.CHAMBER)
                ? ImmutableList.of()
                : planNest(level, hive, worker, random);
        }

        return hive.countSections(HiveSection.Kind.TUNNEL) < MAX_TUNNELS
            ? planBranch(level, hive, random)
            : ImmutableList.of();
    }

    private static List<HiveSection> planNest(
        WorldServer level,
        HiveMemory hive,
        BlockPos worker,
        Random random
    ) {
        BlockPos center = hive.getDomeCenter().orElse(worker);

        if (hive.hasEverHadStructure() && HiveTerrain.isGrounded(level, center, HiveSection.Kind.CHAMBER)) {
            return ImmutableList.of(new HiveSection(HiveSection.Kind.CHAMBER, ImmutableList.of(center)));
        }

        boolean stranded = !HiveTerrain.isSupported(level, settleOnFloor(level, center));
        BlockPos origin = stranded || center.distanceSq(worker) > RELOCATE_RANGE_SQR ? worker : center;

        int missing = missingDepth(level, origin);

        if (missing >= EXPOSED_DEPTH) {
            List<HiveSection> burrow = planBurrow(level, origin, missing, random);
            int workerMissing = missingDepth(level, worker);

            if (
                burrow.isEmpty() && workerMissing >= EXPOSED_DEPTH
                    && origin.distanceSq(worker) > MOVED_RANGE_SQR
            ) {
                burrow = planBurrow(level, worker, workerMissing, random);
            }

            if (!burrow.isEmpty()) {
                hive.moveDomeCenter(burrow.get(burrow.size() - 1).start());
                return burrow;
            }
        }

        BlockPos site = findSite(level, origin);

        if (site == null && !origin.equals(worker)) {
            site = findSite(level, worker);
        }

        if (site == null) {
            return ImmutableList.of();
        }

        hive.moveDomeCenter(site);
        return ImmutableList.of(new HiveSection(HiveSection.Kind.CHAMBER, ImmutableList.of(site)));
    }

    private static @Nullable BlockPos findSite(WorldServer level, BlockPos origin) {
        BlockPos here = settleOnFloor(level, HiveMemory.resolveOpenCenter(level, origin));

        if (HiveTerrain.isGrounded(level, here, HiveSection.Kind.CHAMBER)) {
            return here;
        }

        for (int radius = SITE_SEARCH_STEP; radius <= SITE_SEARCH_RADIUS; radius += SITE_SEARCH_STEP) {
            for (int direction = 0; direction < SITE_DIRECTIONS; direction++) {
                double angle = direction * Math.PI * 2.0D / SITE_DIRECTIONS;
                BlockPos column = origin.add(
                    (int) Math.round(Math.cos(angle) * radius),
                    2,
                    (int) Math.round(Math.sin(angle) * radius)
                );

                if (!level.isBlockLoaded(column) || !HiveTerrain.isOpen(level, column)) {
                    continue;
                }

                BlockPos site = settleOnFloor(level, column);

                if (HiveTerrain.isGrounded(level, site, HiveSection.Kind.CHAMBER)) {
                    return site;
                }
            }
        }

        return null;
    }

    private static int missingDepth(WorldServer level, BlockPos origin) {
        int depth = HiveTerrain.depthBelowSurface(level, origin);
        int wanted = CommonMod.getConfig().hiveDepth;
        return depth < EXPOSED_DEPTH ? Math.max(wanted, MIN_BURROW_DEPTH) : Math.max(0, wanted - depth);
    }

    private static List<HiveSection> planBurrow(
        WorldServer level,
        BlockPos origin,
        int wanted,
        Random random
    ) {
        List<BlockPos> deepest = ImmutableList.of();

        for (int attempt = 0; attempt < BURROW_ATTEMPTS && fall(deepest) < wanted; attempt++) {
            BlockPos entry = settleOnFloor(
                level,
                origin.add(random.nextInt(9) - 4, 2, random.nextInt(9) - 4)
            );
            List<BlockPos> path = descend(level, entry, random.nextDouble() * Math.PI * 2.0D, wanted, random);

            if (fall(path) > fall(deepest)) {
                deepest = path;
            }
        }

        return deepest.isEmpty()
            ? ImmutableList.of()
            : ImmutableList.of(
                new HiveSection(HiveSection.Kind.ENTRANCE, deepest),
                new HiveSection(HiveSection.Kind.CHAMBER, ImmutableList.of(deepest.get(deepest.size() - 1)))
            );
    }

    private static int fall(List<BlockPos> path) {
        return path.isEmpty() ? 0 : path.get(0).getY() - path.get(path.size() - 1).getY();
    }

    private static List<BlockPos> descend(
        WorldServer level,
        BlockPos entry,
        double direction,
        int wanted,
        Random random
    ) {
        ArrayList<BlockPos> path = new ArrayList<BlockPos>();

        if (!HiveTerrain.canTunnelThrough(level, entry)) {
            return path;
        }

        path.add(entry);
        double x = entry.getX() + 0.5D;
        int y = entry.getY();
        double z = entry.getZ() + 0.5D;
        double yaw = direction;
        int levelSteps = 0;

        while (fall(path) < wanted) {
            yaw += random.nextGaussian() * 0.08D;
            boolean landing = random.nextInt(6) == 0 && levelSteps == 0;
            Step next = stepDown(level, x, y, z, yaw, direction, landing, levelSteps < MAX_LEVEL_STEPS);

            if (next == null) {
                break;
            }

            levelSteps = next.y() == y ? levelSteps + 1 : 0;
            x = next.x();
            y = next.y();
            z = next.z();
            yaw = next.yaw();
            path.add(new BlockPos(x, y, z));
        }

        int shallowest = Math.min(wanted, MIN_BURROW_DEPTH);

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
        WorldServer level,
        double x,
        int y,
        double z,
        double yaw,
        double direction,
        boolean landing,
        boolean mayStayLevel
    ) {
        for (int rise : landing ? new int[] { 0, -1 } : mayStayLevel ? new int[] { -1, 0 } : new int[] { -1 }) {
            for (double detour : BURROW_DETOURS) {
                double heading = Mth.clamp(yaw + detour, direction - MAX_BURROW_TURN, direction + MAX_BURROW_TURN);
                double stride = 1.0D / Math.max(Math.abs(Math.cos(heading)), Math.abs(Math.sin(heading)));
                double nextX = x + Math.cos(heading) * stride;
                double nextZ = z + Math.sin(heading) * stride;

                if (HiveTerrain.canTunnelThrough(level, new BlockPos(nextX, y + rise, nextZ))) {
                    return new Step(nextX, y + rise, nextZ, heading);
                }
            }
        }

        return null;
    }

    private static BlockPos settleOnFloor(WorldServer level, BlockPos pos) {
        BlockPos settled = pos;

        for (int depth = 0; depth < SETTLE_DEPTH; depth++) {
            BlockPos below = settled.down();

            if (
                !level.isBlockLoaded(below)
                    || !HiveTerrain.isOpen(level, below) && level.getBlockState(below).getMaterial() != Material.LEAVES
            ) {
                return settled;
            }

            settled = below;
        }

        return pos;
    }

    private static List<HiveSection> planBranch(WorldServer level, HiveMemory hive, Random random) {
        List<HiveSection> hollows = hive.getSections()
            .stream()
            .filter(section -> section.kind().isHollow() && section.isFinished())
            .collect(Collectors.toList());
        BlockPos chamber = hive.getDomeCenter().orElse(null);

        if (chamber == null) {
            return ImmutableList.of();
        }

        for (int attempt = 0; attempt < TUNNEL_ATTEMPTS; attempt++) {
            HiveSection source = hollows.isEmpty() || random.nextInt(3) == 0
                ? new HiveSection(HiveSection.Kind.CHAMBER, ImmutableList.of(chamber))
                : hollows.get(random.nextInt(hollows.size()));
            HiveSection target = random.nextFloat() < LOOP_CHANCE ? findLoopTarget(hollows, source, random) : null;
            List<BlockPos> path = wind(level, hive, source, target, random);

            if (path.size() < MIN_TUNNEL_LENGTH) {
                continue;
            }

            HiveSection tunnel = new HiveSection(HiveSection.Kind.TUNNEL, path);

            if (
                target != null && path.get(path.size() - 1).distanceSq(target.start()) <= square(
                    target.kind().radius() + 1
                )
            ) {
                return ImmutableList.of(tunnel);
            }

            BlockPos room = path.get(path.size() - 1);
            return isClearOfHollows(hive, room, HiveSection.Kind.ROOM.radius() + 2)
                && HiveTerrain.canHollowOut(level, room, HiveSection.Kind.ROOM)
                    ? ImmutableList.of(tunnel, new HiveSection(HiveSection.Kind.ROOM, ImmutableList.of(room)))
                    : ImmutableList.of(tunnel);
        }

        return ImmutableList.of();
    }

    private static @Nullable HiveSection findLoopTarget(
        List<HiveSection> hollows,
        HiveSection source,
        Random random
    ) {
        List<HiveSection> candidates = hollows.stream()
            .filter(
                section -> !section.start().equals(source.start())
                    && section.start().distanceSq(source.start()) <= LOOP_RANGE_SQR
            )
            .collect(Collectors.toList());
        return candidates.isEmpty() ? null : candidates.get(random.nextInt(candidates.size()));
    }

    private static List<BlockPos> wind(
        WorldServer level,
        HiveMemory hive,
        HiveSection source,
        @Nullable HiveSection target,
        Random random
    ) {
        BlockPos center = source.start();
        double yaw = random.nextDouble() * Math.PI * 2.0D;

        if (target != null) {
            yaw = yawTowards(center.getX() + 0.5D, center.getZ() + 0.5D, target.start());
        }

        int edge = source.kind().radius();
        double x = center.getX() + 0.5D + Math.cos(yaw) * edge;
        double z = center.getZ() + 0.5D + Math.sin(yaw) * edge;
        int y = center.getY();
        int length = MIN_TUNNEL_LENGTH + random.nextInt(EXTRA_TUNNEL_LENGTH + 1);
        int limit = target == null ? length : length * 3;
        ArrayList<BlockPos> path = new ArrayList<BlockPos>();
        int levelSteps = 0;
        BlockPos first = new BlockPos(x, y, z);

        if (!HiveTerrain.canTunnelThrough(level, first)) {
            return path;
        }

        path.add(first);

        while (path.size() < limit) {
            if (target != null) {
                if (path.get(path.size() - 1).distanceSq(target.start()) <= square(target.kind().radius())) {
                    break;
                }

                double turn = yawTowards(x, z, target.start()) - yaw;
                yaw += Math.atan2(Math.sin(turn), Math.cos(turn)) * 0.4D;
            }

            yaw += random.nextGaussian() * 0.18D;
            levelSteps++;
            int climb = 0;

            boolean shallow = HiveTerrain.depthBelowSurface(level, path.get(path.size() - 1)) <= MIN_TUNNEL_COVER;

            if (shallow) {
                climb = -1;
            } else if (levelSteps >= 2) {
                climb = target == null
                    ? random.nextInt(4) == 0 ? random.nextInt(3) - 1 : 0
                    : Integer.signum(target.start().getY() - y);
            }

            Step next = step(level, hive, source, target, x, y, z, yaw, climb, path.size() < MAX_SHALLOW_STEPS);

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

            path.add(new BlockPos(x, y, z));
        }

        return path;
    }

    private static final class Step {

        private final double x;

        private final int y;

        private final double z;

        private final double yaw;

        private Step(double x, int y, double z, double yaw) {
            this.x = x;
            this.y = y;
            this.z = z;
            this.yaw = yaw;
        }

        public double x() {
            return x;
        }

        public int y() {
            return y;
        }

        public double z() {
            return z;
        }

        public double yaw() {
            return yaw;
        }
    }

    private static @Nullable Step step(
        WorldServer level,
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
        for (double detour : DETOURS) {
            double heading = yaw + detour;
            double stride = 1.0D / Math.max(Math.abs(Math.cos(heading)), Math.abs(Math.sin(heading)));
            double nextX = x + Math.cos(heading) * stride;
            double nextZ = z + Math.sin(heading) * stride;

            for (int rise : climb == 0 ? new int[] { 0, -1 } : new int[] { climb, 0 }) {
                BlockPos node = new BlockPos(nextX, y + rise, nextZ);

                if (isAllowed(level, hive, source, target, node, mayBeShallow)) {
                    return new Step(nextX, y + rise, nextZ, heading);
                }
            }
        }

        return null;
    }

    private static boolean isAllowed(
        WorldServer level,
        HiveMemory hive,
        HiveSection source,
        @Nullable HiveSection target,
        BlockPos node,
        boolean mayBeShallow
    ) {
        if (!mayBeShallow && HiveTerrain.depthBelowSurface(level, node) < MIN_TUNNEL_COVER) {
            return false;
        }

        for (HiveSection section : hive.getSections()) {
            if (!section.kind().isHollow() || target != null && section.start().equals(target.start())) {
                continue;
            }

            int spacing = section.start().equals(source.start()) ? 0 : 2;

            if (node.distanceSq(section.start()) < square(section.kind().radius() + spacing)) {
                return false;
            }
        }

        return HiveTerrain.canTunnelThrough(level, node);
    }

    private static boolean isClearOfHollows(HiveMemory hive, BlockPos center, int radius) {
        return hive.getSections()
            .stream()
            .filter(section -> section.kind().isHollow())
            .noneMatch(section -> section.start().distanceSq(center) < square(section.kind().radius() + radius));
    }

    private static double yawTowards(double x, double z, BlockPos target) {
        return Math.atan2(target.getZ() + 0.5D - z, target.getX() + 0.5D - x);
    }

    private static double square(int value) {
        return (double) value * value;
    }
}
