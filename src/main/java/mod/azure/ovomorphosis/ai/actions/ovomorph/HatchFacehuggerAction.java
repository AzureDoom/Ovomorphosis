package mod.azure.ovomorphosis.ai.actions.ovomorph;

import com.azure.azurecortex.api.action.Action;
import com.azure.azurecortex.api.action.ActionOutcome;
import com.azure.azurecortex.api.action.ActionStatus;
import com.azure.azurecortex.api.blackboard.Blackboard;
import com.azure.azurecortex.runtime.CooldownTracker;
import com.azure.azurecortex.util.McCompat;
import net.minecraft.util.EnumFacing;
import net.minecraft.util.SoundCategory;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Vec3d;
import net.minecraft.world.World;

import mod.azure.ovomorphosis.entities.facehugger.FacehuggerEntity;
import mod.azure.ovomorphosis.entities.ovomorph.EggStates;
import mod.azure.ovomorphosis.entities.ovomorph.OvomorphEntity;
import mod.azure.ovomorphosis.registry.SoundRegistry;
import mod.azure.ovomorphosis.util.BlockCompat;

public final class HatchFacehuggerAction<G> implements Action<OvomorphEntity, G> {

    private static final double PERCH_HEIGHT = 1.0D;

    private static final int CLIMB_TICKS = 64;

    private static final int CLIMB_OUT_TICKS = 42;

    private static final int PERCH_OUT_TICKS = 28;

    private int ticks;

    private int hatchAt;

    @Override
    public void start(OvomorphEntity egg, Blackboard blackboard, CooldownTracker cooldowns) {
        ticks = 0;
        egg.setEggState(EggStates.HATCHING.ordinal());
        hatchAt = egg.getClimbDirection() != null ? CLIMB_TICKS : 40 + egg.getRNG().nextInt(60 - 40 + 1);
        egg.world
            .playSound(null, new BlockPos(egg), SoundRegistry.OVOMORPH_OPEN, SoundCategory.HOSTILE, 1.0F, 1.0F);
    }

    @Override
    public ActionOutcome<G> tick(OvomorphEntity egg, Blackboard blackboard, CooldownTracker cooldowns) {
        ticks++;

        if (ticks == (egg.getClimbDirection() != null ? CLIMB_OUT_TICKS : PERCH_OUT_TICKS)) {
            egg.setFacehuggerOut(true);
        }

        if (ticks == hatchAt - 1) {
            egg.setFacehuggerEmerged(true);
        }

        if (ticks >= hatchAt) {
            if (!egg.world.isRemote) {
                FacehuggerEntity facehugger = new FacehuggerEntity(egg.world);
                facehugger.setIsInfertile(false);

                int openAbove = egg.getOpenSpaceAbove();
                World level = egg.world;
                BlockPos eggPos = new BlockPos(egg);

                EnumFacing climb = egg.getClimbDirection();
                matchFacing(facehugger, climb == null ? egg.rotationYaw : climb.getHorizontalAngle());

                if (climb != null && egg.isClimbable(climb)) {
                    facehugger.setPosition(
                        egg.getPositionVector().x + climb.getFrontOffsetX(),
                        egg.getPositionVector().y,
                        egg.getPositionVector().z + climb.getFrontOffsetZ()
                    );
                    McCompat.setMotion(facehugger, Vec3d.ZERO);
                    facehugger.beginEmerging();
                } else if (openAbove >= 2) {
                    facehugger.setPosition(
                        egg.getPositionVector().x,
                        egg.getPositionVector().y + PERCH_HEIGHT,
                        egg.getPositionVector().z
                    );
                    McCompat.setMotion(
                        facehugger,
                        (-0.5f + facehugger.getRNG().nextFloat() * (0.5f - -0.5f)),
                        0.7,
                        (-0.5f + facehugger.getRNG().nextFloat() * (0.5f - -0.5f))
                    );
                } else if (openAbove == 1) {
                    BlockPos top = eggPos.up();
                    facehugger.setPosition(top.getX() + 0.5, top.getY(), top.getZ() + 0.5);
                    McCompat.setMotion(
                        facehugger,
                        (-0.2f + facehugger.getRNG().nextFloat() * (0.2f - -0.2f)),
                        0.0,
                        (-0.2f + facehugger.getRNG().nextFloat() * (0.2f - -0.2f))
                    );
                } else {
                    boolean spawned = false;
                    for (
                        EnumFacing dir : new EnumFacing[] {
                            EnumFacing.NORTH,
                            EnumFacing.SOUTH,
                            EnumFacing.EAST,
                            EnumFacing.WEST }
                    ) {
                        BlockPos side = eggPos.offset(dir);
                        if (BlockCompat.isAir(level.getBlockState(side))) {
                            facehugger.setPosition(side.getX() + 0.5, side.getY(), side.getZ() + 0.5);
                            Vec3d nudge = McCompat.atCenterOf(BlockPos.ORIGIN.offset(dir)).scale(0.2);
                            McCompat.setMotion(facehugger, nudge.x, 0.1, nudge.z);
                            spawned = true;
                            break;
                        }
                    }
                    if (!spawned) {
                        facehugger.setPosition(
                            egg.getPositionVector().x,
                            egg.getPositionVector().y + 0.5,
                            egg.getPositionVector().z
                        );
                        McCompat.setMotion(facehugger, 0, 0, 0);
                    }
                }

                egg.world.spawnEntity(facehugger);
            }
            return ActionOutcome.success();
        }

        return ActionOutcome.running();
    }

    private static void matchFacing(FacehuggerEntity facehugger, float yaw) {
        facehugger.rotationYaw = yaw;
        facehugger.prevRotationYaw = yaw;
        facehugger.setRenderYawOffset(yaw);
        facehugger.prevRenderYawOffset = yaw;
        facehugger.setRotationYawHead(yaw);
        facehugger.prevRotationYawHead = yaw;
    }

    @Override
    public void stop(OvomorphEntity egg, Blackboard blackboard, CooldownTracker cooldowns, ActionStatus reason) {
        egg.setHasFacehugger(false);
        egg.setEggState(EggStates.HATCHED.ordinal());
    }

    @Override
    public boolean isInterruptible() {
        return false;
    }

    @Override
    public int priority() {
        return 100;
    }
}
