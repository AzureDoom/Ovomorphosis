package mod.azure.ovomorphosis.ai.crawl;

import net.minecraft.util.math.BlockPos;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.Set;
import java.util.stream.IntStream;

public final class SurfacePathfinder {

    public enum Status {
        SEARCHING,
        FOUND,
        PARTIAL,
        FAILED
    }

    private static final int MAX_FALL = 12;

    private static final int MAX_RANGE = 80;

    private static final float HAZARD_COST = 3.0F;

    private static final float NARROW_WALL_COST = 2.0F;

    private static final int BROAD_WALL_HEIGHT = 3;

    private static final float DOORWAY_COST = 1.5F;

    private static final float CLIMB_OVER_COST = 2.5F;

    private static final int MAX_BARRIER_HEIGHT = 6;

    private static final float FLUID_COST = 2.0F;

    private static final float AVOIDED_COST = 24.0F;

    private static final float KILL_ZONE_COST = 8.0F;

    private static final int MIN_LEAP = 3;

    private static final int MAX_LEAP = 7;

    private static final double MAX_LEAP_RISE = 5.0D;

    private static final double MAX_LEAP_HALF = 0.4D;

    private static final float LEAP_COST = 3.0F;

    private static final float EAGER_LEAP_SCALE = 0.4F;

    private static final int LEAP_SPOTS = 4;

    private static final int EAGER_LEAP_SPOTS = 24;

    private static final double PARTIAL_IMPROVEMENT = 1.5D;

    private static final SurfaceMove[] MOVES = SurfaceMove.values();

    private final SurfaceGrid grid;

    private final SurfaceRouteStyle style;

    private final int bodyHeight;

    private final int maxExpansions;

    private final Set<Long> avoided;

    private final int originX;

    private final int originY;

    private final int originZ;

    private final double goalX;

    private final double goalY;

    private final double goalZ;

    private final double goalRadiusSqr;

    private final float heuristicScale;

    private long leapSeed;

    private int[] killZones = new int[0];

    private int killZoneRadius;

    private long[] tableKeys = new long[4096];

    private int[] tableValues = new int[4096];

    private int[] nodeX = new int[2048];

    private int[] nodeY = new int[2048];

    private int[] nodeZ = new int[2048];

    private byte[] nodeFace = new byte[2048];

    private byte[] nodeMove = new byte[2048];

    private int[] parent = new int[2048];

    private float[] travelled = new float[2048];

    private float[] estimate = new float[2048];

    private int[] heapIndex = new int[2048];

    private int[] heap = new int[2048];

    private int nodeCount;

    private int heapSize;

    private int expansions;

    private int best = -1;

    private double bestDistance = Double.MAX_VALUE;

    private final double startDistance;

    private Status status = Status.SEARCHING;

    private List<SurfaceNode> path = Collections.emptyList();

    public SurfacePathfinder(
        SurfaceGrid grid,
        SurfaceNode start,
        int goalX,
        int goalY,
        int goalZ,
        double goalRadius,
        int bodyHeight,
        SurfaceRouteStyle style,
        int maxExpansions,
        Set<Long> avoided
    ) {
        this.grid = grid;
        this.style = style;
        this.bodyHeight = bodyHeight;
        this.maxExpansions = maxExpansions;
        this.avoided = avoided;
        this.originX = start.x();
        this.originY = start.y();
        this.originZ = start.z();
        this.goalX = goalX;
        this.goalY = goalY;
        this.goalZ = goalZ;
        this.goalRadiusSqr = goalRadius * goalRadius + 1.0E-4D;
        this.heuristicScale = Math.min(1.0F, style.cheapest() * 1.15F);

        relax(-1, start.x(), start.y(), start.z(), start.face(), SurfaceMove.START, 0.0F);
        this.startDistance = bestDistance;
    }

    public SurfacePathfinder withLeaps(long seed) {
        this.leapSeed = seed;
        return this;
    }

    public SurfacePathfinder avoiding(List<BlockPos> places, int radius) {
        killZoneRadius = radius;
        killZones = places.stream()
            .filter(place -> !isNear(place, originX, originY, originZ, radius))
            .filter(place -> !isNear(place, goalX, goalY, goalZ, radius))
            .flatMapToInt(place -> IntStream.of(place.getX(), place.getY(), place.getZ()))
            .toArray();
        return this;
    }

    private static boolean isNear(BlockPos place, double x, double y, double z, int radius) {
        return Math.abs(place.getX() - x) <= radius && Math.abs(place.getY() - y) <= radius
            && Math.abs(place.getZ() - z) <= radius;
    }

    private boolean isKillZone(int x, int y, int z) {
        for (int i = 0; i < killZones.length; i += 3) {
            if (
                Math.abs(killZones[i] - x) <= killZoneRadius && Math.abs(killZones[i + 1] - y) <= killZoneRadius
                    && Math.abs(killZones[i + 2] - z) <= killZoneRadius
            ) {
                return true;
            }
        }

        return false;
    }

    public static long key(int x, int y, int z, int face) {
        return ((long) (x & 0x3FFFFFF) << 38 | (long) (z & 0x3FFFFFF) << 12 | y & 0xFFFL) * 6L + face;
    }

    public Status step(int budget) {
        for (int i = 0; i < budget && status == Status.SEARCHING; i++) {
            if (heapSize == 0 || expansions >= maxExpansions) {
                finishWithoutGoal();
                break;
            }

            int node = pop();
            expansions++;

            if (distanceToGoalSqr(node) <= goalRadiusSqr) {
                path = trace(node);
                status = Status.FOUND;
                break;
            }

            expand(node);
        }

        return status;
    }

    public Status status() {
        return status;
    }

    public List<SurfaceNode> path() {
        return path;
    }

    private void finishWithoutGoal() {
        if (best > 0 && Math.sqrt(startDistance) - Math.sqrt(bestDistance) >= PARTIAL_IMPROVEMENT) {
            path = trace(best);
            status = Status.PARTIAL;
        } else {
            status = Status.FAILED;
        }
    }

    private void expand(int node) {
        int x = nodeX[node];
        int y = nodeY[node];
        int z = nodeZ[node];
        byte face = nodeFace[node];

        if (grid.cell(x, y, z) == SurfaceGrid.FLUID) {
            expandSwimming(node, x, y, z);
        }

        for (int side = 0; side < SurfaceFace.COUNT; side++) {
            if (SurfaceFace.isPerpendicular(face, side)) {
                expandSide(node, x, y, z, face, side);
            }
        }

        expandDiagonals(node, x, y, z, face);

        if (face != SurfaceFace.DOWN) {
            expandFall(node, x, y, z, style.dropCost());
        }

        if (leapSeed != 0L) {
            expandLeaps(node, x, y, z, face);
        }
    }

    private void expandLeaps(int node, int x, int y, int z, int face) {
        long roll = (key(x, y, z, face) ^ leapSeed) * 0x9E3779B97F4A7C15L >>> 33;

        if (roll % LEAP_SPOTS != 0 || grid.cell(x, y, z) != SurfaceGrid.OPEN) {
            return;
        }

        boolean eager = roll % EAGER_LEAP_SPOTS == 0;
        int away = SurfaceFace.opposite(face);
        expandLeap(node, x, y, z, face, away, -1, eager);

        for (int side = 0; side < SurfaceFace.COUNT; side++) {
            if (SurfaceFace.isPerpendicular(face, side)) {
                expandLeap(node, x, y, z, face, away, side, eager);
            }
        }
    }

    private void expandLeap(int node, int x, int y, int z, int face, int away, int side, boolean eager) {
        int stepX = SurfaceFace.stepX(away) + (side < 0 ? 0 : SurfaceFace.stepX(side));
        int stepY = SurfaceFace.stepY(away) + (side < 0 ? 0 : SurfaceFace.stepY(side));
        int stepZ = SurfaceFace.stepZ(away) + (side < 0 ? 0 : SurfaceFace.stepZ(side));
        int reach = 0;

        while (
            reach < MAX_LEAP
                && grid.cell(
                    x + stepX * (reach + 1),
                    y + stepY * (reach + 1),
                    z + stepZ * (reach + 1)
                ) == SurfaceGrid.OPEN
        ) {
            reach++;
        }

        if (reach < MIN_LEAP) {
            return;
        }

        int toX = x + stepX * reach;
        int toY = y + stepY * reach;
        int toZ = z + stepZ * reach;
        tryLeap(node, x, y, z, face, toX, toY, toZ, away, eager);

        if (side >= 0) {
            tryLeap(node, x, y, z, face, toX, toY, toZ, side, eager);
        }
    }

    private void tryLeap(
        int node,
        int x,
        int y,
        int z,
        int face,
        int toX,
        int toY,
        int toZ,
        int toFace,
        boolean eager
    ) {
        if (!grid.canAttach(toX, toY, toZ, toFace)) {
            return;
        }

        SurfaceLeap leap = SurfaceLeap.between(x, y, z, face, toX, toY, toZ, toFace, MAX_LEAP_HALF);

        if (leap.toY() - leap.fromY() > MAX_LEAP_RISE || !leap.isClear(grid, MAX_LEAP_HALF)) {
            return;
        }

        float cost = LEAP_COST + (float) leap.distance();
        relax(node, toX, toY, toZ, toFace, SurfaceMove.LEAP, eager ? cost * EAGER_LEAP_SCALE : cost);
    }

    private void expandSwimming(int node, int x, int y, int z) {
        for (int side = 0; side < SurfaceFace.COUNT; side++) {
            int nextX = x + SurfaceFace.stepX(side);
            int nextY = y + SurfaceFace.stepY(side);
            int nextZ = z + SurfaceFace.stepZ(side);

            if (grid.cell(nextX, nextY, nextZ) == SurfaceGrid.FLUID) {
                relax(node, nextX, nextY, nextZ, SurfaceFace.DOWN, SurfaceMove.SWIM, 1.5F);
            }

            if (grid.canAttach(x, y, z, side)) {
                relax(node, x, y, z, side, SurfaceMove.INNER_CORNER, 0.6F);
            }
        }
    }

    private void expandSide(int node, int x, int y, int z, int face, int side) {
        int nextX = x + SurfaceFace.stepX(side);
        int nextY = y + SurfaceFace.stepY(side);
        int nextZ = z + SurfaceFace.stepZ(side);

        if (grid.canAttach(x, y, z, side)) {
            relax(node, x, y, z, side, SurfaceMove.INNER_CORNER, 0.6F);
        }

        if (grid.isBlockedLeaving(x, y, z, side) || grid.isBlockedEntering(nextX, nextY, nextZ, side)) {
            return;
        }

        if (!grid.isPassable(nextX, nextY, nextZ)) {
            if (face == SurfaceFace.DOWN) {
                expandStepUp(node, x, y, z, nextX, nextZ);
                expandClimbOver(node, x, y, z, nextX, nextZ);
            }
            return;
        }

        if (grid.canAttach(nextX, nextY, nextZ, face)) {
            relax(node, nextX, nextY, nextZ, face, SurfaceMove.SLIDE, 1.0F);
            return;
        }

        int wrapX = nextX + SurfaceFace.stepX(face);
        int wrapY = nextY + SurfaceFace.stepY(face);
        int wrapZ = nextZ + SurfaceFace.stepZ(face);
        int wrapFace = SurfaceFace.opposite(side);

        if (
            grid.canAttach(wrapX, wrapY, wrapZ, wrapFace)
                && !grid.isBlockedLeaving(nextX, nextY, nextZ, face)
                && !grid.isBlockedEntering(wrapX, wrapY, wrapZ, face)
                && (wrapFace != SurfaceFace.DOWN
                    || grid.cell(wrapX, wrapY, wrapZ) != SurfaceGrid.RAISED_FLOOR
                    || grid.isPassable(nextX, nextY + 1, nextZ))
        ) {
            relax(node, wrapX, wrapY, wrapZ, wrapFace, SurfaceMove.OUTER_CORNER, 1.6F);
        }

        if (face == SurfaceFace.DOWN) {
            expandFall(node, nextX, nextY, nextZ, 1.0F);
        }
    }

    private void expandStepUp(int node, int x, int y, int z, int nextX, int nextZ) {
        if (
            grid.canAttach(nextX, y + 1, nextZ, SurfaceFace.DOWN)
                && grid.cell(nextX, y + 1, nextZ) != SurfaceGrid.RAISED_FLOOR
                && !grid.isTight(nextX, y + 1, nextZ)
                && grid.canStand(x, y, z, bodyHeight + 1)
                && grid.canStand(nextX, y + 1, nextZ, bodyHeight)
        ) {
            relax(
                node,
                nextX,
                y + 1,
                nextZ,
                SurfaceFace.DOWN,
                grid.canSlipUnder(nextX, y, nextZ) ? SurfaceMove.CLIMB_OVER : SurfaceMove.STEP_UP,
                1.5F
            );
        }
    }

    private void expandClimbOver(int node, int x, int y, int z, int nextX, int nextZ) {
        for (int height = 1; height <= MAX_BARRIER_HEIGHT; height++) {
            if (
                !grid.isTallBarrier(nextX, y + height - 1, nextZ) || !grid.isPassable(x, y + height, z)
                    || grid.isTight(x, y + height, z)
                    || grid.isBlockedEntering(x, y + height, z, SurfaceFace.UP)
            ) {
                return;
            }

            if (!grid.isPassable(nextX, y + height, nextZ)) {
                continue;
            }

            if (grid.isPassable(x, y + height + 1, z) && grid.isPassable(nextX, y + height + 1, nextZ)) {
                relax(
                    node,
                    nextX,
                    y + height,
                    nextZ,
                    SurfaceFace.DOWN,
                    SurfaceMove.CLIMB_OVER,
                    CLIMB_OVER_COST + height
                );
            }
            return;
        }
    }

    private void expandDiagonals(int node, int x, int y, int z, int face) {
        if (grid.isTight(x, y, z)) {
            return;
        }

        for (int first = 0; first < SurfaceFace.COUNT; first++) {
            if (!SurfaceFace.isPerpendicular(face, first)) {
                continue;
            }

            for (int second = first + 1; second < SurfaceFace.COUNT; second++) {
                if (!SurfaceFace.isPerpendicular(face, second) || !SurfaceFace.isPerpendicular(first, second)) {
                    continue;
                }

                if (
                    canSlideTo(x, y, z, face, first) && canSlideTo(x, y, z, face, second)
                        && canSlideTo(
                            x + SurfaceFace.stepX(first),
                            y + SurfaceFace.stepY(first),
                            z + SurfaceFace.stepZ(first),
                            face,
                            second
                        )
                ) {
                    relax(
                        node,
                        x + SurfaceFace.stepX(first) + SurfaceFace.stepX(second),
                        y + SurfaceFace.stepY(first) + SurfaceFace.stepY(second),
                        z + SurfaceFace.stepZ(first) + SurfaceFace.stepZ(second),
                        face,
                        SurfaceMove.SLIDE,
                        1.42F
                    );
                }
            }
        }
    }

    private boolean canSlideTo(int x, int y, int z, int face, int side) {
        int nextX = x + SurfaceFace.stepX(side);
        int nextY = y + SurfaceFace.stepY(side);
        int nextZ = z + SurfaceFace.stepZ(side);
        return grid.canAttach(nextX, nextY, nextZ, face)
            && !grid.isTight(nextX, nextY, nextZ)
            && !grid.isBlockedLeaving(x, y, z, side)
            && !grid.isBlockedEntering(nextX, nextY, nextZ, side);
    }

    private void expandFall(int node, int x, int y, int z, float cost) {
        if (grid.isBlockedLeaving(x, y, z, SurfaceFace.DOWN)) {
            return;
        }

        for (int depth = 1; depth <= MAX_FALL; depth++) {
            int landingY = y - depth;

            if (!grid.isPassable(x, landingY, z) || grid.isTight(x, landingY, z)) {
                return;
            }

            if (grid.canAttach(x, landingY, z, SurfaceFace.DOWN)) {
                relax(node, x, landingY, z, SurfaceFace.DOWN, SurfaceMove.FALL, cost + depth * 0.35F);
                return;
            }
        }
    }

    private boolean isNarrowWall(int x, int y, int z, int face) {
        if (face == SurfaceFace.DOWN || face == SurfaceFace.UP) {
            return false;
        }

        int height = 1;

        for (int up = 1; up < BROAD_WALL_HEIGHT && grid.canAttach(x, y + up, z, face); up++) {
            height++;
        }

        for (int down = 1; height < BROAD_WALL_HEIGHT && grid.canAttach(x, y - down, z, face); down++) {
            height++;
        }

        return height < BROAD_WALL_HEIGHT;
    }

    private void relax(int from, int x, int y, int z, int face, SurfaceMove move, float cost) {
        if (
            Math.abs(x - originX) > MAX_RANGE || Math.abs(y - originY) > MAX_RANGE || Math.abs(z - originZ) > MAX_RANGE
        ) {
            return;
        }

        long key = key(x, y, z, face);
        float total = 0.0F;

        if (from >= 0) {
            float stepCost = cost * style.costOf(face);

            if (isNarrowWall(x, y, z, face)) {
                stepCost = cost + NARROW_WALL_COST;
            }

            if (grid.touchesHazard(x, y, z)) {
                stepCost += HAZARD_COST;
            }

            if (grid.cell(x, y, z) == SurfaceGrid.FLUID) {
                stepCost += FLUID_COST;
            } else if (grid.cell(x, y, z) == SurfaceGrid.DOORWAY) {
                stepCost += DOORWAY_COST;
            }

            if (!avoided.isEmpty() && avoided.contains(key)) {
                stepCost += AVOIDED_COST;
            }

            if (killZones.length > 0 && isKillZone(x, y, z)) {
                stepCost += KILL_ZONE_COST;
            }

            total = travelled[from] + stepCost;
        }

        int slot = findSlot(key);
        int index = tableValues[slot] - 1;

        if (index < 0) {
            index = addNode(slot, key, x, y, z, face);
        } else if (heapIndex[index] < 0 || travelled[index] <= total) {
            return;
        }

        parent[index] = from;
        nodeMove[index] = (byte) move.ordinal();
        travelled[index] = total;
        estimate[index] = total + (float) Math.sqrt(distanceToGoalSqr(index)) * heuristicScale;

        if (heapIndex[index] == heapSize) {
            heap[heapSize++] = index;
        }

        siftUp(heapIndex[index]);
    }

    private int addNode(int slot, long key, int x, int y, int z, int face) {
        int index = nodeCount++;

        if (index == nodeX.length) {
            growNodes();
        }

        nodeX[index] = x;
        nodeY[index] = y;
        nodeZ[index] = z;
        nodeFace[index] = (byte) face;
        heapIndex[index] = heapSize;
        tableKeys[slot] = key;
        tableValues[slot] = index + 1;

        double distance = distanceToGoalSqr(index);

        if (distance < bestDistance) {
            bestDistance = distance;
            best = index;
        }

        if (nodeCount * 2 > tableKeys.length) {
            growTable();
        }

        return index;
    }

    private int findSlot(long key) {
        int mask = tableKeys.length - 1;
        long hash = key * 0x9E3779B97F4A7C15L;
        int slot = (int) (hash >>> 32) & mask;

        while (tableValues[slot] != 0 && tableKeys[slot] != key) {
            slot = slot + 1 & mask;
        }

        return slot;
    }

    private void growTable() {
        long[] oldKeys = tableKeys;
        int[] oldValues = tableValues;
        tableKeys = new long[oldKeys.length * 2];
        tableValues = new int[oldKeys.length * 2];

        for (int i = 0; i < oldKeys.length; i++) {
            if (oldValues[i] != 0) {
                int slot = findSlot(oldKeys[i]);
                tableKeys[slot] = oldKeys[i];
                tableValues[slot] = oldValues[i];
            }
        }
    }

    private void growNodes() {
        int size = nodeX.length * 2;
        nodeX = Arrays.copyOf(nodeX, size);
        nodeY = Arrays.copyOf(nodeY, size);
        nodeZ = Arrays.copyOf(nodeZ, size);
        nodeFace = Arrays.copyOf(nodeFace, size);
        nodeMove = Arrays.copyOf(nodeMove, size);
        parent = Arrays.copyOf(parent, size);
        travelled = Arrays.copyOf(travelled, size);
        estimate = Arrays.copyOf(estimate, size);
        heapIndex = Arrays.copyOf(heapIndex, size);
        heap = Arrays.copyOf(heap, size);
    }

    private double distanceToGoalSqr(int node) {
        double dx = nodeX[node] - goalX;
        double dy = nodeY[node] - goalY;
        double dz = nodeZ[node] - goalZ;
        return dx * dx + dy * dy + dz * dz;
    }

    private int pop() {
        int top = heap[0];
        heapIndex[top] = -1;
        heapSize--;

        if (heapSize > 0) {
            heap[0] = heap[heapSize];
            heapIndex[heap[0]] = 0;
            siftDown(0);
        }

        return top;
    }

    private void siftUp(int position) {
        int node = heap[position];

        while (position > 0) {
            int above = position - 1 >> 1;

            if (estimate[heap[above]] <= estimate[node]) {
                break;
            }

            heap[position] = heap[above];
            heapIndex[heap[position]] = position;
            position = above;
        }

        heap[position] = node;
        heapIndex[node] = position;
    }

    private void siftDown(int position) {
        int node = heap[position];

        while (true) {
            int child = position * 2 + 1;

            if (child >= heapSize) {
                break;
            }

            if (child + 1 < heapSize && estimate[heap[child + 1]] < estimate[heap[child]]) {
                child++;
            }

            if (estimate[node] <= estimate[heap[child]]) {
                break;
            }

            heap[position] = heap[child];
            heapIndex[heap[position]] = position;
            position = child;
        }

        heap[position] = node;
        heapIndex[node] = position;
    }

    private List<SurfaceNode> trace(int node) {
        ArrayList<SurfaceNode> nodes = new ArrayList<SurfaceNode>();

        for (int index = node; index >= 0; index = parent[index]) {
            nodes.add(
                new SurfaceNode(nodeX[index], nodeY[index], nodeZ[index], nodeFace[index], MOVES[nodeMove[index]])
            );
        }

        Collections.reverse(nodes);
        return nodes;
    }
}
