package mod.azure.ovomorphosis.ai.actions;

import com.azure.azurecortex.api.action.Action;
import com.azure.azurecortex.api.action.ActionOutcome;
import com.azure.azurecortex.api.action.ActionStatus;
import com.azure.azurecortex.api.blackboard.Blackboard;
import com.azure.azurecortex.api.blackboard.CommonBlackboardKeys;
import com.azure.azurecortex.goap.PlanFailureReason;
import com.azure.azurecortex.navigation.movement.MovementController;
import com.azure.azurecortex.runtime.CooldownTracker;
import com.azure.azurecortex.runtime.InterruptCategory;
import com.azure.azurecortex.util.McCompat;
import net.minecraft.block.state.IBlockState;
import net.minecraft.entity.EntityLiving;
import net.minecraft.entity.EntityLivingBase;
import net.minecraft.entity.projectile.EntityArrow;
import net.minecraft.init.Blocks;
import net.minecraft.item.ItemStack;
import net.minecraft.util.ResourceLocation;
import net.minecraft.util.math.AxisAlignedBB;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Vec3d;
import net.minecraft.world.World;

import java.util.Comparator;
import java.util.List;

import mod.azure.ovomorphosis.ai.core.AiKeys;
import mod.azure.ovomorphosis.entities.xenomorph.XenomorphEntity;
import mod.azure.ovomorphosis.util.EntityCompat;
import mod.azure.ovomorphosis.util.ModTags;

public final class FleeFireAction<E extends EntityLiving, G> implements Action<E, G> {

    private static final int SCAN_RADIUS = 4;

    private static final int FIRE_DANGER_DURATION = 200;

    public static final float TOLERANCE_GAIN_RATE = 8.0f;

    public static final float ON_FIRE_GAIN_RATE = 20.0f;

    public static final float TOLERANCE_DRAIN_RATE = 0.4f;

    public static final float TOLERANCE_THRESHOLD = 12f;

    public static final float MAX_TOLERANCE = 120f;

    public static final double SAFE_DIST_SQ = 12.0 * 12.0;

    public static final int POST_FLEE_COOLDOWN_TICKS = 60;

    private static final double FLEE_SPEED = 0.52D;

    private static final int STUCK_TICKS_MAX = 40;

    private static final int SCAN_INTERVAL_TICKS = 5;

    private final int priority;

    private final int[] steerBias = { 0 };

    private int stuckTicks;

    private Vec3d lastPos;

    public FleeFireAction(int priority) {
        this.priority = priority;
    }

    @Override
    public void start(E mob, Blackboard blackboard, CooldownTracker cooldowns) {
        stuckTicks = 0;
        lastPos = mob.getPositionVector();
        EntityCompat.setAggressive(mob, false);
    }

    @Override
    public ActionOutcome<G> tick(E mob, Blackboard blackboard, CooldownTracker cooldowns) {
        if (mob.getHealth() <= 0)
            return ActionOutcome.failed();

        if (
            mob instanceof XenomorphEntity
                && ((XenomorphEntity) mob).isFireHardened()
        ) {
            return ActionOutcome.failed();
        }

        BlockPos nearestFire = findNearestFire(mob);
        if (nearestFire != null) {
            blackboard.set(CommonBlackboardKeys.LAST_FIRE_POS, nearestFire);
            updateFireAttacker(mob, blackboard, nearestFire);
        } else {
            nearestFire = blackboard.get(CommonBlackboardKeys.LAST_FIRE_POS);
        }

        boolean onFire = mob.isBurning();

        if (nearestFire == null && !onFire) {
            writeTolerance(blackboard);
            blackboard.set(CommonBlackboardKeys.LAST_FIRE_POS, null);
            blackboard.set(
                CommonBlackboardKeys.FIRE_FLEE_COOLDOWN,
                (int) mob.world.getTotalWorldTime() + POST_FLEE_COOLDOWN_TICKS
            );
            slowDown(mob);
            return ActionOutcome.success();
        }

        EntityCompat.setAggressive(mob, false);

        if (nearestFire != null) {
            double distSq = mob.getDistanceSq(
                McCompat.atCenterOf(nearestFire).x,
                McCompat.atCenterOf(nearestFire).y,
                McCompat.atCenterOf(nearestFire).z
            );
            if (distSq >= SAFE_DIST_SQ && !onFire) {
                writeTolerance(blackboard);
                blackboard.set(CommonBlackboardKeys.LAST_FIRE_POS, null);
                blackboard.set(
                    CommonBlackboardKeys.FIRE_FLEE_COOLDOWN,
                    (int) mob.world.getTotalWorldTime() + POST_FLEE_COOLDOWN_TICKS
                );
                slowDown(mob);
                return ActionOutcome.success();
            }
        }

        Vec3d cur = mob.getPositionVector();
        if (cur.squareDistanceTo(lastPos) < 0.005D) {
            stuckTicks++;
        } else {
            stuckTicks = 0;
        }
        lastPos = cur;

        if (stuckTicks >= STUCK_TICKS_MAX) {
            return ActionOutcome.failed(PlanFailureReason.FAILED_STUCK);
        }

        if (mob instanceof XenomorphEntity) {
            XenomorphEntity xeno = (XenomorphEntity) mob;
            float gain = mob.isBurning() ? ON_FIRE_GAIN_RATE : TOLERANCE_GAIN_RATE;
            xeno.setFireToleranceNbt(xeno.getFireToleranceNbt() + gain);
        }

        Vec3d awayDir;
        if (nearestFire != null) {
            awayDir = mob.getPositionVector().subtract(McCompat.atCenterOf(nearestFire));
        } else {
            awayDir = mob.getLookVec().scale(-1);
        }

        Vec3d horizontal = new Vec3d(awayDir.x, 0, awayDir.z);
        if (McCompat.lengthSqr(horizontal) < 0.0001D) {
            double angle = mob.getRNG().nextDouble() * Math.PI * 2;
            horizontal = new Vec3d(Math.cos(angle), 0, Math.sin(angle));
        }

        Vec3d desired = horizontal.normalize().scale(FLEE_SPEED);
        Vec3d safe = MovementController.findSafeMovement(mob, desired, steerBias);
        Vec3d move = safe.equals(Vec3d.ZERO) ? desired : safe;

        McCompat.setMotion(mob, move.x, McCompat.motion(mob).y, move.z);
        mob.isAirBorne = true;

        float yaw = (float) (Math.atan2(move.z, move.x) * (180.0 / Math.PI)) - 90.0F;
        mob.rotationYaw = yaw;
        mob.renderYawOffset = yaw;
        mob.rotationYawHead = yaw;

        return ActionOutcome.running();
    }

    @Override
    public void stop(E mob, Blackboard blackboard, CooldownTracker cooldowns, ActionStatus reason) {
        slowDown(mob);
    }

    @Override
    public boolean isInterruptible() {
        return true;
    }

    @Override
    public InterruptCategory interruptCategory() {
        return InterruptCategory.EMERGENCY;
    }

    @Override
    public int priority() {
        return priority;
    }

    private static <E extends EntityLiving> void updateFireAttacker(E mob, Blackboard blackboard, BlockPos firePos) {
        World level = mob.world;
        int currentTick = (int) level.getTotalWorldTime();

        EntityLivingBase attacker = null;

        AxisAlignedBB arrowBox = new AxisAlignedBB(
            firePos.getX() - 3,
            firePos.getY() - 2,
            firePos.getZ() - 3,
            firePos.getX() + 3,
            firePos.getY() + 2,
            firePos.getZ() + 3
        );
        List<EntityArrow> arrows = level.getEntitiesWithinAABB(
            EntityArrow.class,
            arrowBox,
            a -> a.isBurning() && a.shootingEntity instanceof EntityLivingBase
        );
        if (!arrows.isEmpty()) {
            attacker = (EntityLivingBase) arrows.get(0).shootingEntity;
        }

        if (attacker == null) {
            AxisAlignedBB nearbyBox = mob.getEntityBoundingBox().grow(8.0D);
            List<EntityLivingBase> candidates = level.getEntitiesWithinAABB(
                EntityLivingBase.class,
                nearbyBox,
                e -> e.isEntityAlive() && e != mob && isHoldingFireTool(e)
            );
            if (!candidates.isEmpty()) {
                attacker = candidates.stream()
                    .min(Comparator.comparingDouble(entity -> mob.getDistanceSq(entity)))
                    .orElse(null);
            }
        }

        if (attacker == null) {
            EntityLivingBase vanillaTarget = mob.getAttackTarget();
            if (
                vanillaTarget != null && vanillaTarget.isEntityAlive()
                    && mob.getDistanceSq(vanillaTarget) <= 16.0 * 16.0
            ) {
                attacker = vanillaTarget;
            }
        }

        if (attacker != null) {
            blackboard.set(CommonBlackboardKeys.LAST_FIRE_ATTACKER, attacker);
            Integer existingExpiry = blackboard.get(CommonBlackboardKeys.FIRE_DANGER_UNTIL_TICK);
            int newExpiry = currentTick + FIRE_DANGER_DURATION;
            if (existingExpiry == null || newExpiry > existingExpiry) {
                blackboard.set(CommonBlackboardKeys.FIRE_DANGER_UNTIL_TICK, newExpiry);
            }

            EntityLivingBase currentTarget = blackboard.get(CommonBlackboardKeys.TARGET);
            blackboard.set(
                CommonBlackboardKeys.TARGET_IS_FIRE_USER,
                currentTarget != null && currentTarget == attacker
            );
        }
    }

    private static boolean isHoldingFireTool(EntityLivingBase entity) {
        for (ItemStack slot : entity.getHeldEquipment()) {
            ResourceLocation name = slot.getItem().getRegistryName();
            String id = name == null ? "" : name.getResourcePath();
            if (
                id.contains("flint_and_steel")
                    || id.contains("lava_bucket")
                    || id.contains("fire_charge")
            ) {
                return true;
            }
        }
        return false;
    }

    public static <E extends EntityLiving> boolean shouldFleefire(
        E mob,
        Blackboard blackboard,
        CooldownTracker cooldowns
    ) {
        if (
            mob instanceof XenomorphEntity
                && ((XenomorphEntity) mob).isFireHardened()
        ) {
            return false;
        }

        if (cooldowns.ready(AiKeys.FIRE_SCAN_COOLDOWN)) {
            BlockPos found = findNearestFire(mob);
            blackboard.set(AiKeys.FIRE_SCAN_RESULT, found);
            cooldowns.set(AiKeys.FIRE_SCAN_COOLDOWN, SCAN_INTERVAL_TICKS);
            return found != null;
        }

        return blackboard.get(AiKeys.FIRE_SCAN_RESULT) != null;
    }

    public static boolean isFireDangerActive(Blackboard blackboard, int currentTick) {
        Integer expiry = blackboard.get(CommonBlackboardKeys.FIRE_DANGER_UNTIL_TICK);
        return expiry != null && currentTick < expiry;
    }

    public static void tickFireAttackerMemory(Blackboard blackboard, int currentTick) {
        Integer expiry = blackboard.get(CommonBlackboardKeys.FIRE_DANGER_UNTIL_TICK);
        if (expiry != null && currentTick >= expiry) {
            blackboard.set(CommonBlackboardKeys.LAST_FIRE_ATTACKER, null);
            blackboard.set(CommonBlackboardKeys.TARGET_IS_FIRE_USER, false);
            blackboard.set(CommonBlackboardKeys.FIRE_DANGER_UNTIL_TICK, null);
        }
    }

    static <E extends EntityLiving> BlockPos findNearestFire(E mob) {
        BlockPos origin = new BlockPos(mob);
        World level = mob.world;

        BlockPos best = null;
        double bestDist = Double.MAX_VALUE;

        for (int x = -SCAN_RADIUS; x <= SCAN_RADIUS; x++) {
            for (int y = -3; y <= 4; y++) {
                for (int z = -SCAN_RADIUS; z <= SCAN_RADIUS; z++) {
                    BlockPos pos = origin.add(x, y, z);
                    IBlockState state = level.getBlockState(pos);
                    if (
                        ModTags.FIRE_BLOCKS.contains(state)
                            || (state.getBlock() == Blocks.LAVA) || (state.getBlock() == Blocks.MAGMA)
                    ) {
                        double dist = origin.distanceSq(pos);
                        if (dist < bestDist) {
                            bestDist = dist;
                            best = pos.toImmutable();
                        }
                    }
                }
            }
        }
        return best;
    }

    private static void writeTolerance(Blackboard blackboard) {
        blackboard.set(CommonBlackboardKeys.FIRE_TOLERANCE, 0.0F);
    }

    private static <E extends EntityLiving> void slowDown(E mob) {
        McCompat.setMotion(mob, McCompat.motion(mob).x * 0.25, McCompat.motion(mob).y, McCompat.motion(mob).z * 0.25);
    }

}
