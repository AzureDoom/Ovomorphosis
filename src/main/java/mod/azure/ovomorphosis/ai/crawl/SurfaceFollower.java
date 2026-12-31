package mod.azure.ovomorphosis.ai.crawl;

import com.google.common.collect.ImmutableList;

import java.util.ArrayList;
import java.util.List;
import javax.annotation.Nullable;

public final class SurfaceFollower {

    public enum Motion {
        WALK,
        CLING,
        AIR,
        LEAP,
        SWIM
    }

    public enum Progress {
        MOVING,
        FINISHED,
        STUCK
    }

    private static final double CORNER_TOLERANCE = 0.05D;

    private static final double SURFACE_GAP = 0.01D;

    private static final double ADHESION = 0.06D;

    private static final double MAX_STEP_DOWN = 0.35D;

    private static final double LANDING_HEIGHT = 0.65D;

    private static final int STUCK_TICKS = 12;

    private static final int MAX_AIR_TICKS = 60;

    private static final int MAX_SHORTCUT = 6;

    private static final int CROUCH_TICKS = 6;

    private static final int MAX_LATE_TICKS = 5;

    private static final double LEAP_LANDING = 0.2D;

    private static final double MAX_LEAP_SPEED = 1.1D;

    private static final double SAMPLE_SPACING = 0.2D;

    private final SurfaceGrid grid;

    private final int bodyHeight;

    private final double standingHeight;

    private final double cubeHalf;

    private final double walkHalf;

    private List<SurfaceNode> path = ImmutableList.of();

    private int index;

    private boolean roundingCorner;

    private boolean leftLedge;

    private int airTicks;

    private int stuckTicks;

    private int crouchTicks;

    private int leapTicks;

    private @Nullable SurfaceLeap leap;

    private boolean leapFailed;

    private double closest;

    private double targetX;

    private double targetY;

    private double targetZ;

    private boolean alignX;

    private boolean alignY;

    private boolean alignZ;

    private int face = SurfaceFace.DOWN;

    private Motion motion = Motion.WALK;

    private double velocityX;

    private double velocityY;

    private double velocityZ;

    public SurfaceFollower(SurfaceGrid grid, int bodyHeight, double standingHeight, double cubeHalf, double walkHalf) {
        this.grid = grid;
        this.bodyHeight = bodyHeight;
        this.standingHeight = standingHeight;
        this.cubeHalf = cubeHalf;
        this.walkHalf = walkHalf;
    }

    public void follow(List<SurfaceNode> path) {
        follow(path, false);
    }

    public void follow(List<SurfaceNode> path, boolean returnToStart) {
        cancelLeap();
        this.path = path;
        this.index = 0;

        if (!path.isEmpty()) {
            this.face = path.get(0).face();
            advance();

            if (returnToStart) {
                this.index = 0;
            }
        }
    }

    public boolean isLeaping() {
        return leap != null;
    }

    public boolean isCrouching() {
        return crouchTicks > 0 && leap == null;
    }

    public void finishLeapOnly() {
        path = new ArrayList<>(path.subList(0, index + 1));
    }

    public void cancelLeap() {
        crouchTicks = 0;
        leapTicks = 0;
        leap = null;
        leapFailed = false;
    }

    public SurfaceNode keepOnly(int nodes) {
        SurfaceMove move = path.get(index).move();

        if (move == SurfaceMove.FALL || move == SurfaceMove.LEAP) {
            path = new ArrayList<>(path.subList(0, index + 1));
        } else {
            path = new ArrayList<>(path.subList(0, Math.min(path.size(), index + nodes)));
        }

        return path.get(path.size() - 1);
    }

    public void extend(List<SurfaceNode> continuation) {
        ArrayList<SurfaceNode> extended = new ArrayList<>(path);
        extended.addAll(continuation.subList(1, continuation.size()));
        path = extended;
    }

    public boolean hasPath() {
        return index < path.size();
    }

    public SurfaceNode current() {
        return path.get(index);
    }

    public SurfaceNode last() {
        return path.get(path.size() - 1);
    }

    public int remaining() {
        return path.size() - index;
    }

    public int face() {
        return face;
    }

    public Motion motion() {
        return motion;
    }

    public double velocityX() {
        return velocityX;
    }

    public double velocityY() {
        return velocityY;
    }

    public double velocityZ() {
        return velocityZ;
    }

    public double targetX() {
        return targetX;
    }

    public double targetY() {
        return targetY;
    }

    public double targetZ() {
        return targetZ;
    }

    public Progress tick(double x, double y, double z, boolean onGround, double speed) {
        velocityX = 0.0D;
        velocityY = 0.0D;
        velocityZ = 0.0D;

        for (int guard = 0; guard < 8; guard++) {
            if (!hasPath()) {
                return Progress.FINISHED;
            }

            if (!steer(x, y, z, onGround, speed)) {
                break;
            }
        }

        if (!hasPath()) {
            return Progress.FINISHED;
        }

        return trackProgress(x, y, z) ? Progress.MOVING : Progress.STUCK;
    }

    private boolean trackProgress(double x, double y, double z) {
        if (leapFailed) {
            return false;
        }

        if (leap != null || crouchTicks > 0) {
            return true;
        }

        if (motion == Motion.AIR) {
            return ++airTicks < MAX_AIR_TICKS;
        }

        airTicks = 0;

        double distance = distance(x, y, z, motion != Motion.WALK);

        if (distance < closest - 0.02D) {
            closest = distance;
            stuckTicks = 0;
            return true;
        }

        return ++stuckTicks < STUCK_TICKS;
    }

    private double distance(double x, double y, double z, boolean vertical) {
        double dx = targetX - x;
        double dy = vertical ? targetY - y : 0.0D;
        double dz = targetZ - z;
        return Math.sqrt(dx * dx + dy * dy + dz * dz);
    }

    private boolean steer(double x, double y, double z, boolean onGround, double speed) {
        SurfaceNode node = current();

        switch (node.move()) {
            case OUTER_CORNER:
            case CLIMB_OVER:
                return steerOuterCorner(node, x, y, z, speed);
            case FALL:
                return steerFall(node, x, y, z, onGround, speed);
            case LEAP:
                return steerLeap(node, x, y, z, speed);
            case SWIM:
                return steerSwim(node, x, y, z, speed);
            case STEP_UP:
                return steerStepUp(node, x, y, z, speed);
            default:
                return steerSurface(node, x, y, z, speed);
        }
    }

    private boolean steerSurface(SurfaceNode node, double x, double y, double z, double speed) {
        face = node.face();

        if (node.move() == SurfaceMove.SLIDE) {
            skipAhead(x, y, z);
            node = current();
        }

        if (grid.cell(node.x(), node.y(), node.z()) == SurfaceGrid.FLUID && face == SurfaceFace.DOWN) {
            return steerSwim(node, x, y, z, speed);
        }

        aimAtSurface(node);
        motion = canWalkTo(x, y, z, node) ? Motion.WALK : Motion.CLING;

        boolean isCorner = node.move() == SurfaceMove.INNER_CORNER || node.move() == SurfaceMove.START
            || isCornerNext();
        double tolerance = isCorner ? CORNER_TOLERANCE : Math.max(0.25D, speed * 0.5D);
        boolean ignoreVertical = motion == Motion.WALK || face == SurfaceFace.DOWN;

        if (distance(x, y, z, !ignoreVertical) <= tolerance) {
            advance();
            return true;
        }

        moveTowards(x, y, z, speed, motion == Motion.CLING);
        return false;
    }

    private boolean steerStepUp(SurfaceNode node, double x, double y, double z, double speed) {
        face = SurfaceFace.DOWN;
        motion = Motion.WALK;
        aimAtSurface(node);

        if (distance(x, y, z, false) <= Math.max(0.25D, speed * 0.5D) && y > node.y()) {
            advance();
            return true;
        }

        moveTowards(x, y, z, speed, false);
        return false;
    }

    private boolean steerOuterCorner(SurfaceNode node, double x, double y, double z, double speed) {
        SurfaceNode previous = path.get(index - 1);
        int climbed = node.move() == SurfaceMove.CLIMB_OVER ? sideTowards(previous, node) : previous.face();
        int edgeX = node.x() - SurfaceFace.stepX(climbed);
        int edgeY = node.y() - SurfaceFace.stepY(climbed);
        int edgeZ = node.z() - SurfaceFace.stepZ(climbed);

        if (!roundingCorner) {
            face = climbed;
            motion = Motion.CLING;
            aim(edgeX, edgeY, edgeZ, climbed);

            if (node.face() == SurfaceFace.DOWN) {
                liftOntoRaisedFloor(node.x(), node.y(), node.z());
            }

            if (distance(x, y, z, true) > CORNER_TOLERANCE) {
                moveTowards(x, y, z, speed, false);
                return false;
            }

            roundingCorner = true;
            closest = Double.MAX_VALUE;
        }

        face = node.face();
        motion = Motion.CLING;
        aimAtSurface(node);

        if (distance(x, y, z, true) <= CORNER_TOLERANCE) {
            advance();
            return true;
        }

        moveTowards(x, y, z, speed, false);
        return false;
    }

    private static int sideTowards(SurfaceNode from, SurfaceNode to) {
        for (int side = SurfaceFace.NORTH; side < SurfaceFace.COUNT; side++) {
            if (
                to.x() - from.x() == SurfaceFace.stepX(side) && to.z() - from.z() == SurfaceFace.stepZ(side)
            ) {
                return side;
            }
        }

        return from.face();
    }

    private boolean steerFall(SurfaceNode node, double x, double y, double z, boolean onGround, double speed) {
        alignX = false;
        alignY = false;
        alignZ = false;
        targetX = node.centerX();
        targetY = node.y() + cubeHalf;
        targetZ = node.centerZ();

        if (!leftLedge) {
            if (distance(x, y, z, false) > CORNER_TOLERANCE && y - targetY > 0.5D) {
                face = path.get(index - 1).face();
                targetY = y;
                motion = face == SurfaceFace.DOWN && hasHeadroom(x, y, z) ? Motion.WALK : Motion.CLING;
                moveTowards(x, y, z, speed, false);
                return false;
            }

            leftLedge = true;
        }

        face = SurfaceFace.DOWN;
        motion = Motion.AIR;

        if (
            y - targetY < LANDING_HEIGHT && (onGround || grid.cell(node.x(), node.y(), node.z()) == SurfaceGrid.FLUID)
        ) {
            advance();
            return true;
        }

        velocityX = clamp(targetX - x, speed * 0.5D);
        velocityZ = clamp(targetZ - z, speed * 0.5D);
        return false;
    }

    private boolean steerLeap(SurfaceNode node, double x, double y, double z, double speed) {
        SurfaceNode origin = path.get(index - 1);

        if (leap == null) {
            face = origin.face();
            aimAtSurface(origin);
            motion = canWalkTo(x, y, z, origin) ? Motion.WALK : Motion.CLING;

            if (crouchTicks == 0 && distance(x, y, z, face != SurfaceFace.DOWN) > LEAP_LANDING) {
                moveTowards(x, y, z, speed, motion == Motion.CLING);
                return false;
            }

            if (++crouchTicks <= CROUCH_TICKS) {
                moveTowards(targetX, targetY, targetZ, 0.0D, motion == Motion.CLING);
                return false;
            }

            aimAtSurface(node);
            leap = new SurfaceLeap(x, y, z, targetX, targetY, targetZ);

            if (!leap.isClear(grid, cubeHalf)) {
                leap = null;
                leapFailed = true;
                return false;
            }
        }

        aimAtSurface(node);

        if (leapTicks > 0 && distance(x, y, z, true) <= LEAP_LANDING) {
            face = node.face();
            motion = face == SurfaceFace.DOWN ? Motion.WALK : Motion.CLING;
            advance();
            return true;
        }

        int ticks = leap.ticks();

        if (++leapTicks > ticks + MAX_LATE_TICKS) {
            leapFailed = true;
            return false;
        }

        double progress = Math.min(1.0D, leapTicks / (double) ticks);
        face = node.face();
        motion = Motion.LEAP;
        velocityX = clamp(leap.x(progress) - x, MAX_LEAP_SPEED);
        velocityY = clamp(leap.y(progress) - y, MAX_LEAP_SPEED);
        velocityZ = clamp(leap.z(progress) - z, MAX_LEAP_SPEED);
        return false;
    }

    private boolean steerSwim(SurfaceNode node, double x, double y, double z, double speed) {
        face = SurfaceFace.DOWN;
        motion = Motion.SWIM;
        alignX = false;
        alignY = false;
        alignZ = false;
        targetX = node.centerX();
        targetY = node.centerY();
        targetZ = node.centerZ();

        if (distance(x, y, z, true) <= 0.35D) {
            advance();
            return true;
        }

        moveTowards(x, y, z, speed * 0.7D, false);
        return false;
    }

    private void aimAtSurface(SurfaceNode node) {
        aim(node.x(), node.y(), node.z(), node.face());
    }

    private void aim(int x, int y, int z, int towards) {
        double reach = 0.5D - cubeHalf - SURFACE_GAP;
        targetX = x + 0.5D + SurfaceFace.stepX(towards) * reach;
        targetY = y + 0.5D + SurfaceFace.stepY(towards) * reach;
        targetZ = z + 0.5D + SurfaceFace.stepZ(towards) * reach;
        liftOntoRaisedFloor(x, y, z);

        alignY = towards != SurfaceFace.DOWN && grid.floorHeight(x, y, z) > 0.0D;
        alignX = false;
        alignZ = false;

        if (grid.isTight(x, y, z)) {
            double shiftX = grid.doorwayShiftX(x, y, z);
            double shiftZ = grid.doorwayShiftZ(x, y, z);
            targetX = shiftX == 0.0D ? targetX : x + 0.5D + shiftX;
            targetZ = shiftZ == 0.0D ? targetZ : z + 0.5D + shiftZ;
            alignX = shiftX != 0.0D;
            alignZ = shiftZ != 0.0D;
        }
    }

    private void liftOntoRaisedFloor(int x, int y, int z) {
        if (grid.cell(x, y, z) == SurfaceGrid.RAISED_FLOOR) {
            targetY = Math.max(targetY, y + grid.floorHeight(x, y, z) + cubeHalf + SURFACE_GAP);
        }
    }

    private void moveTowards(double x, double y, double z, double speed, boolean adhere) {
        double dx = targetX - x;
        double dy = targetY - y;
        double dz = targetZ - z;

        if (motion == Motion.WALK || adhere && face == SurfaceFace.DOWN) {
            dy = 0.0D;
        }

        double distance = Math.sqrt(dx * dx + dy * dy + dz * dz);

        if (distance > 1.0E-5D) {
            double scale = Math.min(speed, distance) / distance;
            velocityX = dx * scale;
            velocityY = dy * scale;
            velocityZ = dz * scale;
        }

        if (alignX) {
            velocityX = clamp(dx, speed);
        }

        if (alignY) {
            velocityY = clamp(dy, speed);
        }

        if (alignZ) {
            velocityZ = clamp(dz, speed);
        }

        if (adhere) {
            double pull = face == SurfaceFace.DOWN ? MAX_STEP_DOWN : ADHESION;
            velocityX += SurfaceFace.stepX(face) * pull;
            velocityY += SurfaceFace.stepY(face) * pull;
            velocityZ += SurfaceFace.stepZ(face) * pull;
        }
    }

    private boolean canWalkTo(double x, double y, double z, SurfaceNode node) {
        return node.face() == SurfaceFace.DOWN && hasHeadroom(x, Math.min(y, node.centerY()), z);
    }

    private boolean hasStandingRoom(int x, int y, int z) {
        return hasStandingRoom(x, y, z, grid.floorHeight(x, y, z));
    }

    private boolean hasStandingRoom(int x, int y, int z, double height) {
        int cells = height == 0.0D
            ? bodyHeight
            : Math.max(bodyHeight, (int) Math.ceil(standingHeight + height - 0.02D));
        return grid.canStand(x, y, z, cells);
    }

    private double highestFloor(double x, int cellY, double z, double half) {
        double highest = 0.0D;

        for (int cellX = floor(x - half); cellX <= floor(x + half); cellX++) {
            for (int cellZ = floor(z - half); cellZ <= floor(z + half); cellZ++) {
                highest = Math.max(highest, grid.floorHeight(cellX, cellY, cellZ));
            }
        }

        return highest;
    }

    private boolean hasHeadroom(double x, double y, double z) {
        double dx = targetX - x;
        double dz = targetZ - z;
        int steps = Math.max(1, (int) Math.ceil(Math.sqrt(dx * dx + dz * dz) / SAMPLE_SPACING));
        int cellY = floor(y);
        double half = walkHalf - 0.02D;

        for (int i = 0; i <= steps; i++) {
            double sampleX = x + dx * i / steps;
            double sampleZ = z + dz * i / steps;
            double height = highestFloor(sampleX, cellY, sampleZ, half);

            for (int cellX = floor(sampleX - half); cellX <= floor(sampleX + half); cellX++) {
                for (int cellZ = floor(sampleZ - half); cellZ <= floor(sampleZ + half); cellZ++) {
                    if (
                        grid.isTight(cellX, cellY, cellZ)
                            || grid.isPassable(cellX, cellY, cellZ) && !hasStandingRoom(cellX, cellY, cellZ, height)
                    ) {
                        return false;
                    }
                }
            }
        }

        return true;
    }

    public @Nullable SurfaceNode ahead(double x, double z, double distance) {
        for (int i = index; i < path.size(); i++) {
            SurfaceNode node = path.get(i);
            double dx = node.centerX() - x;
            double dz = node.centerZ() - z;

            if (dx * dx + dz * dz >= distance * distance) {
                return node;
            }
        }

        return null;
    }

    private boolean isCornerNext() {
        return index + 1 < path.size() && path.get(index + 1).move() != SurfaceMove.SLIDE;
    }

    private void advance() {
        index++;
        cancelLeap();
        roundingCorner = false;
        leftLedge = false;
        airTicks = 0;
        stuckTicks = 0;
        closest = Double.MAX_VALUE;
    }

    private void skipAhead(double x, double y, double z) {
        SurfaceNode from = current();
        boolean upright = hasStandingRoom(from.x(), from.y(), from.z());
        int limit = Math.min(path.size() - 1, index + MAX_SHORTCUT);
        int furthest = index;

        for (int candidate = index + 1; candidate <= limit; candidate++) {
            SurfaceNode node = path.get(candidate);

            if (node.move() != SurfaceMove.SLIDE || node.face() != from.face()) {
                break;
            }

            if (isDoorway(from) || isDoorway(node)) {
                break;
            }

            if (from.face() == SurfaceFace.DOWN && node.y() != from.y()) {
                break;
            }

            if (isClear(x, y, z, node, upright)) {
                furthest = candidate;
            }
        }

        if (furthest != index) {
            index = furthest;
            stuckTicks = 0;
            closest = Double.MAX_VALUE;
        }
    }

    private boolean isDoorway(SurfaceNode node) {
        return grid.isTight(node.x(), node.y(), node.z());
    }

    public List<SurfaceNode> upcoming(int nodes) {
        return hasPath() ? path.subList(index, Math.min(path.size(), index + nodes)) : ImmutableList.of();
    }

    private boolean isClear(double x, double y, double z, SurfaceNode node, boolean upright) {
        aimAtSurface(node);

        double dx = targetX - x;
        double dy = targetY - y;
        double dz = targetZ - z;
        int steps = Math.max(1, (int) Math.ceil(Math.sqrt(dx * dx + dy * dy + dz * dz) / SAMPLE_SPACING));
        double half = (upright ? walkHalf : cubeHalf) + 0.02D;

        for (int i = 0; i <= steps; i++) {
            double progress = i / (double) steps;

            if (!isFootprintClear(x + dx * progress, y + dy * progress, z + dz * progress, node, half, upright)) {
                return false;
            }
        }

        return true;
    }

    private boolean isFootprintClear(
        double x,
        double y,
        double z,
        SurfaceNode node,
        double half,
        boolean upright
    ) {
        boolean onFloor = node.face() == SurfaceFace.DOWN;
        double height = upright && onFloor ? highestFloor(x, node.y(), z, half) : 0.0D;

        for (int first = -1; first <= 1; first += 2) {
            for (int second = -1; second <= 1; second += 2) {
                int cellX = node.x();
                int cellY = node.y();
                int cellZ = node.z();

                switch (node.face() >> 1) {
                    case 0:
                        cellX = floor(x + first * half);
                        cellZ = floor(z + second * half);
                        break;
                    case 1:
                        cellX = floor(x + first * half);
                        cellY = floor(y + second * half);
                        break;
                    default:
                        cellY = floor(y + first * half);
                        cellZ = floor(z + second * half);
                        break;
                }

                if (
                    !grid.canAttach(cellX, cellY, cellZ, node.face())
                        || grid.cell(cellX, cellY, cellZ) == SurfaceGrid.FLUID
                        || grid.isTight(cellX, cellY, cellZ)
                        || upright && !hasStandingRoom(cellX, cellY, cellZ, height)
                        || !onFloor && y - cubeHalf < cellY + grid.floorHeight(cellX, cellY, cellZ)
                ) {
                    return false;
                }
            }
        }

        return true;
    }

    private static int floor(double value) {
        return (int) Math.floor(value);
    }

    private static double clamp(double value, double limit) {
        return Math.max(-limit, Math.min(limit, value));
    }
}
