package mod.azure.ovomorphosis.ai.crawl;

import com.azure.azurecortex.navigation.movement.MovementController;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.util.Mth;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import org.jetbrains.annotations.Nullable;

import java.util.HashMap;
import java.util.List;
import java.util.Map;

import mod.azure.ovomorphosis.CommonMod;
import mod.azure.ovomorphosis.ai.hive.LossMemory;
import mod.azure.ovomorphosis.entities.AbstractAlienEntity;

public final class SurfaceNavigator {

    public enum Result {
        MOVING,
        ARRIVED,
        UNREACHABLE,
        STUCK
    }

    public enum LeapPhase {
        NONE,
        CROUCH,
        FLIGHT
    }

    private static final int MAX_EXPANSIONS = 12000;

    private static final int MIN_BUDGET = 800;

    private static final int GRID_LIFETIME = 10;

    private static final int REPATH_TICKS = 20;

    private static final int FAILED_REPATH_TICKS = 15;

    private static final int LOOKAHEAD_NODES = 3;

    private static final int AVOID_TICKS = 200;

    private static final int MAX_STUCK = 6;

    private static final int UNSTICK_ATTEMPT = 3;

    private static final double STUCK_RANGE_SQR = 3.0D * 3.0D;

    private static final double DOOR_REACH_SQR = 1.8D * 1.8D;

    private static final int DOOR_LOOKAHEAD = 3;

    private static final double FACING_DISTANCE = 2.5D;

    private static final float TURN_SPEED = 20.0F;

    private static final int LEAP_REST_TICKS = 80;

    private static final double COASTING_SPEED = 0.3D;

    private static final int STYLE_TICKS = 200;

    private static final int GOAL_DROP = 6;

    private static final double DIRECT_RANGE_SQR = 8.0D * 8.0D;

    private static final double SETTLED_RANGE_SQR = 0.75D * 0.75D;

    private static final double HOLD_PULL = 0.05D;

    private static final double RETURN_SPEED = 0.15D;

    private static final double FLOOR_PULL = 0.35D;

    private static final double MIN_EXTERNAL_PUSH_SQR = 0.12D * 0.12D;

    private static final double[] STAND_OFFSETS = { 0.0D, 0.06D, -0.06D, 0.12D, -0.12D };

    private final AbstractAlienEntity mob;

    private final LevelSurfaceGrid grid;

    private final Map<Long, Long> avoided = new HashMap<>();

    private @Nullable SurfaceFollower follower;

    private @Nullable SurfacePathfinder search;

    private boolean searchContinuesPath;

    private boolean returnToStart;

    private @Nullable BlockPos goal;

    private BlockPos searchedGoal = BlockPos.ZERO;

    private @Nullable BlockPos settledGoal;

    private Vec3 settledPosition = Vec3.ZERO;

    private boolean partial;

    private int gridAge;

    private int repathCooldown;

    private boolean awaitingRetry;

    private int stuckCount;

    private Vec3 stuckPosition = Vec3.ZERO;

    private long styleExpiry;

    private SurfaceRouteStyle style = SurfaceRouteStyle.DIRECT;

    private boolean driven;

    private long nextLeapTime;

    private LeapPhase leapPhase = LeapPhase.NONE;

    private double followerHalf;

    private int followerHeight;

    public SurfaceNavigator(AbstractAlienEntity mob) {
        this.mob = mob;
        this.grid = new LevelSurfaceGrid(mob);
    }

    public Result moveTo(BlockPos destination, double radius, double speed) {
        return moveTo(destination, radius, speed, null);
    }

    public Result moveTo(
        BlockPos destination,
        double radius,
        double speed,
        @Nullable SurfaceRouteStyle forcedStyle
    ) {
        driven = true;

        if (++gridAge >= GRID_LIFETIME && search == null) {
            gridAge = 0;
            grid.clear();
        }

        if (repathCooldown > 0) {
            repathCooldown--;
        }

        prepareFollower();
        goal = settle(destination);

        if ((isWithin(goal, radius) || isSettledAt(goal)) && !mob.isInAirBetweenSurfaces()) {
            clearRoute();
            hold();
            return Result.ARRIVED;
        }

        var outcome = updateRoute(radius, forcedStyle);

        if (outcome != null) {
            hold();
            return outcome;
        }

        if (!follower.hasPath()) {
            hold();
            return Result.MOVING;
        }

        openDoorsAhead();

        return switch (advanceFollower(speed)) {
            case MOVING -> {
                applyMotion();
                yield Result.MOVING;
            }
            case FINISHED -> finishRoute();
            case STUCK -> avoidCurrentNode();
        };
    }

    private void openDoorsAhead() {
        for (var node : follower.upcoming(DOOR_LOOKAHEAD)) {
            var x = node.centerX() - mob.getX();
            var y = node.centerY() - mob.getY() - mob.getCrawlHalf();
            var z = node.centerZ() - mob.getZ();

            if (x * x + y * y + z * z <= DOOR_REACH_SQR) {
                grid.openDoor(node.x(), node.y(), node.z());
            }
        }
    }

    private SurfaceFollower.Progress advanceFollower(double speed) {
        var wasLeaping = follower.isLeaping();
        var progress = follower.tick(
            mob.getX(),
            mob.getY() + mob.getCrawlHalf(),
            mob.getZ(),
            mob.onGround(),
            mob.isCompact() ? Math.min(speed, mob.getMaxCrawlSpeed()) : speed
        );

        if (wasLeaping && !follower.isLeaping()) {
            land();
        }

        updateLeapPhase();
        return progress;
    }

    private void land() {
        var landing = Direction.values()[follower.face()];

        if (landing != Direction.DOWN) {
            mob.setClinging(true, landing);
            mob.setDeltaMovement(Vec3.atLowerCornerOf(landing.getUnitVec3i()).scale(HOLD_PULL));
        } else {
            mob.setDeltaMovement(0.0D, -FLOOR_PULL, 0.0D);
        }
    }

    private void updateLeapPhase() {
        var phase = follower == null
            ? LeapPhase.NONE
            : follower.isLeaping()
                ? LeapPhase.FLIGHT
                : follower.isCrouching() ? LeapPhase.CROUCH : LeapPhase.NONE;

        if (phase == leapPhase) {
            return;
        }

        leapPhase = phase;

        if (phase == LeapPhase.FLIGHT) {
            nextLeapTime = mob.level().getGameTime() + LEAP_REST_TICKS;
        }

        mob.onSurfaceLeap(phase);
    }

    private void cancelLeap() {
        if (follower != null) {
            follower.cancelLeap();
            updateLeapPhase();
        }
    }

    public void stop() {
        clearRoute();
        stuckCount = 0;
    }

    public int remainingNodes() {
        return follower == null ? 0 : follower.remaining();
    }

    public void release() {
        cancelLeap();
        clearRoute();

        if (mob.isClinging()) {
            mob.setClinging(false, Direction.DOWN);
        }
    }

    public boolean grabSurface() {
        if (mob.isClinging()) {
            return true;
        }

        grid.clear();
        var x = Mth.floor(mob.getX());
        var y = Mth.floor(mob.getY() + mob.getCrawlHalf());
        var z = Mth.floor(mob.getZ());

        for (var direction : Direction.values()) {
            if (direction != Direction.DOWN && grid.canAttach(x, y, z, direction.ordinal())) {
                clearRoute();
                settleIntoCube();
                mob.setClinging(true, direction);
                mob.setDeltaMovement(Vec3.atLowerCornerOf(direction.getUnitVec3i()).scale(HOLD_PULL));
                return true;
            }
        }

        return false;
    }

    public void afterBrainTick() {
        if (mob.isPassenger() || mob.noPhysics) {
            release();
            mob.setCompact(false);
            driven = false;
            return;
        }

        if (!mob.isAlive() || mob.isInWater() && !driven) {
            release();
        }

        if (driven) {
            driven = false;
            return;
        }

        clearRoute();

        if (follower != null && follower.isLeaping()) {
            coast();
            return;
        }

        if (!mob.isClinging()) {
            tryStand();
            return;
        }

        var push = mob.getDeltaMovement();

        if (push.horizontalDistanceSqr() > MIN_EXTERNAL_PUSH_SQR) {
            if (mob.getAttachFace() != Direction.DOWN) {
                release();
            } else if (!tryStand()) {
                mob.setDeltaMovement(push.x, -FLOOR_PULL, push.z);
            }
            return;
        }

        hold();
    }

    private void coast() {
        switch (advanceFollower(COASTING_SPEED)) {
            case MOVING -> applyMotion();
            case FINISHED -> clearRoute();
            case STUCK -> abandonLeap();
        }
    }

    private void abandonLeap() {
        cancelLeap();
        clearRoute();
        grabSurface();
    }

    private void prepareFollower() {
        var half = mob.getCrawlHalf();
        var height = Mth.ceil(mob.getUprightDimensions().height() - 0.05F);

        if (follower != null && follower.isLeaping()) {
            return;
        }

        if (follower == null || Math.abs(followerHalf - half) > 0.02D || followerHeight != height) {
            followerHalf = half;
            followerHeight = height;
            follower = new SurfaceFollower(
                grid,
                height,
                mob.getUprightDimensions().height(),
                half,
                mob.getUprightDimensions().width() * 0.5D
            );
            search = null;
        }
    }

    private @Nullable Result updateRoute(double radius, @Nullable SurfaceRouteStyle forcedStyle) {
        if (search == null && needsRoute()) {
            startSearch(radius, forcedStyle);
        }

        if (search == null) {
            return null;
        }

        var config = CommonMod.getConfig();
        var budget = config.enableIncrementalPathfinding
            ? Math.max(MIN_BUDGET, config.incrementalPathfindingNodeBudget)
            : MAX_EXPANSIONS;
        var status = search.step(budget);

        if (status == SurfacePathfinder.Status.SEARCHING) {
            return null;
        }

        var found = search;
        search = null;

        if (status == SurfacePathfinder.Status.FAILED) {
            repathCooldown = FAILED_REPATH_TICKS;
            awaitingRetry = true;

            if (follower.hasPath()) {
                return null;
            }

            return Result.UNREACHABLE;
        }

        partial = status == SurfacePathfinder.Status.PARTIAL;
        repathCooldown = REPATH_TICKS;
        settledGoal = null;

        if (searchContinuesPath && follower.hasPath()) {
            follower.extend(found.path());
        } else {
            follower.follow(found.path(), returnToStart);
            returnToStart = false;
        }

        return follower.hasPath() ? null : finishRoute();
    }

    private boolean needsRoute() {
        if (!follower.hasPath()) {
            return !awaitingRetry || repathCooldown <= 0 || !searchedGoal.equals(goal);
        }

        if (repathCooldown > 0) {
            return false;
        }

        var drift = searchedGoal.distSqr(goal);
        var allowed = Math.max(1.0D, follower.remaining() * 0.15D);
        return drift > allowed * allowed;
    }

    private void startSearch(double radius, @Nullable SurfaceRouteStyle forcedStyle) {
        var now = mob.level().getGameTime();
        avoided.values().removeIf(expiry -> expiry <= now);

        SurfaceNode start;
        searchContinuesPath = follower.hasPath();

        if (searchContinuesPath) {
            start = follower.keepOnly(LOOKAHEAD_NODES);
        } else {
            grid.clear();
            gridAge = 0;
            start = locate();
            returnToStart = false;

            if (mob.isClinging() && !isAttachable()) {
                var corner = nearestCorner();

                if (corner != null) {
                    start = corner;
                    returnToStart = true;
                }
            }
        }

        if (start == null) {
            return;
        }

        searchedGoal = goal;
        awaitingRetry = false;
        var routeStyle = chooseStyle(forcedStyle, now);
        search = new SurfacePathfinder(
            grid,
            start,
            goal.getX(),
            goal.getY(),
            goal.getZ(),
            radius,
            followerHeight,
            routeStyle,
            MAX_EXPANSIONS,
            avoided.keySet()
        );
        search.avoiding(mob.getKillZones(), LossMemory.AVOID_RADIUS);

        if (mob.canLeapBetweenSurfaces() && routeStyle != SurfaceRouteStyle.CARRYING && now >= nextLeapTime) {
            search.withLeaps(mob.getRandom().nextInt() | 1L);
        }
    }

    private SurfaceRouteStyle chooseStyle(@Nullable SurfaceRouteStyle forcedStyle, long now) {
        if (forcedStyle != null) {
            return forcedStyle;
        }

        if (goal.distToCenterSqr(mob.position()) < DIRECT_RANGE_SQR) {
            return SurfaceRouteStyle.DIRECT;
        }

        if (now >= styleExpiry) {
            styleExpiry = now + STYLE_TICKS;
            var roll = mob.getRandom().nextFloat();
            style = roll < 0.3F
                ? SurfaceRouteStyle.WALL
                : roll < 0.6F
                    ? SurfaceRouteStyle.CEILING
                    : roll < 0.8F ? SurfaceRouteStyle.DIRECT : SurfaceRouteStyle.FLOOR;
        }

        return style;
    }

    private Result finishRoute() {
        hold();

        if (search != null) {
            return Result.MOVING;
        }

        var wasPartial = partial;
        clearRoute();
        stuckCount = 0;
        repathCooldown = 0;

        if (wasPartial) {
            repathCooldown = FAILED_REPATH_TICKS;
            awaitingRetry = true;
            return Result.UNREACHABLE;
        }

        if (goal.distSqr(searchedGoal) > 1.0D) {
            return Result.MOVING;
        }

        settledGoal = goal;
        settledPosition = mob.position();
        return Result.ARRIVED;
    }

    private boolean isSettledAt(BlockPos cell) {
        return cell.equals(settledGoal)
            && mob.position().subtract(settledPosition).lengthSqr() < SETTLED_RANGE_SQR;
    }

    private Result avoidCurrentNode() {
        var node = follower.current();
        avoided.put(
            SurfacePathfinder.key(node.x(), node.y(), node.z(), node.face()),
            mob.level().getGameTime() + AVOID_TICKS
        );
        var midLeap = follower.isLeaping();
        cancelLeap();
        clearRoute();
        grid.clear();
        repathCooldown = 0;

        if (midLeap) {
            grabSurface();
        }

        if (mob.position().subtract(stuckPosition).lengthSqr() > STUCK_RANGE_SQR) {
            stuckCount = 0;
            stuckPosition = mob.position();
        }

        if (++stuckCount == UNSTICK_ATTEMPT) {
            unstick();
        }

        if (stuckCount >= MAX_STUCK) {
            stuckCount = 0;
            return Result.STUCK;
        }

        return Result.MOVING;
    }

    private void unstick() {
        var node = locate();

        if (node == null) {
            return;
        }

        var size = mob.getCrawlHalf() * 2.0D;
        var position = new Vec3(
            node.x() + 0.5D,
            node.y() + grid.floorHeight(node.x(), node.y(), node.z()),
            node.z() + 0.5D
        );

        if (fitsCube(position, size)) {
            mob.setCompact(true);
            mob.setPos(position);
        }
    }

    private @Nullable SurfaceNode locate() {
        return SurfaceLocator.locate(
            grid,
            mob.getX(),
            mob.getY() + mob.getCrawlHalf(),
            mob.getZ(),
            mob.getBbWidth() * 0.5D,
            mob.isClinging() ? mob.getAttachFace().ordinal() : SurfaceFace.DOWN,
            mob.onGround()
        );
    }

    private void applyMotion() {
        var velocity = new Vec3(follower.velocityX(), follower.velocityY(), follower.velocityZ());

        switch (follower.motion()) {
            case WALK -> walk(velocity);
            case CLING -> cling(Direction.values()[follower.face()], velocity);
            case AIR -> {
                if (mob.isClinging()) {
                    mob.setClinging(false, Direction.DOWN);
                }
                tryStand();
                mob.setDeltaMovement(velocity.x, Math.min(0.0D, mob.getDeltaMovement().y), velocity.z);
            }
            case LEAP -> {
                settleIntoCube();
                mob.setClinging(false, Direction.DOWN);
                mob.setCompact(true);
                mob.resetFallDistance();
                mob.setDeltaMovement(velocity);
                face(velocity);
            }
            case SWIM -> {
                if (mob.isClinging()) {
                    mob.setClinging(false, Direction.DOWN);
                }
                fitWhileSwimming();
                mob.setDeltaMovement(velocity.x, velocity.y + 0.02D, velocity.z);
                faceAlongPath();
            }
        }

        mob.needsSync = true;
    }

    private void fitWhileSwimming() {
        var node = follower.current();
        var x = Mth.floor(mob.getX());
        var y = Mth.floor(mob.getY() + mob.getCrawlHalf());
        var z = Mth.floor(mob.getZ());

        if (
            grid.canStand(node.x(), node.y(), node.z(), followerHeight + 1)
                && grid.canStand(x, y, z, followerHeight + 1)
        ) {
            tryStand();
        } else if (!mob.isCompact()) {
            settleIntoCube();
            mob.setCompact(true);
        }
    }

    private void walk(Vec3 velocity) {
        if ((mob.isClinging() || mob.isCompact()) && !tryStand()) {
            cling(Direction.DOWN, new Vec3(velocity.x, -FLOOR_PULL, velocity.z));
            return;
        }

        var steered = MovementController.steerAwayFromDangerEntities(mob, new Vec3(velocity.x, 0.0D, velocity.z));
        mob.setDeltaMovement(steered.x, mob.getDeltaMovement().y, steered.z);
        faceAlongPath();
    }

    private void cling(Direction attach, Vec3 velocity) {
        settleIntoCube();
        mob.setClinging(true, attach);
        mob.setDeltaMovement(velocity);

        var normal = Vec3.atLowerCornerOf(attach.getUnitVec3i());
        var along = velocity.subtract(normal.scale(velocity.dot(normal)));

        if (along.lengthSqr() > 1.0E-4D) {
            mob.setCrawlForward(along.normalize());
            faceAlongPath();
        }
    }

    private void settleIntoCube() {
        var size = mob.getCrawlHalf() * 2.0D;

        if (mob.isCompact() || mob.getUprightDimensions().height() >= size) {
            return;
        }

        if (fitsCube(mob.position(), size)) {
            return;
        }

        var x = Mth.floor(mob.getX()) + 0.5D;
        var y = Mth.floor(mob.getY()) + Math.max(0.0D, 1.0D - size);
        var z = Mth.floor(mob.getZ()) + 0.5D;
        var lowered = new Vec3(mob.getX(), Math.min(mob.getY(), y), mob.getZ());
        var centered = new Vec3(x, Math.min(mob.getY(), y), z);

        if (fitsCube(lowered, size)) {
            mob.setPos(lowered);
        } else if (fitsCube(centered, size)) {
            mob.setPos(centered);
        }
    }

    private boolean fitsCube(Vec3 position, double size) {
        var half = size * 0.5D - 1.0E-4D;
        var box = new AABB(
            position.x - half,
            position.y + 1.0E-4D,
            position.z - half,
            position.x + half,
            position.y + size - 1.0E-4D,
            position.z + half
        );
        return mob.level().noCollision(mob, box);
    }

    private void faceAlongPath() {
        var node = follower.ahead(mob.getX(), mob.getZ(), FACING_DISTANCE);

        if (node != null) {
            face(new Vec3(node.centerX() - mob.getX(), 0.0D, node.centerZ() - mob.getZ()).normalize());
        }
    }

    private void face(Vec3 movement) {
        if (movement.horizontalDistanceSqr() < 1.0E-4D) {
            return;
        }

        var wanted = (float) (Mth.atan2(movement.z, movement.x) * Mth.RAD_TO_DEG) - 90.0F;
        var yaw = Mth.approachDegrees(mob.getYRot(), wanted, TURN_SPEED);
        mob.setYRot(yaw);
        mob.yBodyRot = yaw;
        mob.yHeadRot = yaw;
        mob.getLookControl()
            .setLookAt(mob.getX() + movement.x * 4.0D, mob.getEyeY() + movement.y, mob.getZ() + movement.z * 4.0D);
    }

    private void hold() {
        if (!mob.isClinging()) {
            if (mob.onGround()) {
                mob.setDeltaMovement(0.0D, mob.getDeltaMovement().y, 0.0D);
            }
            return;
        }

        var attach = mob.getAttachFace();

        if (attach == Direction.DOWN && tryStand()) {
            return;
        }

        var x = Mth.floor(mob.getX());
        var y = Mth.floor(mob.getY() + mob.getCrawlHalf());
        var z = Mth.floor(mob.getZ());

        if (mob.tickCount % GRID_LIFETIME == 0) {
            grid.clear();
        }

        if (!grid.canAttach(x, y, z, attach.ordinal())) {
            var replacement = findFace(x, y, z);

            if (replacement == null) {
                returnToCorner();
                return;
            }

            attach = replacement;
            mob.setClinging(true, attach);
        }

        mob.setDeltaMovement(Vec3.atLowerCornerOf(attach.getUnitVec3i()).scale(HOLD_PULL));
    }

    private void returnToCorner() {
        var corner = nearestCorner();

        if (corner == null) {
            release();
            return;
        }

        var attach = Direction.values()[corner.face()];
        var reach = 0.5D - mob.getCrawlHalf();
        var offset = new Vec3(
            corner.x() + 0.5D + attach.getStepX() * reach - mob.getX(),
            corner.y() + 0.5D + attach.getStepY() * reach - mob.getY() - mob.getCrawlHalf(),
            corner.z() + 0.5D + attach.getStepZ() * reach - mob.getZ()
        );
        var distance = offset.length();
        mob.setClinging(true, attach);
        mob.setDeltaMovement(distance > RETURN_SPEED ? offset.scale(RETURN_SPEED / distance) : offset);
    }

    private @Nullable SurfaceNode nearestCorner() {
        return SurfaceLocator.nearestCorner(
            grid,
            mob.getX(),
            mob.getY() + mob.getCrawlHalf(),
            mob.getZ(),
            mob.getCrawlHalf()
        );
    }

    private boolean isAttachable() {
        return findFace(
            Mth.floor(mob.getX()),
            Mth.floor(mob.getY() + mob.getCrawlHalf()),
            Mth.floor(mob.getZ())
        ) != null;
    }

    private @Nullable Direction findFace(int x, int y, int z) {
        for (var direction : Direction.values()) {
            if (grid.canAttach(x, y, z, direction.ordinal())) {
                return direction;
            }
        }

        return null;
    }

    private boolean tryStand() {
        if (!mob.isCompact()) {
            if (mob.isClinging()) {
                mob.setClinging(false, Direction.DOWN);
            }
            return true;
        }

        var upright = mob.getUprightDimensions();

        for (var offsetX : STAND_OFFSETS) {
            for (var offsetZ : STAND_OFFSETS) {
                var position = mob.position().add(offsetX, 0.0D, offsetZ);

                if (mob.level().noCollision(mob, upright.makeBoundingBox(position).deflate(1.0E-4D))) {
                    mob.setClinging(false, Direction.DOWN);
                    mob.setPos(position);
                    mob.setCompact(false);
                    return true;
                }
            }
        }

        return false;
    }

    private BlockPos settle(BlockPos destination) {
        var x = destination.getX();
        var z = destination.getZ();

        for (var offset = 0; offset <= GOAL_DROP; offset++) {
            var y = destination.getY() - offset;

            if (!grid.isPassable(x, y, z)) {
                break;
            }

            for (var face = 0; face < SurfaceFace.COUNT; face++) {
                if (grid.canAttach(x, y, z, face)) {
                    return new BlockPos(x, y, z);
                }
            }
        }

        return destination.immutable();
    }

    private boolean isWithin(BlockPos cell, double radius) {
        var dx = Mth.floor(mob.getX()) - cell.getX();
        var dy = Mth.floor(mob.getY() + mob.getCrawlHalf()) - cell.getY();
        var dz = Mth.floor(mob.getZ()) - cell.getZ();
        return dx * dx + dy * dy + dz * dz <= radius * radius + 1.0E-4D;
    }

    private void clearRoute() {
        search = null;
        partial = false;

        if (follower == null || !follower.hasPath()) {
            return;
        }

        if (follower.isLeaping()) {
            follower.finishLeapOnly();
        } else {
            follower.follow(List.of());
            updateLeapPhase();
        }
    }
}
