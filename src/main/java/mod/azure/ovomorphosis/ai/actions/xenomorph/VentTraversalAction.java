package mod.azure.ovomorphosis.ai.actions.xenomorph;

import com.azure.azurecortex.api.action.Action;
import com.azure.azurecortex.api.action.ActionOutcome;
import com.azure.azurecortex.api.action.ActionStatus;
import com.azure.azurecortex.api.blackboard.Blackboard;
import com.azure.azurecortex.goap.PlanFailureReason;
import com.azure.azurecortex.runtime.CooldownTracker;
import com.azure.azurecortex.util.McCompat;
import com.google.common.collect.ImmutableList;
import mod.azure.azurelib.util.math.Mth;
import net.minecraft.entity.EntityLiving;
import net.minecraft.entity.player.EntityPlayer;
import net.minecraft.util.EnumFacing;
import net.minecraft.util.SoundCategory;
import net.minecraft.util.math.AxisAlignedBB;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Vec3d;
import net.minecraft.world.World;

import java.util.ArrayList;
import java.util.List;
import java.util.Random;

import mod.azure.ovomorphosis.ai.core.AiKeys;
import mod.azure.ovomorphosis.ai.hive.VentCrawl;
import mod.azure.ovomorphosis.ai.util.HiveMemory;
import mod.azure.ovomorphosis.entities.AbstractAlienEntity;
import mod.azure.ovomorphosis.registry.SoundRegistry;
import mod.azure.ovomorphosis.util.ModTags;
import mod.azure.ovomorphosis.util.VecCompat;

public final class VentTraversalAction<E extends EntityLiving, G> implements Action<E, G> {

    private enum Phase {
        WAITING_TO_ENTER,
        TRAVERSING,
        WAITING_TO_EXIT
    }

    private static final double WATCH_CHECK_RANGE = 40.0D;

    private static final int MAX_WAIT_TICKS = 100;

    private static final double VENT_CRAWL_SPEED = 0.35D;

    private static final int REPEAT_TICKS = 1200;

    private static final int MIN_TRAVERSAL_TICKS = 30;

    private static final int MAX_TRAVERSAL_TICKS = 140;

    private static final int AMBIENT_SOUND_INTERVAL_TICKS = 25;

    private static final double AMBIENT_SEARCH_RADIUS = 24.0D;

    private static final int MAX_AMBIENT_SPOTS = 3;

    private final int priority;

    private Phase phase = Phase.WAITING_TO_ENTER;

    private int ticksInPhase;

    private BlockPos entrance;

    private BlockPos exit;

    private int traversalDuration;

    private int traversalTicksElapsed;

    private List<BlockPos> ambientSpots = ImmutableList.of();

    private int nextAmbientIndex;

    private int nextAmbientAtTick;

    private boolean everHidden;

    public VentTraversalAction(int priority) {
        this.priority = priority;
    }

    @Override
    public void start(E mob, Blackboard blackboard, CooldownTracker cooldowns) {
        phase = Phase.WAITING_TO_ENTER;
        ticksInPhase = 0;
        traversalTicksElapsed = 0;
        everHidden = false;
        ambientSpots = ImmutableList.of();
        entrance = blackboard.get(AiKeys.VENT_ENTRANCE);
        exit = blackboard.get(AiKeys.VENT_EXIT);
    }

    @Override
    public ActionOutcome<G> tick(E mob, Blackboard blackboard, CooldownTracker cooldowns) {
        World level = mob.world;
        HiveMemory memory = blackboard.get(AiKeys.HIVE_MEMORY);

        if (entrance == null || exit == null || memory == null) {
            return ActionOutcome.failed(PlanFailureReason.FAILED_PRECONDITION);
        }

        ticksInPhase++;

        switch (phase) {
            case WAITING_TO_ENTER:
                return tickWaitingToEnter(mob, level, memory, blackboard, cooldowns);
            case TRAVERSING:
                return tickTraversing(mob, level, memory);
            case WAITING_TO_EXIT:
                return tickWaitingToExit(mob, level, memory);
            default:
                throw new IllegalStateException();
        }
    }

    private ActionOutcome<G> tickWaitingToEnter(
        E mob,
        World level,
        HiveMemory memory,
        Blackboard blackboard,
        CooldownTracker cooldowns
    ) {
        if (!ModTags.VENT_BLOCKS.contains(level.getBlockState(entrance))) {
            memory.evictStaleVentBlocks(level);
            return ActionOutcome.failed(PlanFailureReason.FAILED_PRECONDITION, entrance);
        }

        if (isWatchedByAnyPlayer(level, entrance)) {
            memory.setVentBlocked(entrance, true);
            if (ticksInPhase > MAX_WAIT_TICKS) {
                memory.setVentBlocked(entrance, false);
                return ActionOutcome.failed(PlanFailureReason.FAILED_BLOCKED, entrance);
            }
            return ActionOutcome.running();
        }

        memory.setVentBlocked(entrance, false);
        enterVent(mob, level, memory);
        blackboard.set(AiKeys.LAST_VENT_ENTRANCE, entrance);
        blackboard.set(AiKeys.LAST_VENT_EXIT, exit);
        cooldowns.set(AiKeys.VENT_REPEAT_COOLDOWN, REPEAT_TICKS);

        if (mob instanceof AbstractAlienEntity) {
            AbstractAlienEntity alien = (AbstractAlienEntity) mob;
            alien.getVentHistory().record(entrance, exit, level.getTotalWorldTime());
        }

        return ActionOutcome.running();
    }

    private void enterVent(E mob, World level, HiveMemory memory) {
        level.playSound(null, entrance, SoundRegistry.VENT_RATTLE, SoundCategory.HOSTILE, 1.0F, 0.9F);
        mob.setNoGravity(true);
        mob.setInvisible(true);
        mob.noClip = true;
        everHidden = true;
        mob.getNavigator().clearPath();
        mob.setPosition(entrance.getX() + 0.5D, entrance.getY(), entrance.getZ() + 0.5D);
        memory.markVentUsed(entrance, mob.world.getTotalWorldTime());

        double travelDist = Math.sqrt(entrance.distanceSq(exit));
        traversalDuration = Mth.clamp(
            (int) Math.round(travelDist / VENT_CRAWL_SPEED),
            MIN_TRAVERSAL_TICKS,
            MAX_TRAVERSAL_TICKS
        );
        traversalTicksElapsed = 0;

        BlockPos midpoint = new BlockPos(
            (entrance.getX() + exit.getX()) / 2,
            (entrance.getY() + exit.getY()) / 2,
            (entrance.getZ() + exit.getZ()) / 2
        );
        ArrayList<BlockPos> candidates = new ArrayList<>(memory.getVentPositionsNear(midpoint, AMBIENT_SEARCH_RADIUS));
        candidates.remove(entrance);
        candidates.remove(exit);
        shuffle(candidates, mob.getRNG());
        ambientSpots = candidates.size() > MAX_AMBIENT_SPOTS
            ? candidates.subList(0, MAX_AMBIENT_SPOTS)
            : candidates;
        nextAmbientIndex = 0;
        nextAmbientAtTick = AMBIENT_SOUND_INTERVAL_TICKS;

        phase = Phase.TRAVERSING;
        ticksInPhase = 0;
    }

    @SuppressWarnings("unused")
    private ActionOutcome<G> tickTraversing(E mob, World level, HiveMemory memory) {
        traversalTicksElapsed++;

        if (
            nextAmbientIndex < ambientSpots.size()
                && traversalTicksElapsed >= nextAmbientAtTick
        ) {
            BlockPos spot = ambientSpots.get(nextAmbientIndex);
            level.playSound(null, spot, SoundRegistry.VENT_RATTLE, SoundCategory.AMBIENT, 0.6F, 1.1F);
            nextAmbientIndex++;
            nextAmbientAtTick += AMBIENT_SOUND_INTERVAL_TICKS;
        }

        if (traversalTicksElapsed >= traversalDuration) {
            phase = Phase.WAITING_TO_EXIT;
            ticksInPhase = 0;
        }

        return ActionOutcome.running();
    }

    private ActionOutcome<G> tickWaitingToExit(E mob, World level, HiveMemory memory) {
        BlockPos emergeAt = ModTags.VENT_BLOCKS.contains(level.getBlockState(exit)) ? exit : entrance;

        boolean stalledTooLong = ticksInPhase > MAX_WAIT_TICKS;
        if (!stalledTooLong && isWatchedByAnyPlayer(level, emergeAt)) {
            memory.setVentBlocked(emergeAt, true);
            return ActionOutcome.running();
        }

        memory.setVentBlocked(emergeAt, false);
        revealAt(mob, level, memory, emergeAt);
        return ActionOutcome.success();
    }

    private static BlockPos findOpening(World level, BlockPos vent) {
        BlockPos tall = VentCrawl.findOpening(level, vent);

        if (tall != null) {
            return tall;
        }

        for (EnumFacing direction : EnumFacing.values()) {
            BlockPos opening = vent.offset(direction);

            if (
                direction != EnumFacing.UP && direction != EnumFacing.DOWN
                    && McCompat.hasNoCollision(level, opening)
            ) {
                return opening;
            }
        }

        return vent;
    }

    private void revealAt(E mob, World level, HiveMemory memory, BlockPos pos) {
        BlockPos opening = findOpening(level, pos);
        mob.setPosition(opening.getX() + 0.5D, opening.getY(), opening.getZ() + 0.5D);
        mob.setInvisible(false);
        mob.noClip = false;
        everHidden = false;
        mob.setNoGravity(false);
        memory.markVentUsed(pos, mob.world.getTotalWorldTime());
        level.playSound(null, pos, SoundRegistry.VENT_RATTLE, SoundCategory.HOSTILE, 1.0F, 1.1F);
    }

    @Override
    public void stop(E mob, Blackboard blackboard, CooldownTracker cooldowns, ActionStatus reason) {
        if (everHidden) {
            BlockPos opening = findOpening(mob.world, entrance);
            mob.setPosition(opening.getX() + 0.5D, opening.getY(), opening.getZ() + 0.5D);
            mob.setInvisible(false);
            mob.noClip = false;
        }
        mob.setNoGravity(false);

        HiveMemory memory = blackboard.get(AiKeys.HIVE_MEMORY);
        if (memory != null) {
            if (entrance != null)
                memory.setVentBlocked(entrance, false);
            if (exit != null)
                memory.setVentBlocked(exit, false);
        }

        blackboard.remove(AiKeys.VENT_ENTRANCE);
        blackboard.remove(AiKeys.VENT_EXIT);
    }

    private static void shuffle(List<BlockPos> list, Random random) {
        for (int i = list.size() - 1; i > 0; i--) {
            int j = random.nextInt(i + 1);
            BlockPos tmp = list.get(i);
            list.set(i, list.get(j));
            list.set(j, tmp);
        }
    }

    private static boolean isWatchedByAnyPlayer(World level, BlockPos pos) {
        Vec3d to = McCompat.atCenterOf(pos);
        List<EntityPlayer> players = level.getEntitiesWithinAABB(
            EntityPlayer.class,
            new AxisAlignedBB(pos).grow(WATCH_CHECK_RANGE),
            player -> !player.isSpectator()
        );

        for (EntityPlayer player : players) {
            Vec3d from = McCompat.eyePosition(player);
            if (from.squareDistanceTo(to) > WATCH_CHECK_RANGE * WATCH_CHECK_RANGE)
                continue;

            if (VecCompat.clip(level, from, to) == null)
                return true;
        }

        return false;
    }

    @Override
    public boolean isInterruptible() {
        return true;
    }

    @Override
    public int priority() {
        return priority;
    }
}
