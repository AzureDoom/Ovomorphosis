package mod.azure.ovomorphosis.ai.actions.xenomorph;

import com.azure.azurecortex.api.action.Action;
import com.azure.azurecortex.api.action.ActionOutcome;
import com.azure.azurecortex.api.action.ActionStatus;
import com.azure.azurecortex.api.blackboard.Blackboard;
import com.azure.azurecortex.api.blackboard.CommonBlackboardKeys;
import com.azure.azurecortex.runtime.CooldownTracker;
import net.minecraft.util.math.BlockPos;
import net.minecraft.world.WorldServer;

import javax.annotation.Nullable;

import mod.azure.ovomorphosis.ai.core.AiKeys;
import mod.azure.ovomorphosis.ai.goap.AiGoalType;
import mod.azure.ovomorphosis.ai.hive.HiveInfestation;
import mod.azure.ovomorphosis.ai.hive.HiveMarch;
import mod.azure.ovomorphosis.ai.hive.HiveRaid;
import mod.azure.ovomorphosis.ai.hive.VentCrawl;
import mod.azure.ovomorphosis.ai.util.HiveMemory;
import mod.azure.ovomorphosis.entities.xenomorph.XenomorphEntity;

public final class InfestAction implements Action<XenomorphEntity, AiGoalType> {

    private static final double BREAK_IN_RANGE_SQR = 14.0D * 14.0D;

    private final int priority;

    private final double speed;

    private final HiveMarch march = new HiveMarch();

    private @Nullable HiveRaid raid;

    private @Nullable BlockPos site;

    private @Nullable BlockPos exit;

    private @Nullable HiveMemory outpost;

    private @Nullable VentCrawl crawl;

    public InfestAction(int priority, double speed) {
        this.priority = priority;
        this.speed = speed;
    }

    @Override
    public void start(XenomorphEntity mob, Blackboard blackboard, CooldownTracker cooldowns) {
        cooldowns.set(CommonBlackboardKeys.PASSIVE_DECISION, 1);
        raid = mob.getRaid();
        site = raid == null ? null : raid.getSite();
        outpost = null;
        crawl = null;
        march.reset();
    }

    @Override
    public ActionOutcome<AiGoalType> tick(XenomorphEntity mob, Blackboard blackboard, CooldownTracker cooldowns) {
        HiveMemory hive = blackboard.get(AiKeys.HIVE_MEMORY);

        if (
            mob.getHealth() <= 0 || hive == null || mob.getSurfaceNavigator() == null
                || !(mob.world instanceof WorldServer)
        ) {
            return ActionOutcome.failed();
        }

        WorldServer level = (WorldServer) mob.world;

        if (crawl != null) {
            if (crawl.tick(mob)) {
                return ActionOutcome.running();
            }

            if (VentCrawl.findOpening(level, exit) != null) {
                mob.setPosition(site.getX() + 0.5D, site.getY(), site.getZ() + 0.5D);
            }

            crawl = null;
            return ActionOutcome.success();
        }

        if (march.isInVent()) {
            march.crawl(mob);
            return ActionOutcome.running();
        }

        if (site == null || mob.getRaid() != raid) {
            return ActionOutcome.success();
        }

        if (new BlockPos(mob).distanceSq(site) <= BREAK_IN_RANGE_SQR && breakIn(mob, level)) {
            return ActionOutcome.running();
        }

        if (march.advance(mob, level, hive, site, speed, mob.getKillZones()) == HiveMarch.Progress.MOVING) {
            return ActionOutcome.running();
        }

        raid.dismiss(mob.getUniqueID());
        return ActionOutcome.success();
    }

    @Override
    public void stop(XenomorphEntity mob, Blackboard blackboard, CooldownTracker cooldowns, ActionStatus reason) {
        march.leaveVent(mob);

        if (crawl != null) {
            crawl.cancel(mob);
            crawl = null;
        }

        if (outpost != null && raid != null && mob.getHealth() > 0 && mob.world instanceof WorldServer) {
            HiveInfestation.furnish((WorldServer) mob.world, outpost, site);
            raid.finish();
            mob.joinHive(outpost);
        }

        outpost = null;
        raid = null;

        if (mob.getSurfaceNavigator() != null) {
            mob.getSurfaceNavigator().stop();
        }
    }

    @Override
    public boolean isInterruptible() {
        return crawl == null;
    }

    @Override
    public int priority() {
        return priority;
    }

    private boolean breakIn(XenomorphEntity mob, WorldServer level) {
        exit = HiveInfestation.findWall(level, site);
        BlockPos entrance = exit == null ? null : HiveInfestation.findEntrance(level, mob, exit);

        if (entrance == null) {
            return false;
        }

        outpost = HiveInfestation.breakIn(level, site, entrance, exit);
        crawl = VentCrawl.enter(mob, entrance, exit);
        return true;
    }
}
