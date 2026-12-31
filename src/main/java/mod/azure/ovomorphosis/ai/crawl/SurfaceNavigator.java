package mod.azure.ovomorphosis.ai.crawl;

import com.azure.azurecortex.navigation.movement.MovementController;
import com.azure.azurecortex.util.McCompat;
import com.google.common.collect.ImmutableList;
import mod.azure.azurelib.util.math.Mth;
import net.minecraft.util.EnumFacing;
import net.minecraft.util.math.AxisAlignedBB;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Vec3d;

import java.util.HashMap;
import java.util.Map;
import javax.annotation.Nullable;

import mod.azure.ovomorphosis.CommonMod;
import mod.azure.ovomorphosis.ai.hive.LossMemory;
import mod.azure.ovomorphosis.config.OvomorphosisConfig;
import mod.azure.ovomorphosis.entities.AbstractAlienEntity;
import mod.azure.ovomorphosis.util.AngleCompat;
import mod.azure.ovomorphosis.util.EntityCompat;
import mod.azure.ovomorphosis.util.VecCompat;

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

    private BlockPos searchedGoal = BlockPos.ORIGIN;

    private @Nullable BlockPos settledGoal;

    private Vec3d settledPosition = Vec3d.ZERO;

    private boolean partial;

    private int gridAge;

    private int repathCooldown;

    private boolean awaitingRetry;

    private int stuckCount;

    private Vec3d stuckPosition = Vec3d.ZERO;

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

        Result outcome = updateRoute(radius, forcedStyle);

        if (outcome != null) {
            hold();
            return outcome;
        }

        if (!follower.hasPath()) {
            hold();
            return Result.MOVING;
        }

        openDoorsAhead();

        switch (advanceFollower(speed)) {
            case MOVING:
                applyMotion();
                return Result.MOVING;
            case FINISHED:
                return finishRoute();
            case STUCK:
                return avoidCurrentNode();
            default:
                throw new IllegalStateException();
        }
    }

    private void openDoorsAhead() {
        for (SurfaceNode node : follower.upcoming(DOOR_LOOKAHEAD)) {
            double x = node.centerX() - mob.posX;
            double y = node.centerY() - mob.posY - mob.getCrawlHalf();
            double z = node.centerZ() - mob.posZ;

            if (x * x + y * y + z * z <= DOOR_REACH_SQR) {
                grid.openDoor(node.x(), node.y(), node.z());
            }
        }
    }

    private SurfaceFollower.Progress advanceFollower(double speed) {
        boolean wasLeaping = follower.isLeaping();
        SurfaceFollower.Progress progress = follower.tick(
            mob.posX,
            mob.posY + mob.getCrawlHalf(),
            mob.posZ,
            mob.onGround,
            mob.isCompact() ? Math.min(speed, mob.getMaxCrawlSpeed()) : speed
        );

        if (wasLeaping && !follower.isLeaping()) {
            land();
        }

        updateLeapPhase();
        return progress;
    }

    private void land() {
        EnumFacing landing = EnumFacing.values()[follower.face()];

        if (landing != EnumFacing.DOWN) {
            mob.setClinging(true, landing);
            McCompat.setMotion(mob, VecCompat.normal(landing).scale(HOLD_PULL));
        } else {
            McCompat.setMotion(mob, 0.0D, -FLOOR_PULL, 0.0D);
        }
    }

    private void updateLeapPhase() {
        LeapPhase phase = follower == null
            ? LeapPhase.NONE
            : follower.isLeaping()
                ? LeapPhase.FLIGHT
                : follower.isCrouching() ? LeapPhase.CROUCH : LeapPhase.NONE;

        if (phase == leapPhase) {
            return;
        }

        leapPhase = phase;

        if (phase == LeapPhase.FLIGHT) {
            nextLeapTime = mob.world.getTotalWorldTime() + LEAP_REST_TICKS;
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
            mob.setClinging(false, EnumFacing.DOWN);
        }
    }

    public boolean grabSurface() {
        if (mob.isClinging()) {
            return true;
        }

        grid.clear();
        int x = Mth.floor(mob.posX);
        int y = Mth.floor(mob.posY + mob.getCrawlHalf());
        int z = Mth.floor(mob.posZ);

        for (EnumFacing direction : EnumFacing.values()) {
            if (direction != EnumFacing.DOWN && grid.canAttach(x, y, z, direction.ordinal())) {
                clearRoute();
                settleIntoCube();
                mob.setClinging(true, direction);
                McCompat.setMotion(mob, VecCompat.normal(direction).scale(HOLD_PULL));
                return true;
            }
        }

        return false;
    }

    public void afterBrainTick() {
        if (mob.isRiding() || mob.noClip) {
            release();
            mob.setCompact(false);
            driven = false;
            return;
        }

        if (!mob.isEntityAlive() || mob.isInWater() && !driven) {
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

        Vec3d push = McCompat.motion(mob);

        if (McCompat.horizontalLengthSqr(push) > MIN_EXTERNAL_PUSH_SQR) {
            if (mob.getAttachFace() != EnumFacing.DOWN) {
                release();
            } else if (!tryStand()) {
                McCompat.setMotion(mob, push.x, -FLOOR_PULL, push.z);
            }
            return;
        }

        hold();
    }

    private void coast() {
        switch (advanceFollower(COASTING_SPEED)) {
            case MOVING:
                applyMotion();
                break;
            case FINISHED:
                clearRoute();
                break;
            case STUCK:
                abandonLeap();
                break;
        }
    }

    private void abandonLeap() {
        cancelLeap();
        clearRoute();
        grabSurface();
    }

    private void prepareFollower() {
        double half = mob.getCrawlHalf();
        int height = Mth.ceil(mob.getUprightHeight() - 0.05F);

        if (follower != null && follower.isLeaping()) {
            return;
        }

        if (follower == null || Math.abs(followerHalf - half) > 0.02D || followerHeight != height) {
            followerHalf = half;
            followerHeight = height;
            follower = new SurfaceFollower(
                grid,
                height,
                mob.getUprightHeight(),
                half,
                mob.getUprightWidth() * 0.5D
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

        OvomorphosisConfig config = CommonMod.getConfig();
        int budget = config.enableIncrementalPathfinding
            ? Math.max(MIN_BUDGET, config.incrementalPathfindingNodeBudget)
            : MAX_EXPANSIONS;
        SurfacePathfinder.Status status = search.step(budget);

        if (status == SurfacePathfinder.Status.SEARCHING) {
            return null;
        }

        SurfacePathfinder found = search;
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

        double drift = searchedGoal.distanceSq(goal);
        double allowed = Math.max(1.0D, follower.remaining() * 0.15D);
        return drift > allowed * allowed;
    }

    private void startSearch(double radius, @Nullable SurfaceRouteStyle forcedStyle) {
        long now = mob.world.getTotalWorldTime();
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
                SurfaceNode corner = nearestCorner();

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
        SurfaceRouteStyle routeStyle = chooseStyle(forcedStyle, now);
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
            search.withLeaps(mob.getRNG().nextInt() | 1L);
        }
    }

    private SurfaceRouteStyle chooseStyle(@Nullable SurfaceRouteStyle forcedStyle, long now) {
        if (forcedStyle != null) {
            return forcedStyle;
        }

        if (
            goal.distanceSqToCenter(
                mob.getPositionVector().x,
                mob.getPositionVector().y,
                mob.getPositionVector().z
            ) < DIRECT_RANGE_SQR
        ) {
            return SurfaceRouteStyle.DIRECT;
        }

        if (now >= styleExpiry) {
            styleExpiry = now + STYLE_TICKS;
            float roll = mob.getRNG().nextFloat();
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

        boolean wasPartial = partial;
        clearRoute();
        stuckCount = 0;
        repathCooldown = 0;

        if (wasPartial) {
            repathCooldown = FAILED_REPATH_TICKS;
            awaitingRetry = true;
            return Result.UNREACHABLE;
        }

        if (goal.distanceSq(searchedGoal) > 1.0D) {
            return Result.MOVING;
        }

        settledGoal = goal;
        settledPosition = mob.getPositionVector();
        return Result.ARRIVED;
    }

    private boolean isSettledAt(BlockPos cell) {
        return cell.equals(settledGoal)
            && McCompat.lengthSqr(mob.getPositionVector().subtract(settledPosition)) < SETTLED_RANGE_SQR;
    }

    private Result avoidCurrentNode() {
        SurfaceNode node = follower.current();
        avoided.put(
            SurfacePathfinder.key(node.x(), node.y(), node.z(), node.face()),
            mob.world.getTotalWorldTime() + AVOID_TICKS
        );
        boolean midLeap = follower.isLeaping();
        cancelLeap();
        clearRoute();
        grid.clear();
        repathCooldown = 0;

        if (midLeap) {
            grabSurface();
        }

        if (McCompat.lengthSqr(mob.getPositionVector().subtract(stuckPosition)) > STUCK_RANGE_SQR) {
            stuckCount = 0;
            stuckPosition = mob.getPositionVector();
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
        SurfaceNode node = locate();

        if (node == null) {
            return;
        }

        double size = mob.getCrawlHalf() * 2.0D;
        Vec3d position = new Vec3d(
            node.x() + 0.5D,
            node.y() + grid.floorHeight(node.x(), node.y(), node.z()),
            node.z() + 0.5D
        );

        if (fitsCube(position, size)) {
            mob.setCompact(true);
            EntityCompat.setPosition(mob, position);
        }
    }

    private @Nullable SurfaceNode locate() {
        return SurfaceLocator.locate(
            grid,
            mob.posX,
            mob.posY + mob.getCrawlHalf(),
            mob.posZ,
            mob.width * 0.5D,
            mob.isClinging() ? mob.getAttachFace().ordinal() : SurfaceFace.DOWN,
            mob.onGround
        );
    }

    private void applyMotion() {
        Vec3d velocity = new Vec3d(follower.velocityX(), follower.velocityY(), follower.velocityZ());

        switch (follower.motion()) {
            case WALK:
                walk(velocity);
                break;
            case CLING:
                cling(EnumFacing.values()[follower.face()], velocity);
                break;
            case AIR:
                if (mob.isClinging()) {
                    mob.setClinging(false, EnumFacing.DOWN);
                }
                tryStand();
                McCompat.setMotion(mob, velocity.x, Math.min(0.0D, McCompat.motion(mob).y), velocity.z);
                break;
            case LEAP:
                settleIntoCube();
                mob.setClinging(false, EnumFacing.DOWN);
                mob.setCompact(true);
                mob.fallDistance = 0.0F;
                McCompat.setMotion(mob, velocity);
                face(velocity);
                break;
            case SWIM:
                if (mob.isClinging()) {
                    mob.setClinging(false, EnumFacing.DOWN);
                }
                fitWhileSwimming();
                McCompat.setMotion(mob, velocity.x, velocity.y + 0.02D, velocity.z);
                faceAlongPath();
                break;
        }

        mob.isAirBorne = true;
    }

    private void fitWhileSwimming() {
        SurfaceNode node = follower.current();
        int x = Mth.floor(mob.posX);
        int y = Mth.floor(mob.posY + mob.getCrawlHalf());
        int z = Mth.floor(mob.posZ);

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

    private void walk(Vec3d velocity) {
        if ((mob.isClinging() || mob.isCompact()) && !tryStand()) {
            cling(EnumFacing.DOWN, new Vec3d(velocity.x, -FLOOR_PULL, velocity.z));
            return;
        }

        Vec3d steered = MovementController.steerAwayFromDangerEntities(mob, new Vec3d(velocity.x, 0.0D, velocity.z));
        McCompat.setMotion(mob, steered.x, McCompat.motion(mob).y, steered.z);
        faceAlongPath();
    }

    private void cling(EnumFacing attach, Vec3d velocity) {
        settleIntoCube();
        mob.setClinging(true, attach);
        McCompat.setMotion(mob, velocity);

        Vec3d normal = VecCompat.normal(attach);
        Vec3d along = velocity.subtract(normal.scale(velocity.dotProduct(normal)));

        if (McCompat.lengthSqr(along) > 1.0E-4D) {
            mob.setCrawlForward(along.normalize());
            faceAlongPath();
        }
    }

    private void settleIntoCube() {
        double size = mob.getCrawlHalf() * 2.0D;

        if (mob.isCompact() || mob.getUprightHeight() >= size) {
            return;
        }

        if (fitsCube(mob.getPositionVector(), size)) {
            return;
        }

        double x = Mth.floor(mob.posX) + 0.5D;
        double y = Mth.floor(mob.posY) + Math.max(0.0D, 1.0D - size);
        double z = Mth.floor(mob.posZ) + 0.5D;
        Vec3d lowered = new Vec3d(mob.posX, Math.min(mob.posY, y), mob.posZ);
        Vec3d centered = new Vec3d(x, Math.min(mob.posY, y), z);

        if (fitsCube(lowered, size)) {
            EntityCompat.setPosition(mob, lowered);
        } else if (fitsCube(centered, size)) {
            EntityCompat.setPosition(mob, centered);
        }
    }

    private boolean fitsCube(Vec3d position, double size) {
        double half = size * 0.5D - 1.0E-4D;
        AxisAlignedBB box = new AxisAlignedBB(
            position.x - half,
            position.y + 1.0E-4D,
            position.z - half,
            position.x + half,
            position.y + size - 1.0E-4D,
            position.z + half
        );
        return mob.world.getCollisionBoxes(mob, box).isEmpty();
    }

    private void faceAlongPath() {
        SurfaceNode node = follower.ahead(mob.posX, mob.posZ, FACING_DISTANCE);

        if (node != null) {
            face(new Vec3d(node.centerX() - mob.posX, 0.0D, node.centerZ() - mob.posZ).normalize());
        }
    }

    private void face(Vec3d movement) {
        if (McCompat.horizontalLengthSqr(movement) < 1.0E-4D) {
            return;
        }

        float wanted = (float) (Math.atan2(movement.z, movement.x) * Mth.RAD_TO_DEG) - 90.0F;
        float yaw = AngleCompat.approachDegrees(mob.rotationYaw, wanted, TURN_SPEED);
        mob.rotationYaw = yaw;
        mob.renderYawOffset = yaw;
        mob.rotationYawHead = yaw;
        mob.getLookHelper()
            .setLookPosition(
                mob.posX + movement.x * 4.0D,
                (mob.posY + mob.getEyeHeight()) + movement.y,
                mob.posZ + movement.z * 4.0D,
                30.0F,
                30.0F
            );
    }

    private void hold() {
        if (!mob.isClinging()) {
            if (mob.onGround) {
                McCompat.setMotion(mob, 0.0D, McCompat.motion(mob).y, 0.0D);
            }
            return;
        }

        EnumFacing attach = mob.getAttachFace();

        if (attach == EnumFacing.DOWN && tryStand()) {
            return;
        }

        int x = Mth.floor(mob.posX);
        int y = Mth.floor(mob.posY + mob.getCrawlHalf());
        int z = Mth.floor(mob.posZ);

        if (mob.ticksExisted % GRID_LIFETIME == 0) {
            grid.clear();
        }

        if (!grid.canAttach(x, y, z, attach.ordinal())) {
            EnumFacing replacement = findFace(x, y, z);

            if (replacement == null) {
                returnToCorner();
                return;
            }

            attach = replacement;
            mob.setClinging(true, attach);
        }

        McCompat.setMotion(mob, VecCompat.normal(attach).scale(HOLD_PULL));
    }

    private void returnToCorner() {
        SurfaceNode corner = nearestCorner();

        if (corner == null) {
            release();
            return;
        }

        EnumFacing attach = EnumFacing.values()[corner.face()];
        double reach = 0.5D - mob.getCrawlHalf();
        Vec3d offset = new Vec3d(
            corner.x() + 0.5D + attach.getFrontOffsetX() * reach - mob.posX,
            corner.y() + 0.5D + attach.getFrontOffsetY() * reach - mob.posY - mob.getCrawlHalf(),
            corner.z() + 0.5D + attach.getFrontOffsetZ() * reach - mob.posZ
        );
        double distance = offset.lengthVector();
        mob.setClinging(true, attach);
        McCompat.setMotion(mob, distance > RETURN_SPEED ? offset.scale(RETURN_SPEED / distance) : offset);
    }

    private @Nullable SurfaceNode nearestCorner() {
        return SurfaceLocator.nearestCorner(
            grid,
            mob.posX,
            mob.posY + mob.getCrawlHalf(),
            mob.posZ,
            mob.getCrawlHalf()
        );
    }

    private boolean isAttachable() {
        return findFace(
            Mth.floor(mob.posX),
            Mth.floor(mob.posY + mob.getCrawlHalf()),
            Mth.floor(mob.posZ)
        ) != null;
    }

    private @Nullable EnumFacing findFace(int x, int y, int z) {
        for (EnumFacing direction : EnumFacing.values()) {
            if (grid.canAttach(x, y, z, direction.ordinal())) {
                return direction;
            }
        }

        return null;
    }

    private boolean tryStand() {
        if (!mob.isCompact()) {
            if (mob.isClinging()) {
                mob.setClinging(false, EnumFacing.DOWN);
            }
            return true;
        }

        for (double offsetX : STAND_OFFSETS) {
            for (double offsetZ : STAND_OFFSETS) {
                Vec3d position = mob.getPositionVector().addVector(offsetX, 0.0D, offsetZ);

                if (
                    mob.world.getCollisionBoxes(
                        mob,
                        VecCompat.boxAt(position, mob.getUprightWidth(), mob.getUprightHeight()).shrink(1.0E-4D)
                    ).isEmpty()
                ) {
                    mob.setClinging(false, EnumFacing.DOWN);
                    EntityCompat.setPosition(mob, position);
                    mob.setCompact(false);
                    return true;
                }
            }
        }

        return false;
    }

    private BlockPos settle(BlockPos destination) {
        int x = destination.getX();
        int z = destination.getZ();

        for (int offset = 0; offset <= GOAL_DROP; offset++) {
            int y = destination.getY() - offset;

            if (!grid.isPassable(x, y, z)) {
                break;
            }

            for (int face = 0; face < SurfaceFace.COUNT; face++) {
                if (grid.canAttach(x, y, z, face)) {
                    return new BlockPos(x, y, z);
                }
            }
        }

        return destination.toImmutable();
    }

    private boolean isWithin(BlockPos cell, double radius) {
        int dx = Mth.floor(mob.posX) - cell.getX();
        int dy = Mth.floor(mob.posY + mob.getCrawlHalf()) - cell.getY();
        int dz = Mth.floor(mob.posZ) - cell.getZ();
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
            follower.follow(ImmutableList.of());
            updateLeapPhase();
        }
    }
}
