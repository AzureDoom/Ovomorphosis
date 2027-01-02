package mod.azure.ovomorphosis.ai.util;

import com.azure.azurecortex.api.blackboard.Blackboard;
import com.azure.azurecortex.api.blackboard.CommonBlackboardKeys;
import com.azure.azurecortex.sensing.TargetSensor;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.monster.Enemy;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.phys.Vec3;

import java.util.ArrayDeque;

import mod.azure.ovomorphosis.CommonMod;
import mod.azure.ovomorphosis.ai.core.AiKeys;
import mod.azure.ovomorphosis.entities.AbstractAlienEntity;
import mod.azure.ovomorphosis.entities.xenomorph.XenomorphEntity;
import mod.azure.ovomorphosis.services.XenoServices;

/**
 * {@link TargetSensor.Selector} shared by {@code XenomorphEntity} and {@code RunnerEntity}.
 * <p>
 * A brand-new target is only ever acquired from what the mob can actually perceive: genuine, unobstructed line of sight
 * to a valid candidate somewhere within {@link #range} blocks. This deliberately does <em>not</em> fall back to
 * "anything within range, sight or no sight" the way a plain distance scan would — a candidate hiding behind a wall or
 * around a corner is invisible to this selector no matter how close it is, exactly like it would be to the mob itself.
 * <p>
 * Once a target is acquired, losing direct perception of it doesn't drop it immediately: {@link #canSense} (line of
 * sight OR close proximity) is the fast path, but a target that fails both still survives for
 * {@link #LOST_SENSE_GRACE_TICKS} ticks (tracked via {@link #lastSensedGameTick}) as long as it's still within
 * {@link #range}. This matters most for stalking behavior (AMBUSH_TARGET/AMBUSH_FROM_DARKNESS) — a mob deliberately
 * keeping its distance and using cover to stay concealed will naturally lose direct LOS to its target for stretches at
 * a time as part of doing that correctly, not because it actually lost track of it. Without this grace window, a
 * momentary LOS break during ordinary stalking read as "target gone," instantly aborting the ambush and falling back to
 * INVESTIGATE/SEEK_DARKNESS — a much worse outcome than briefly tracking a target it can't currently see. Once the
 * grace window actually expires, {@code TargetSensor}'s own visibility-gated {@code LAST_SEEN_POS}/
 * {@code LAST_SEEN_TICK} tracking (see the {@code TargetSensor.lineOfSight()} predicate both entities are constructed
 * with) is what backs the goal planner's INVESTIGATE behavior — this selector doesn't need to reimplement any of that
 * itself.
 * <p>
 * When nothing is currently perceived at all, this selector falls back to clues instead of knowing where a hidden
 * target is: {@link #hearSound} queues the position of recent significant noises (see the {@code onGameEvent} hooks on
 * {@code XenomorphEntity}/{@code RunnerEntity}), and {@link #findTarget} pops the nearest one onto
 * {@link CommonBlackboardKeys#DESTINATION} so the mob walks over to investigate — giving it a genuine chance to spot
 * whatever made the noise once it's close enough, rather than teleporting its attention straight to the source.
 */
public final class XenomorphHostileTargetSelector<E extends AbstractAlienEntity> implements TargetSensor.Selector<E> {

    /**
     * How close a candidate must be, in blocks, for an already-acquired target to be retained without genuine line of
     * sight — close enough that the mob would still notice it by proximity (scent, sound, touch) even if a thin
     * obstruction is technically blocking a clean sightline.
     */
    private static final double CLOSE_SENSE_RANGE = 4.0D;

    /**
     * How many ticks a target may go without being actually sensed (per {@link #canSense}) before this selector finally
     * gives up on it. 100 ticks (5 seconds) is long enough to ride out normal stalking gaps — moving behind cover,
     * waiting in shadow, circling around an obstruction — without turning into indefinite omniscient tracking of a
     * target the mob hasn't perceived in any way for a long stretch.
     */
    private static final int LOST_SENSE_GRACE_TICKS = 300;

    private static final double COMMITTED_RANGE = 8.0D;

    private static final double PREY_RANGE = 16.0D;

    private static final double THREAT_RANGE = 12.0D;

    private final double range;

    private final ArrayDeque<BlockPos> heardQueue = new ArrayDeque<>();

    /**
     * The target this selector was last tracking, used to detect a freshly assigned target and reset
     * {@link #lastSensedGameTick} accordingly rather than inheriting a stale grace window from whatever was tracked
     * before it.
     */
    private LivingEntity lastTrackedTarget = null;

    /**
     * Game tick {@link #lastTrackedTarget} was last actually perceived via {@link #canSense}, or
     * {@code Integer.MIN_VALUE} if it never has been (e.g. freshly assigned by something other than this selector).
     */
    private int lastSensedGameTick = Integer.MIN_VALUE;

    public XenomorphHostileTargetSelector(double range) {
        this.range = range;
    }

    public void hearSound(Vec3 pos) {
        var incoming = BlockPos.containing(pos);

        for (var queued : heardQueue) {
            var dx = queued.getX() - incoming.getX();
            var dy = queued.getY() - incoming.getY();
            var dz = queued.getZ() - incoming.getZ();
            if (dx * dx + dy * dy + dz * dz < 4.0 * 4.0) {
                return;
            }
        }

        if (heardQueue.size() >= 15) {
            heardQueue.pollFirst();
        }

        heardQueue.addLast(incoming);
    }

    @Override
    public LivingEntity findTarget(E mob, Blackboard blackboard) {
        var current = blackboard.get(CommonBlackboardKeys.TARGET);
        var currentTick = (int) mob.level().getGameTime();

        if (current != lastTrackedTarget) {
            lastTrackedTarget = current;
            lastSensedGameTick = current != null ? currentTick : Integer.MIN_VALUE;
        }

        if (
            current != null && current.isAlive() && TargetingUtils.validTarget(mob).test(current)
                && !isReserved(mob, blackboard, current)
                && (isCommittedTo(mob, current) || !(current instanceof Enemy)
                    || isWorthHunting(mob, blackboard, current))
        ) {
            if (canSense(mob, current)) {
                lastSensedGameTick = currentTick;
                lastTrackedTarget = pickStraggler(mob, blackboard, current);
                return lastTrackedTarget;
            }

            var withinGraceWindow = lastSensedGameTick != Integer.MIN_VALUE
                && currentTick - lastSensedGameTick <= LOST_SENSE_GRACE_TICKS;

            if (withinGraceWindow && mob.distanceToSqr(current) <= range * range) {
                return current;
            }
        }

        var spotted = findVisibleCandidate(mob, blackboard);

        if (spotted != null) {
            heardQueue.clear();
            lastTrackedTarget = spotted;
            lastSensedGameTick = currentTick;
            return spotted;
        }

        if (!heardQueue.isEmpty() && blackboard.get(CommonBlackboardKeys.DESTINATION) == null) {
            var nextPos = heardQueue.pollFirst();
            blackboard.set(CommonBlackboardKeys.DESTINATION, nextPos);
        }

        return null;
    }

    /**
     * Whether {@code mob} can currently perceive {@code candidate} well enough to keep hunting it — genuine,
     * unobstructed line of sight, or close enough that it would notice regardless of a clean sightline.
     */
    private boolean canSense(E mob, LivingEntity candidate) {
        if (TargetingUtils.canSee(mob, candidate)) {
            return true;
        }
        return mob.distanceToSqr(candidate) <= CLOSE_SENSE_RANGE * CLOSE_SENSE_RANGE;
    }

    /**
     * Scans for the nearest valid candidate within {@link #range} that {@code mob} has direct line of sight to right
     * now. Replaces the old omniscient behavior of picking the nearest valid entity in range regardless of visibility.
     */
    private LivingEntity findVisibleCandidate(E mob, Blackboard blackboard) {
        var nearby = mob.level()
            .getEntitiesOfClass(
                LivingEntity.class,
                mob.getBoundingBox().inflate(range),
                candidate -> isValidCandidate(mob, candidate) && !isReserved(mob, blackboard, candidate)
                    && isWorthHunting(mob, blackboard, candidate)
            );

        LivingEntity closest = null;
        double closestDistSq = Double.MAX_VALUE;
        for (var candidate : nearby) {
            var distSq = mob.distanceToSqr(candidate);
            if (distSq < closestDistSq && TargetingUtils.canSee(mob, candidate)) {
                closestDistSq = distSq;
                closest = candidate;
            }
        }
        return closest;
    }

    public static boolean isWorthHunting(AbstractAlienEntity mob, Blackboard blackboard, LivingEntity candidate) {
        if (mob.isMigrating()) {
            return isThreatTo(mob, candidate);
        }

        var raid = mob.getRaid();

        if (raid != null) {
            return raid.isTargeting(candidate) || raid.isAssault() && candidate instanceof Player
                || isThreatTo(mob, candidate);
        }

        return candidate instanceof Player || isThreatTo(mob, candidate) || isNearbyPrey(mob, candidate)
            || !isFoundingNest(mob, blackboard);
    }

    private static boolean isNearbyPrey(AbstractAlienEntity mob, LivingEntity candidate) {
        return !(candidate instanceof Enemy) && mob.distanceToSqr(candidate) <= PREY_RANGE * PREY_RANGE;
    }

    private static boolean isCommittedTo(AbstractAlienEntity mob, LivingEntity target) {
        return mob.distanceToSqr(target) <= COMMITTED_RANGE * COMMITTED_RANGE;
    }

    private static boolean isThreatTo(AbstractAlienEntity mob, LivingEntity candidate) {
        return candidate == mob.getLastHurtByMob()
            || candidate instanceof Mob other && other.getTarget() == mob
                && mob.distanceToSqr(other) <= THREAT_RANGE * THREAT_RANGE;
    }

    private static boolean isFoundingNest(AbstractAlienEntity mob, Blackboard blackboard) {
        if (
            !(mob instanceof XenomorphEntity) || !CommonMod.getConfig().nestBeforeHunting
                || !(mob.level() instanceof ServerLevel level)
        ) {
            return false;
        }

        var hive = blackboard.get(AiKeys.HIVE_MEMORY);

        return hive != null && !hive.isDomeComplete() && hive.hasRoomForStructure()
            && XenoServices.COMMON_REGISTRY.canEntityGrief(level, mob);
    }

    private static boolean isReserved(LivingEntity mob, Blackboard blackboard, LivingEntity candidate) {
        var hive = blackboard.get(AiKeys.HIVE_MEMORY);
        return hive != null
            && hive.hosts().isReserved(candidate.getUUID(), mob.getUUID(), mob.level().getGameTime());
    }

    private boolean isValidCandidate(E mob, LivingEntity candidate) {
        if (!TargetingUtils.validTarget(mob).test(candidate)) {
            return false;
        }
        var distSq = mob.distanceToSqr(candidate);
        var reach = mob.isHiding() ? wakeRange(candidate) : range;
        return distSq <= reach * reach;
    }

    private static double wakeRange(LivingEntity candidate) {
        var wakeRange = CommonMod.getConfig().hidingWakeRange;
        return candidate.isCrouching() ? wakeRange * 0.5D : wakeRange;
    }

    private LivingEntity pickStraggler(E mob, Blackboard blackboard, LivingEntity current) {
        if (
            !CommonMod.getConfig().aliensPickOffStragglers || mob.hurtTime > 0
                || isCommittedTo(mob, current)
        ) {
            return current;
        }

        var straggler = HuntingGroup.pickStraggler(current);

        return straggler != current && isValidCandidate(mob, straggler) && !isReserved(mob, blackboard, straggler)
            && isWorthHunting(mob, blackboard, straggler) && TargetingUtils.canSee(mob, straggler)
                ? straggler
                : current;
    }

    public void onTargetKilled() {
        heardQueue.clear();
    }
}
