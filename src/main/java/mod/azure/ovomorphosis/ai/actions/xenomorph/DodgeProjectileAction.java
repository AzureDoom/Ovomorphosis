package mod.azure.ovomorphosis.ai.actions.xenomorph;

import com.azure.azurecortex.api.action.Action;
import com.azure.azurecortex.api.action.ActionOutcome;
import com.azure.azurecortex.api.action.ActionStatus;
import com.azure.azurecortex.api.blackboard.Blackboard;
import com.azure.azurecortex.api.blackboard.CommonBlackboardKeys;
import com.azure.azurecortex.navigation.movement.MovementController;
import com.azure.azurecortex.runtime.CooldownTracker;
import com.azure.azurecortex.util.McCompat;
import net.minecraft.block.state.IBlockState;
import net.minecraft.entity.Entity;
import net.minecraft.entity.EntityLiving;
import net.minecraft.entity.IProjectile;
import net.minecraft.init.Blocks;
import net.minecraft.util.math.AxisAlignedBB;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Vec3d;
import net.minecraft.world.World;

import java.util.Comparator;
import java.util.List;

import mod.azure.ovomorphosis.util.LightLevels;
import mod.azure.ovomorphosis.util.ModTags;
import mod.azure.ovomorphosis.util.ProjectileOwners;

public final class DodgeProjectileAction<E extends EntityLiving, G> implements Action<E, G> {

    private final int priority;

    public DodgeProjectileAction(int priority) {
        this.priority = priority;
    }

    public int priority() {
        return priority;
    }

    private static final double SCAN_RADIUS = 8.0D;

    private static final double INTERCEPT_CONE_DOT = 0.72D;

    private static final double MIN_PROJECTILE_SPEED_SQ = 0.08D * 0.08D;

    private static final double DODGE_SPEED = 0.65D;

    private static final double DODGE_JUMP = 0.30D;

    private static final int DODGE_COOLDOWN_TICKS = 25;

    private static final double PROBE_DISTANCE = 2.5D;

    public boolean hasIncomingProjectile(E mob) {
        return findIncomingProjectile(mob) != null;
    }

    @Override
    public void start(E mob, Blackboard blackboard, CooldownTracker cooldowns) {}

    @Override
    public ActionOutcome<G> tick(E mob, Blackboard blackboard, CooldownTracker cooldowns) {
        if (mob.getHealth() <= 0)
            return ActionOutcome.failed();

        if (cooldowns.isOnCooldown(CommonBlackboardKeys.DODGE_COOLDOWN))
            return ActionOutcome.failed();

        Entity incoming = findIncomingProjectile(mob);
        if (incoming == null)
            return ActionOutcome.failed();

        applyDodge(mob, incoming);
        cooldowns.set(CommonBlackboardKeys.DODGE_COOLDOWN, DODGE_COOLDOWN_TICKS);
        return ActionOutcome.success();
    }

    @Override
    public void stop(E mob, Blackboard blackboard, CooldownTracker cooldowns, ActionStatus reason) {}

    @Override
    public boolean isInterruptible() {
        return true;
    }

    private static <E extends EntityLiving> Entity findIncomingProjectile(E mob) {
        AxisAlignedBB box = mob.getEntityBoundingBox().grow(SCAN_RADIUS);
        List<Entity> projectiles = mob.world.getEntitiesWithinAABB(
            Entity.class,
            box,
            entity -> entity instanceof IProjectile && entity.isEntityAlive() && ProjectileOwners.of(entity) != mob
        );

        return projectiles.stream()
            .filter(p -> isOnInterceptCourse(mob, p))
            .min(Comparator.comparingDouble(entity -> mob.getDistanceSq(entity)))
            .orElse(null);
    }

    private static boolean isOnInterceptCourse(EntityLiving mob, Entity projectile) {
        Vec3d vel = McCompat.motion(projectile);
        if (McCompat.lengthSqr(vel) < MIN_PROJECTILE_SPEED_SQ)
            return false;

        Vec3d toMob = McCompat.eyePosition(mob).subtract(projectile.getPositionVector()).normalize();
        return vel.normalize().dotProduct(toMob) >= INTERCEPT_CONE_DOT;
    }

    private static <E extends EntityLiving> void applyDodge(E mob, Entity projectile) {
        Vec3d vel = McCompat.motion(projectile).normalize();

        Vec3d perpRight = new Vec3d(-vel.z, 0, vel.x).normalize();
        Vec3d perpLeft = perpRight.scale(-1.0D);

        double rightScore = scoreDodgeDirection(mob, projectile, perpRight);
        double leftScore = scoreDodgeDirection(mob, projectile, perpLeft);

        Vec3d chosen;
        if (Math.abs(rightScore - leftScore) < 2.0D) {
            chosen = mob.getRNG().nextBoolean() ? perpRight : perpLeft;
        } else {
            chosen = rightScore >= leftScore ? perpRight : perpLeft;
        }

        Vec3d lateral = chosen.scale(DODGE_SPEED);
        Vec3d safe = MovementController.findSafeMovement(mob, lateral, new int[] { 0 });
        Vec3d impulse = safe.equals(Vec3d.ZERO) ? lateral : safe;

        McCompat.setMotion(mob, impulse.x, DODGE_JUMP, impulse.z);
        mob.isAirBorne = true;

        float yaw = (float) (Math.atan2(impulse.z, impulse.x) * (180.0 / Math.PI)) - 90.0F;
        mob.rotationYaw = yaw;
        mob.renderYawOffset = yaw;
        mob.rotationYawHead = yaw;
    }

    private static <E extends EntityLiving> double scoreDodgeDirection(
        E mob,
        Entity projectile,
        Vec3d lateral
    ) {
        double score = 0.0D;
        World level = mob.world;

        Vec3d probePos = mob.getPositionVector().add(lateral.scale(PROBE_DISTANCE));
        BlockPos probeBlock = new BlockPos(probePos);

        Vec3d vel = McCompat.motion(projectile).normalize();
        Vec3d toProbe = probePos.subtract(projectile.getPositionVector());
        double t = toProbe.dotProduct(vel);
        Vec3d closest = projectile.getPositionVector().add(vel.scale(Math.max(0, t)));
        double clearance = probePos.distanceTo(closest);
        score += clearance * 4.0D;

        IBlockState feetState = level.getBlockState(probeBlock);
        IBlockState belowState = level.getBlockState(probeBlock.down());
        IBlockState headState = level.getBlockState(probeBlock.up());

        boolean feetOpen = McCompat.hasNoCollision(level, probeBlock, feetState);
        boolean headOpen = McCompat.hasNoCollision(level, probeBlock.up(), headState);
        boolean hasSolidBelow = !McCompat.hasNoCollision(level, probeBlock.down(), belowState);

        if (feetOpen && headOpen && hasSolidBelow) {
            score += 8.0D;
        } else if (!feetOpen || !headOpen) {
            score -= 15.0D;
        }

        if (!hasSolidBelow) {
            IBlockState twoBelow = level.getBlockState(probeBlock.down(2));
            if (McCompat.hasNoCollision(level, probeBlock.down(2), twoBelow)) {
                score -= 12.0D;
            } else {
                score -= 3.0D;
            }
        }

        int skyLight = LightLevels.sky(level, probeBlock);
        int blockLight = LightLevels.at(level, probeBlock);
        int totalLight = Math.max(skyLight, blockLight);

        if (totalLight == 0) {
            score += 5.0D;
        } else if (totalLight <= 4) {
            score += 2.0D;
        } else {
            score -= totalLight * 0.5D;
        }

        if (
            isFireOrDanger(level.getBlockState(probeBlock))
                || isFireOrDanger(level.getBlockState(probeBlock.down()))
                || isFireOrDanger(level.getBlockState(probeBlock.up()))
        ) {
            score -= 30.0D;
        }
        for (
            BlockPos offset : new BlockPos[] {
                probeBlock.north(),
                probeBlock.south(),
                probeBlock.east(),
                probeBlock.west()
            }
        ) {
            if (isFireOrDanger(level.getBlockState(offset))) {
                score -= 10.0D;
                break;
            }
        }

        return score;
    }

    private static boolean isFireOrDanger(IBlockState state) {
        return ModTags.FIRE_BLOCKS.contains(state)
            || (state.getBlock() == Blocks.LAVA)
            || (state.getBlock() == Blocks.MAGMA);
    }
}
