package mod.azure.ovomorphosis.ai.actions;

import com.azure.azurecortex.api.action.Action;
import com.azure.azurecortex.api.action.ActionOutcome;
import com.azure.azurecortex.api.action.ActionStatus;
import com.azure.azurecortex.api.blackboard.Blackboard;
import com.azure.azurecortex.api.blackboard.CommonBlackboardKeys;
import com.azure.azurecortex.config.CortexConfig;
import com.azure.azurecortex.goap.PlanFailureReason;
import com.azure.azurecortex.navigation.movement.MovementController;
import com.azure.azurecortex.navigation.traversal.TraversalQueries;
import com.azure.azurecortex.runtime.CooldownTracker;
import com.azure.azurecortex.runtime.CortexDebug;
import com.azure.azurecortex.util.McCompat;
import net.minecraft.entity.EntityLiving;
import net.minecraft.entity.EntityLivingBase;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.RayTraceResult;
import net.minecraft.util.math.Vec3d;
import net.minecraft.world.World;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.Random;

import mod.azure.ovomorphosis.ai.core.AiKeys;
import mod.azure.ovomorphosis.ai.crawl.SurfaceRouteStyle;
import mod.azure.ovomorphosis.ai.util.HiveMemory;
import mod.azure.ovomorphosis.entities.AbstractAlienEntity;
import mod.azure.ovomorphosis.util.BlockCompat;
import mod.azure.ovomorphosis.util.EntityCompat;
import mod.azure.ovomorphosis.util.LightLevels;
import mod.azure.ovomorphosis.util.VecCompat;

public final class WanderAction<E extends EntityLiving, G> implements Action<E, G> {

    private final double speed;

    private final int priority;

    private final int minDuration;

    private final int maxDuration;

    private final double radius;

    private final boolean preferDark;

    private final int[] steerBias = { 0 };

    private Vec3d destination;

    private BlockPos surfaceDestination;

    private SurfaceRouteStyle surfaceStyle = SurfaceRouteStyle.FLOOR;

    private int age;

    private int duration;

    public WanderAction(double speed, int priority, double radius, int minDuration, int maxDuration) {
        this(speed, priority, radius, minDuration, maxDuration, false);
    }

    public WanderAction(
        double speed,
        int priority,
        double radius,
        int minDuration,
        int maxDuration,
        boolean preferDark
    ) {
        this.speed = speed;
        this.priority = priority;
        this.radius = radius;
        this.minDuration = minDuration;
        this.maxDuration = maxDuration;
        this.preferDark = preferDark;
    }

    @Override
    public void start(E mob, Blackboard blackboard, CooldownTracker cooldowns) {
        this.age = 0;
        this.duration = minDuration + mob.getRNG().nextInt(maxDuration - minDuration + 1);
        this.surfaceDestination = null;
        this.destination = mob instanceof AbstractAlienEntity && ((AbstractAlienEntity) mob)
            .getSurfaceNavigator() != null
                ? null
                : pickDestination(mob, blackboard);
        EntityCompat.setAggressive(mob, false);
        cooldowns.set(CommonBlackboardKeys.PASSIVE_DECISION, 180);
    }

    @Override
    public ActionOutcome<G> tick(E mob, Blackboard blackboard, CooldownTracker cooldowns) {
        if (mob.getHealth() <= 0) {
            return ActionOutcome.failed();
        }

        if (!mob.getPassengers().isEmpty()) {
            return ActionOutcome.failed();
        }

        EntityLivingBase target = blackboard.get(CommonBlackboardKeys.TARGET);
        if (target != null && target.isEntityAlive()) {
            return ActionOutcome.success();
        }

        age++;

        if (mob instanceof AbstractAlienEntity && ((AbstractAlienEntity) mob).getSurfaceNavigator() != null) {
            AbstractAlienEntity alien = (AbstractAlienEntity) mob;
            return roam(alien, blackboard);
        }

        if (destination == null) {
            destination = pickDestination(mob, blackboard);
            if (destination == null) {
                return ActionOutcome.running();
            }
        }

        Vec3d delta = destination.subtract(mob.getPositionVector());
        if (McCompat.lengthSqr(delta) < 0.5D || age >= duration) {
            return ActionOutcome.success();
        }

        Vec3d movement = delta.normalize().scale(speed);
        Vec3d safeMovement = MovementController.findSafeMovement(mob, movement, steerBias);

        if (safeMovement.equals(Vec3d.ZERO)) {
            return ActionOutcome.failed(PlanFailureReason.FAILED_STUCK);
        }

        McCompat.setMotion(mob, safeMovement.x, McCompat.motion(mob).y, safeMovement.z);
        mob.isAirBorne = true;
        faceMovementDirection(mob, safeMovement);

        if (CortexConfig.get().enablePathfindingDebug)
            CortexDebug.sendParticlePath(mob, mob.getPositionVector(), destination);
        return ActionOutcome.running();
    }

    @Override
    public void stop(E mob, Blackboard blackboard, CooldownTracker cooldowns, ActionStatus reason) {
        if (mob instanceof AbstractAlienEntity && ((AbstractAlienEntity) mob).getSurfaceNavigator() != null) {
            AbstractAlienEntity alien = (AbstractAlienEntity) mob;
            alien.getSurfaceNavigator().stop();
        } else {
            McCompat.setMotion(
                mob,
                McCompat.motion(mob).x * 0.25D,
                McCompat.motion(mob).y,
                McCompat.motion(mob).z * 0.25D
            );
        }
        cooldowns.set(CommonBlackboardKeys.PASSIVE_DECISION, 1);
    }

    @Override
    public boolean isInterruptible() {
        return true;
    }

    @Override
    public int priority() {
        return priority;
    }

    private ActionOutcome<G> roam(AbstractAlienEntity alien, Blackboard blackboard) {
        if (age >= duration) {
            return ActionOutcome.success();
        }

        if (surfaceDestination == null) {
            surfaceDestination = pickSurface(alien, blackboard);
            surfaceStyle = pickStyle(alien);

            if (surfaceDestination == null) {
                return ActionOutcome.running();
            }
        }

        switch (alien.getSurfaceNavigator().moveTo(surfaceDestination, 1.0D, speed, surfaceStyle)) {
            case MOVING:
                return ActionOutcome.running();
            case ARRIVED:
                return ActionOutcome.success();
            case UNREACHABLE:
            case STUCK:
                return ActionOutcome.failed(PlanFailureReason.FAILED_STUCK);
            default:
                throw new IllegalStateException();
        }
    }

    private SurfaceRouteStyle pickStyle(AbstractAlienEntity alien) {
        switch (alien.getRNG().nextInt(3)) {
            case 0:
                return SurfaceRouteStyle.WALL;
            case 1:
                return SurfaceRouteStyle.CEILING;
            default:
                return SurfaceRouteStyle.FLOOR;
        }
    }

    @SuppressWarnings("unchecked")
    private BlockPos pickSurface(AbstractAlienEntity alien, Blackboard blackboard) {
        Random random = alien.getRNG();

        if (preferDark && random.nextBoolean()) {
            BlockPos dark = findDarkDestination((E) alien, blackboard);

            if (dark != null) {
                return dark;
            }
        }

        Vec3d from = VecCompat.centerOf(alien.getEntityBoundingBox());

        for (int attempt = 0; attempt < 8; attempt++) {
            Vec3d direction = new Vec3d(random.nextGaussian(), random.nextGaussian() * 0.6D, random.nextGaussian());

            if (McCompat.lengthSqr(direction) < 0.01D) {
                continue;
            }

            RayTraceResult hit = VecCompat.clip(
                alien.world,
                from,
                from.add(direction.normalize().scale(radius * 2.0D))
            );

            if (hit == null || VecCompat.isInside(alien.world, hit, from)) {
                continue;
            }

            BlockPos surface = hit.getBlockPos().offset(hit.sideHit);

            if (surface.distanceSqToCenter(from.x, from.y, from.z) > 9.0D) {
                return surface;
            }
        }

        return null;
    }

    private Vec3d pickDestination(E mob, Blackboard blackboard) {
        if (preferDark) {
            BlockPos dark = findDarkDestination(mob, blackboard);
            if (dark != null) {
                return McCompat.atCenterOf(dark);
            }
        }
        return findWanderDestination(mob);
    }

    private BlockPos findDarkDestination(E mob, Blackboard blackboard) {
        World level = mob.world;
        BlockPos origin = new BlockPos(mob);
        Random random = mob.getRNG();

        BlockPos resinCentre = null;
        HiveMemory memory = blackboard.get(AiKeys.HIVE_MEMORY);
        if (memory != null) {
            Optional<BlockPos> nearest = memory.findNearestOwnedWebCross(level, origin, 128.0);
            resinCentre = nearest.orElseGet(() -> memory.getDomeCenter().orElse(null));
        }

        List<ScoredPos> candidates = new ArrayList<>(64);

        for (int attempt = 0; attempt < 64 * 3 && candidates.size() < 64; attempt++) {
            int ox = random.nextInt(24 * 2 + 1) - 24;
            int oy = random.nextInt(12 * 2 + 1) - 12;
            int oz = random.nextInt(24 * 2 + 1) - 24;

            BlockPos pos = origin.add(ox, oy, oz);

            if (origin.distanceSq(pos) < 8.0 * 8.0)
                continue;

            if (!BlockCompat.isAir(level.getBlockState(pos)))
                continue;

            BlockPos floor = pos.down();
            if (McCompat.hasNoCollision(level, floor))
                continue;

            boolean clearAbove = true;
            for (int cy = 1; cy < 2; cy++) {
                if (!BlockCompat.isAir(level.getBlockState(pos.up(cy)))) {
                    clearAbove = false;
                    break;
                }
            }
            if (!clearAbove)
                continue;

            int skyLight = LightLevels.sky(level, pos);
            int blockLight = LightLevels.at(level, pos);
            int totalLight = Math.max(skyLight, blockLight);
            if (totalLight > 4)
                continue;

            double score = scoreDarkPosition(pos, resinCentre, totalLight);
            candidates.add(new ScoredPos(pos.toImmutable(), score));
        }

        if (candidates.isEmpty())
            return null;

        candidates.sort((a, b) -> Double.compare(b.score, a.score));
        return candidates.get(0).pos;
    }

    private static double scoreDarkPosition(BlockPos pos, BlockPos resinCentre, int totalLight) {
        double score = (4 - totalLight) * 10.0;
        if (totalLight == 0)
            score += 20.0;

        if (resinCentre != null) {
            double distSq = resinCentre.distanceSq(pos);
            if (distSq >= 16.0 * 16.0 && distSq <= 48.0 * 48.0) {
                score += 15.0;
            }
        }

        return score;
    }

    private Vec3d findWanderDestination(E mob) {
        BlockPos origin = new BlockPos(mob);

        for (int i = 0; i < 16; i++) {
            double xOffset = (mob.getRNG().nextDouble() * 2.0D - 1.0D) * radius;
            double zOffset = (mob.getRNG().nextDouble() * 2.0D - 1.0D) * radius;

            BlockPos candidate = new BlockPos(
                origin.getX() + xOffset,
                origin.getY(),
                origin.getZ() + zOffset
            );

            BlockPos ground = findSafeGround(mob, candidate);
            if (ground != null) {
                return McCompat.atCenterOf(ground);
            }
        }

        return null;
    }

    private void faceMovementDirection(E mob, Vec3d movement) {
        if (McCompat.horizontalLengthSqr(movement) < 0.0001D)
            return;

        float yaw = (float) (Math.atan2(movement.z, movement.x) * (180.0D / Math.PI)) - 90.0F;
        mob.rotationYaw = yaw;
        mob.renderYawOffset = yaw;
        mob.rotationYawHead = yaw;
        mob.getLookHelper()
            .setLookPosition(
                mob.posX + movement.x,
                (mob.posY + mob.getEyeHeight()),
                mob.posZ + movement.z,
                30.0F,
                30.0F
            );
    }

    private BlockPos findSafeGround(E mob, BlockPos candidate) {
        World level = mob.world;

        for (int yOffset = 3; yOffset >= -4; yOffset--) {
            BlockPos feet = candidate.add(0, yOffset, 0);
            BlockPos below = feet.down();
            BlockPos head = feet.up();

            if (isSafeStandPosition(mob, level, feet, head, below)) {
                return feet;
            }
        }

        return null;
    }

    private boolean isSafeStandPosition(E mob, World level, BlockPos feet, BlockPos head, BlockPos below) {
        if (!McCompat.hasNoCollision(level, feet))
            return false;

        if (!McCompat.hasNoCollision(level, head))
            return false;

        if (McCompat.hasNoCollision(level, below))
            return false;

        return TraversalQueries.isSafeBlock(level, feet, mob)
            && TraversalQueries.isSafeBlock(level, head, mob);
    }

    private static final class ScoredPos {

        private final BlockPos pos;

        private final double score;

        private ScoredPos(BlockPos pos, double score) {
            this.pos = pos;
            this.score = score;
        }

        public BlockPos pos() {
            return pos;
        }

        public double score() {
            return score;
        }
    }
}
