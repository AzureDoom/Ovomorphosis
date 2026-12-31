package mod.azure.ovomorphosis.ai.hive;

import com.google.common.collect.ImmutableList;
import net.minecraft.util.math.BlockPos;
import net.minecraft.world.World;
import net.minecraft.world.WorldServer;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Optional;
import javax.annotation.Nullable;

import mod.azure.ovomorphosis.ai.crawl.SurfaceNavigator;
import mod.azure.ovomorphosis.ai.crawl.SurfaceRouteStyle;
import mod.azure.ovomorphosis.ai.util.HiveMemory;
import mod.azure.ovomorphosis.entities.AbstractAlienEntity;

public final class HiveTravel {

    private static final int STRIDE = 14;

    private static final int DIRECT_LENGTH = 18;

    private static final double WAYPOINT_RADIUS = 1.5D;

    private static final double PASSED_RANGE_SQR = 4.0D * 4.0D;

    private static final double PORTAL_RANGE_SQR = 5.0D * 5.0D;

    private static final double REJOIN_RANGE_SQR = 14.0D * 14.0D;

    private static final int BURIED_DEPTH = 4;

    private static final double REENTRY_RANGE_SQR = 10.0D * 10.0D;

    private static final double SAME_TRIP_RANGE_SQR = 8.0D * 8.0D;

    private static final int MIN_VENT_GAIN = 12;

    private static final int MAX_VENT_APPROACH = 10;

    private static final double VENT_APPROACH_RANGE_SQR = 18.0D * 18.0D;

    private static final double VENT_SECTION_RANGE_SQR = 11.0D * 11.0D;

    private static final double VENT_ENTRY_RANGE_SQR = 1.5D * 1.5D;

    private static final int UNREACHED = 1 << 20;

    private static final int CROSSING_REACH = 2;

    private static final int VENT_RETRY_TICKS = 400;

    private static final int REPLAN_TICKS = 20;

    private static final int DIRECT_TICKS = 200;

    private BlockPos destination = BlockPos.ORIGIN;

    private @Nullable BlockPos waypoint;

    private long nextPlanTime;

    private long directUntil;

    private @Nullable VentCrawl crawl;

    private @Nullable VentRoute ventRoute;

    private long nextVentTime;

    private boolean departed;

    private boolean lost;

    private static final class VentRoute {

        private final BlockPos entrance;

        private final BlockPos opening;

        private final BlockPos exit;

        private VentRoute(BlockPos entrance, BlockPos opening, BlockPos exit) {
            this.entrance = entrance;
            this.opening = opening;
            this.exit = exit;
        }

        public BlockPos entrance() {
            return entrance;
        }

        public BlockPos opening() {
            return opening;
        }

        public BlockPos exit() {
            return exit;
        }
    }

    public void reset() {
        waypoint = null;
        ventRoute = null;
        nextPlanTime = 0L;
        directUntil = 0L;
        departed = false;
        lost = false;
    }

    public boolean isInVent() {
        return crawl != null;
    }

    public void leaveVent(AbstractAlienEntity mob) {
        if (crawl != null) {
            crawl.cancel(mob);
            crawl = null;
        }
    }

    public void crawl(AbstractAlienEntity mob) {
        if (crawl != null && !crawl.tick(mob)) {
            crawl = null;
            reset();
        }
    }

    public SurfaceNavigator.Result moveTo(
        AbstractAlienEntity mob,
        HiveMemory hive,
        BlockPos target,
        double radius,
        double speed,
        @Nullable SurfaceRouteStyle style
    ) {
        if (crawl != null) {
            crawl(mob);
            return SurfaceNavigator.Result.MOVING;
        }

        long now = mob.world.getTotalWorldTime();
        BlockPos position = new BlockPos(mob);

        if (target.distanceSq(destination) > SAME_TRIP_RANGE_SQR) {
            reset();
        }

        destination = target;

        if (ventRoute != null) {
            return approachVent(mob, position, speed, style, now);
        }

        if (waypoint != null && waypoint.distanceSq(position) <= PASSED_RANGE_SQR) {
            waypoint = null;
            nextPlanTime = 0L;
        }

        if (waypoint == null && now >= nextPlanTime && now >= directUntil) {
            plan(mob, hive, position, target);
            nextPlanTime = now + REPLAN_TICKS;

            if (ventRoute != null) {
                return approachVent(mob, position, speed, style, now);
            }
        }

        if (lost) {
            return SurfaceNavigator.Result.UNREACHABLE;
        }

        if (waypoint == null) {
            return mob.getSurfaceNavigator().moveTo(target, radius, speed, style);
        }

        switch (mob.getSurfaceNavigator().moveTo(waypoint, WAYPOINT_RADIUS, speed, style)) {
            case MOVING:
                return SurfaceNavigator.Result.MOVING;
            case ARRIVED:
                waypoint = null;
                nextPlanTime = 0L;
                return SurfaceNavigator.Result.MOVING;
            case UNREACHABLE:
            case STUCK:
                waypoint = null;
                directUntil = now + DIRECT_TICKS;
                return SurfaceNavigator.Result.MOVING;
            default:
                throw new IllegalStateException();
        }
    }

    private void plan(AbstractAlienEntity mob, HiveMemory hive, BlockPos position, BlockPos target) {
        RouteMap map = new RouteMap(hive.getSections());
        int portal = map.portal();
        waypoint = null;

        if (portal >= 0 && map.locate(target) < 0) {
            double fromMouth = map.nodes.get(portal).distanceSq(position);

            if (departed) {
                lost = isUnderground(mob, position) && map.locate(position) >= 0
                    && fromMouth > REENTRY_RANGE_SQR;
                return;
            }

            departed = fromMouth <= PORTAL_RANGE_SQR || map.locate(position) < 0 && !isUnderground(mob, position);
        }

        waypoint = findWaypoint(map, position, target, isUnderground(mob, position));

        if (mob.world.getTotalWorldTime() >= nextVentTime) {
            ventRoute = findVentRoute(mob.world, hive, map, position, target);

            if (
                ventRoute != null && mob.getVentHistory()
                    .isRepeat(ventRoute.entrance(), ventRoute.exit(), mob.world.getTotalWorldTime())
            ) {
                ventRoute = null;
            }
        }
    }

    private SurfaceNavigator.Result approachVent(
        AbstractAlienEntity mob,
        BlockPos position,
        double speed,
        @Nullable SurfaceRouteStyle style,
        long now
    ) {
        SurfaceNavigator.Result result = ventRoute.opening().distanceSq(position) <= VENT_ENTRY_RANGE_SQR
            ? SurfaceNavigator.Result.ARRIVED
            : mob.getSurfaceNavigator().moveTo(ventRoute.opening(), 1.0D, speed, style);

        if (result == SurfaceNavigator.Result.ARRIVED) {
            mob.getVentHistory().record(ventRoute.entrance(), ventRoute.exit(), now);
            crawl = VentCrawl.enter(mob, ventRoute.entrance(), ventRoute.exit());
            ventRoute = null;
        } else if (result == SurfaceNavigator.Result.UNREACHABLE || result == SurfaceNavigator.Result.STUCK) {
            ventRoute = null;
            nextVentTime = now + VENT_RETRY_TICKS;
        }

        return SurfaceNavigator.Result.MOVING;
    }

    public static Optional<HiveMemory.VentRoute> findShortcut(
        World level,
        HiveMemory hive,
        BlockPos from,
        BlockPos to
    ) {
        if (hive.getVentPositions().isEmpty()) {
            return Optional.empty();
        }

        RouteMap map = new RouteMap(hive.getSections());

        if (map.locate(from) < 0) {
            return hive.findVentShortcut(level, from, to);
        }

        VentRoute route = findVentRoute(level, hive, map, from, to);

        if (route == null || route.exit().distanceSq(to) >= from.distanceSq(to)) {
            return Optional.empty();
        }

        return Optional.of(new HiveMemory.VentRoute(route.entrance(), route.exit()));
    }

    private static @Nullable VentRoute findVentRoute(
        World level,
        HiveMemory hive,
        RouteMap map,
        BlockPos from,
        BlockPos to
    ) {
        int portal = map.portal();
        int start = map.locate(from);
        int end = map.locate(to);

        if (start < 0 && portal >= 0 && map.nodes.get(portal).distanceSq(from) <= PORTAL_RANGE_SQR) {
            start = portal;
        }

        if (end < 0) {
            end = portal;
        }

        if (start < 0 || end < 0) {
            return null;
        }

        int[] walked = map.distances(start);
        int[] remaining = map.distances(end);
        int direct = remaining[start];

        if (direct < MIN_VENT_GAIN) {
            return null;
        }

        HashMap<BlockPos, Integer> exits = new HashMap<BlockPos, Integer>();
        VentRoute best = null;
        int bestLength = direct - MIN_VENT_GAIN + 1;

        for (BlockPos entrance : hive.getVentPositions()) {
            if (entrance.distanceSq(from) > VENT_APPROACH_RANGE_SQR) {
                continue;
            }

            BlockPos opening = VentCrawl.findOpening(level, entrance);
            int approach = opening == null ? -1 : stepsFrom(map, walked, opening);

            if (approach < 0 || approach > MAX_VENT_APPROACH) {
                continue;
            }

            for (BlockPos exit : hive.getVentExits(entrance)) {
                if (map.closest(remaining, exit) + approach >= bestLength) {
                    continue;
                }

                Integer left = exits.computeIfAbsent(exit, vent -> {
                    BlockPos emerging = VentCrawl.findOpening(level, vent);
                    return emerging == null ? -1 : stepsFrom(map, remaining, emerging);
                });

                if (left < 0 || left + approach >= bestLength) {
                    continue;
                }

                bestLength = left + approach;
                best = new VentRoute(entrance, opening, exit);
            }
        }

        return best;
    }

    private static int stepsFrom(RouteMap map, int[] distances, BlockPos pos) {
        int node = map.locate(pos);
        return node < 0 ? -1 : distances[node];
    }

    private static boolean isUnderground(AbstractAlienEntity mob, BlockPos position) {
        return mob.world instanceof WorldServer
            && HiveTerrain.depthBelowSurface(((WorldServer) mob.world), position) >= BURIED_DEPTH;
    }

    private static @Nullable BlockPos findWaypoint(RouteMap map, BlockPos from, BlockPos to, boolean underground) {
        int start = map.locate(from);
        int end = map.locate(to);

        if (start < 0 && end < 0) {
            return null;
        }

        if (start < 0 || end < 0) {
            int portal = map.portal();

            if (portal < 0) {
                return null;
            }

            BlockPos mouth = map.nodes.get(portal);
            int strayed = start < 0 && underground && from.getY() < mouth.getY() - BURIED_DEPTH
                ? map.nearest(from)
                : -1;

            if (strayed >= 0) {
                if (map.nodes.get(strayed).distanceSq(from) > PASSED_RANGE_SQR) {
                    return map.nodes.get(strayed);
                }
                start = strayed;
            } else if (start < 0) {
                if (mouth.distanceSq(from) > PORTAL_RANGE_SQR) {
                    return mouth;
                }
                start = portal;
            } else {
                if (mouth.distanceSq(from) <= PORTAL_RANGE_SQR) {
                    return null;
                }
                end = portal;
            }
        }

        List<BlockPos> route = map.route(start, end);

        if (route.size() > DIRECT_LENGTH) {
            return route.get(STRIDE);
        }

        return !route.isEmpty() && end == map.portal() && map.locate(to) < 0 ? map.nodes.get(end) : null;
    }

    private static final class RouteMap {

        private final List<HiveSection> sections;

        private final List<BlockPos> nodes = new ArrayList<>();

        private final List<List<Integer>> links = new ArrayList<>();

        private final int[] offsets;

        private RouteMap(List<HiveSection> sections) {
            this.sections = sections;
            this.offsets = new int[sections.size()];

            for (int i = 0; i < offsets.length; i++) {
                List<BlockPos> path = sections.get(i).openPath();
                offsets[i] = nodes.size();

                for (int step = 0; step < path.size(); step++) {
                    nodes.add(path.get(step));
                    links.add(new ArrayList<>());

                    if (step > 0) {
                        link(nodes.size() - 2, nodes.size() - 1);
                    }
                }
            }

            for (int i = 0; i < offsets.length; i++) {
                HiveSection hollow = sections.get(i);

                if (hollow.kind().isHollow() && !hollow.openPath().isEmpty()) {
                    linkPassages(i, (hollow.kind().radius() + 3.0D) * (hollow.kind().radius() + 3.0D));
                }
            }

            linkCrossings();
        }

        private void linkPassages(int hollow, double rangeSqr) {
            BlockPos center = nodes.get(offsets[hollow]);

            for (int i = 0; i < offsets.length; i++) {
                int size = sections.get(i).openPath().size();

                if (i == hollow || size == 0) {
                    continue;
                }

                for (int end : new int[] { offsets[i], offsets[i] + size - 1 }) {
                    if (nodes.get(end).distanceSq(center) <= rangeSqr) {
                        link(offsets[hollow], end);
                    }
                }
            }
        }

        private void linkCrossings() {
            int[] owners = new int[nodes.size()];
            HashMap<BlockPos, List<Integer>> cells = new HashMap<BlockPos, List<Integer>>();

            for (int section = 0; section < offsets.length; section++) {
                if (sections.get(section).kind().isHollow()) {
                    continue;
                }

                int size = sections.get(section).openPath().size();

                for (int node = offsets[section]; node < offsets[section] + size; node++) {
                    owners[node] = section;
                    BlockPos pos = nodes.get(node);

                    for (int x = -CROSSING_REACH; x <= CROSSING_REACH; x++) {
                        for (int y = -CROSSING_REACH; y <= CROSSING_REACH; y++) {
                            for (int z = -CROSSING_REACH; z <= CROSSING_REACH; z++) {
                                if (x * x + y * y + z * z > CROSSING_REACH * CROSSING_REACH) {
                                    continue;
                                }

                                for (Integer other : cells.getOrDefault(pos.add(x, y, z), ImmutableList.of())) {
                                    if (owners[other] != section) {
                                        link(node, other);
                                    }
                                }
                            }
                        }
                    }

                    cells.computeIfAbsent(pos, key -> new ArrayList<>()).add(node);
                }
            }
        }

        private void link(int first, int second) {
            links.get(first).add(second);
            links.get(second).add(first);
        }

        private int portal() {
            for (int i = 0; i < offsets.length; i++) {
                if (sections.get(i).kind() == HiveSection.Kind.ENTRANCE && !sections.get(i).openPath().isEmpty()) {
                    return offsets[i];
                }
            }

            return -1;
        }

        private int nearest(BlockPos pos) {
            int nearest = -1;
            double nearestDistance = REJOIN_RANGE_SQR;

            for (int i = 0; i < nodes.size(); i++) {
                double distance = nodes.get(i).distanceSq(pos);

                if (distance <= nearestDistance) {
                    nearestDistance = distance;
                    nearest = i;
                }
            }

            return nearest;
        }

        private int locate(BlockPos pos) {
            int nearest = -1;
            double nearestDistance = Double.MAX_VALUE;

            for (int i = 0; i < offsets.length; i++) {
                HiveSection section = sections.get(i);

                if (!section.isInterior(pos) && !section.isLining(pos)) {
                    continue;
                }

                int size = section.openPath().size();

                for (int step = 0; step < size; step++) {
                    double distance = nodes.get(offsets[i] + step).distanceSq(pos);

                    if (distance < nearestDistance) {
                        nearestDistance = distance;
                        nearest = offsets[i] + step;
                    }
                }
            }

            return nearest;
        }

        private int closest(int[] distances, BlockPos vent) {
            int closest = UNREACHED;

            for (int i = 0; i < distances.length; i++) {
                if (
                    distances[i] >= 0 && distances[i] < closest
                        && nodes.get(i).distanceSq(vent) <= VENT_SECTION_RANGE_SQR
                ) {
                    closest = distances[i];
                }
            }

            return closest;
        }

        private int[] distances(int origin) {
            int[] distances = new int[nodes.size()];
            Arrays.fill(distances, -1);
            distances[origin] = 0;
            ArrayDeque<Integer> queue = new ArrayDeque<Integer>();
            queue.add(origin);

            while (!queue.isEmpty()) {
                Integer node = queue.poll();

                for (Integer next : links.get(node)) {
                    if (distances[next] < 0) {
                        distances[next] = distances[node] + 1;
                        queue.add(next);
                    }
                }
            }

            return distances;
        }

        private List<BlockPos> route(int start, int end) {
            int[] previous = new int[nodes.size()];
            Arrays.fill(previous, -1);
            previous[end] = end;
            ArrayDeque<Integer> queue = new ArrayDeque<Integer>();
            queue.add(end);

            while (!queue.isEmpty() && previous[start] < 0) {
                Integer node = queue.poll();

                for (Integer next : links.get(node)) {
                    if (previous[next] < 0) {
                        previous[next] = node;
                        queue.add(next);
                    }
                }
            }

            ArrayList<BlockPos> route = new ArrayList<BlockPos>();

            if (previous[start] < 0) {
                return route;
            }

            for (int node = start; node != end; node = previous[node]) {
                route.add(nodes.get(node));
            }

            route.add(nodes.get(end));
            return route;
        }
    }
}
