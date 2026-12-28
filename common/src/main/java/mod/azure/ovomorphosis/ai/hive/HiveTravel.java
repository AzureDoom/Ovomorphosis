package mod.azure.ovomorphosis.ai.hive;

import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.Level;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Optional;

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

    private static final double VENT_ROUTE_RANGE_SQR = 9.0D * 9.0D;

    private static final double VENT_ENTRY_RANGE_SQR = 1.5D * 1.5D;

    private static final int VENT_RETRY_TICKS = 400;

    private static final int REPLAN_TICKS = 20;

    private static final int DIRECT_TICKS = 200;

    private BlockPos destination = BlockPos.ZERO;

    private @Nullable BlockPos waypoint;

    private long nextPlanTime;

    private long directUntil;

    private @Nullable VentCrawl crawl;

    private @Nullable VentRoute ventRoute;

    private long nextVentTime;

    private boolean departed;

    private boolean lost;

    private record VentRoute(
        BlockPos entrance,
        BlockPos opening,
        BlockPos exit
    ) {}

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

        var now = mob.level().getGameTime();
        var position = mob.blockPosition();

        if (target.distSqr(destination) > SAME_TRIP_RANGE_SQR) {
            reset();
        }

        destination = target;

        if (ventRoute != null) {
            return approachVent(mob, position, speed, style, now);
        }

        if (waypoint != null && waypoint.distSqr(position) <= PASSED_RANGE_SQR) {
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

        return switch (mob.getSurfaceNavigator().moveTo(waypoint, WAYPOINT_RADIUS, speed, style)) {
            case MOVING -> SurfaceNavigator.Result.MOVING;
            case ARRIVED -> {
                waypoint = null;
                nextPlanTime = 0L;
                yield SurfaceNavigator.Result.MOVING;
            }
            case UNREACHABLE, STUCK -> {
                waypoint = null;
                directUntil = now + DIRECT_TICKS;
                yield SurfaceNavigator.Result.MOVING;
            }
        };
    }

    private void plan(AbstractAlienEntity mob, HiveMemory hive, BlockPos position, BlockPos target) {
        var map = new RouteMap(hive.getSections());
        var portal = map.portal();
        waypoint = null;

        if (portal >= 0 && map.locate(target) < 0) {
            var fromMouth = map.nodes.get(portal).distSqr(position);

            if (departed) {
                lost = isUnderground(mob, position) && map.locate(position) >= 0
                    && fromMouth > REENTRY_RANGE_SQR;
                return;
            }

            departed = fromMouth <= PORTAL_RANGE_SQR || map.locate(position) < 0 && !isUnderground(mob, position);
        }

        waypoint = findWaypoint(map, position, target, isUnderground(mob, position));

        if (mob.level().getGameTime() >= nextVentTime) {
            ventRoute = findVentRoute(mob.level(), hive, map, position, target);
        }
    }

    private SurfaceNavigator.Result approachVent(
        AbstractAlienEntity mob,
        BlockPos position,
        double speed,
        @Nullable SurfaceRouteStyle style,
        long now
    ) {
        var result = ventRoute.opening().distSqr(position) <= VENT_ENTRY_RANGE_SQR
            ? SurfaceNavigator.Result.ARRIVED
            : mob.getSurfaceNavigator().moveTo(ventRoute.opening(), 1.0D, speed, style);

        if (result == SurfaceNavigator.Result.ARRIVED) {
            crawl = VentCrawl.enter(mob, ventRoute.entrance(), ventRoute.exit());
            ventRoute = null;
        } else if (result == SurfaceNavigator.Result.UNREACHABLE || result == SurfaceNavigator.Result.STUCK) {
            ventRoute = null;
            nextVentTime = now + VENT_RETRY_TICKS;
        }

        return SurfaceNavigator.Result.MOVING;
    }

    public static Optional<HiveMemory.VentRoute> findShortcut(
        Level level,
        HiveMemory hive,
        BlockPos from,
        BlockPos to
    ) {
        if (hive.getVentPositions().isEmpty()) {
            return Optional.empty();
        }

        var map = new RouteMap(hive.getSections());

        if (map.locate(from) < 0) {
            return hive.findVentShortcut(level, from, to);
        }

        var route = findVentRoute(level, hive, map, from, to);

        if (route == null || route.exit().distSqr(to) >= from.distSqr(to)) {
            return Optional.empty();
        }

        return Optional.of(new HiveMemory.VentRoute(route.entrance(), route.exit()));
    }

    private static @Nullable VentRoute findVentRoute(
        Level level,
        HiveMemory hive,
        RouteMap map,
        BlockPos from,
        BlockPos to
    ) {
        var portal = map.portal();
        var start = map.locate(from);
        var end = map.locate(to);

        if (start < 0 && portal >= 0 && map.nodes.get(portal).distSqr(from) <= PORTAL_RANGE_SQR) {
            start = portal;
        }

        if (end < 0) {
            end = portal;
        }

        if (start < 0 || end < 0) {
            return null;
        }

        var route = map.route(start, end);

        if (route.size() < MIN_VENT_GAIN) {
            return null;
        }

        var steps = new HashMap<BlockPos, Integer>();

        for (var vent : hive.getVentPositions()) {
            var step = nearestStep(route, vent);

            if (step >= 0) {
                steps.put(vent, step);
            }
        }

        VentRoute best = null;
        var bestGain = MIN_VENT_GAIN - 1;

        for (var entry : steps.entrySet()) {
            if (entry.getValue() > MAX_VENT_APPROACH) {
                continue;
            }

            for (var exit : hive.getVentExits(entry.getKey())) {
                var gain = steps.getOrDefault(exit, -1) - entry.getValue();

                if (gain <= bestGain) {
                    continue;
                }

                var opening = VentCrawl.findOpening(level, entry.getKey());

                if (opening != null && VentCrawl.findOpening(level, exit) != null) {
                    bestGain = gain;
                    best = new VentRoute(entry.getKey(), opening, exit);
                }
            }
        }

        return best;
    }

    private static int nearestStep(List<BlockPos> route, BlockPos vent) {
        var nearest = -1;
        var nearestDistance = VENT_ROUTE_RANGE_SQR;

        for (var i = 0; i < route.size(); i++) {
            var distance = route.get(i).distSqr(vent);

            if (distance <= nearestDistance) {
                nearestDistance = distance;
                nearest = i;
            }
        }

        return nearest;
    }

    private static boolean isUnderground(AbstractAlienEntity mob, BlockPos position) {
        return mob.level() instanceof ServerLevel level
            && HiveTerrain.depthBelowSurface(level, position) >= BURIED_DEPTH;
    }

    private static @Nullable BlockPos findWaypoint(RouteMap map, BlockPos from, BlockPos to, boolean underground) {
        var start = map.locate(from);
        var end = map.locate(to);

        if (start < 0 && end < 0) {
            return null;
        }

        if (start < 0 || end < 0) {
            var portal = map.portal();

            if (portal < 0) {
                return null;
            }

            var mouth = map.nodes.get(portal);
            var strayed = start < 0 && underground && from.getY() < mouth.getY() - BURIED_DEPTH
                ? map.nearest(from)
                : -1;

            if (strayed >= 0) {
                if (map.nodes.get(strayed).distSqr(from) > PASSED_RANGE_SQR) {
                    return map.nodes.get(strayed);
                }
                start = strayed;
            } else if (start < 0) {
                if (mouth.distSqr(from) > PORTAL_RANGE_SQR) {
                    return mouth;
                }
                start = portal;
            } else {
                if (mouth.distSqr(from) <= PORTAL_RANGE_SQR) {
                    return null;
                }
                end = portal;
            }
        }

        var route = map.route(start, end);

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

            for (var i = 0; i < offsets.length; i++) {
                var path = sections.get(i).openPath();
                offsets[i] = nodes.size();

                for (var step = 0; step < path.size(); step++) {
                    nodes.add(path.get(step));
                    links.add(new ArrayList<>());

                    if (step > 0) {
                        link(nodes.size() - 2, nodes.size() - 1);
                    }
                }
            }

            for (var i = 0; i < offsets.length; i++) {
                var hollow = sections.get(i);

                if (hollow.kind().isHollow() && !hollow.openPath().isEmpty()) {
                    linkPassages(i, (hollow.kind().radius() + 3.0D) * (hollow.kind().radius() + 3.0D));
                }
            }
        }

        private void linkPassages(int hollow, double rangeSqr) {
            var center = nodes.get(offsets[hollow]);

            for (var i = 0; i < offsets.length; i++) {
                var size = sections.get(i).openPath().size();

                if (i == hollow || size == 0) {
                    continue;
                }

                for (var end : new int[] { offsets[i], offsets[i] + size - 1 }) {
                    if (nodes.get(end).distSqr(center) <= rangeSqr) {
                        link(offsets[hollow], end);
                    }
                }
            }
        }

        private void link(int first, int second) {
            links.get(first).add(second);
            links.get(second).add(first);
        }

        private int portal() {
            for (var i = 0; i < offsets.length; i++) {
                if (sections.get(i).kind() == HiveSection.Kind.ENTRANCE && !sections.get(i).openPath().isEmpty()) {
                    return offsets[i];
                }
            }

            return -1;
        }

        private int nearest(BlockPos pos) {
            var nearest = -1;
            var nearestDistance = REJOIN_RANGE_SQR;

            for (var i = 0; i < nodes.size(); i++) {
                var distance = nodes.get(i).distSqr(pos);

                if (distance <= nearestDistance) {
                    nearestDistance = distance;
                    nearest = i;
                }
            }

            return nearest;
        }

        private int locate(BlockPos pos) {
            var nearest = -1;
            var nearestDistance = Double.MAX_VALUE;

            for (var i = 0; i < offsets.length; i++) {
                var section = sections.get(i);

                if (!section.isInterior(pos) && !section.isLining(pos)) {
                    continue;
                }

                var size = section.openPath().size();

                for (var step = 0; step < size; step++) {
                    var distance = nodes.get(offsets[i] + step).distSqr(pos);

                    if (distance < nearestDistance) {
                        nearestDistance = distance;
                        nearest = offsets[i] + step;
                    }
                }
            }

            return nearest;
        }

        private List<BlockPos> route(int start, int end) {
            var previous = new int[nodes.size()];
            Arrays.fill(previous, -1);
            previous[end] = end;
            var queue = new ArrayDeque<Integer>();
            queue.add(end);

            while (!queue.isEmpty() && previous[start] < 0) {
                var node = queue.poll();

                for (var next : links.get(node)) {
                    if (previous[next] < 0) {
                        previous[next] = node;
                        queue.add(next);
                    }
                }
            }

            var route = new ArrayList<BlockPos>();

            if (previous[start] < 0) {
                return route;
            }

            for (var node = start; node != end; node = previous[node]) {
                route.add(nodes.get(node));
            }

            route.add(nodes.get(end));
            return route;
        }
    }
}
