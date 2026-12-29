package mod.azure.ovomorphosis.ai.actions.ovomorph;

import com.azure.azurecortex.api.action.Action;
import com.azure.azurecortex.api.action.ActionOutcome;
import com.azure.azurecortex.api.action.ActionStatus;
import com.azure.azurecortex.api.blackboard.Blackboard;
import com.azure.azurecortex.runtime.CooldownTracker;
import net.minecraft.core.Direction;
import net.minecraft.sounds.SoundSource;
import net.minecraft.util.Mth;
import net.minecraft.world.phys.Vec3;

import mod.azure.ovomorphosis.entities.facehugger.FacehuggerEntity;
import mod.azure.ovomorphosis.entities.ovomorph.EggStates;
import mod.azure.ovomorphosis.entities.ovomorph.OvomorphEntity;
import mod.azure.ovomorphosis.registry.EntityRegistry;
import mod.azure.ovomorphosis.registry.SoundRegistry;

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
        hatchAt = egg.getClimbDirection() != null ? CLIMB_TICKS : 40 + egg.getRandom().nextInt(60 - 40 + 1);
        egg.level()
            .playSound(egg, egg.blockPosition(), SoundRegistry.OVOMORPH_OPEN.get(), SoundSource.HOSTILE, 1.0F, 1.0F);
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
            if (!egg.level().isClientSide()) {
                var facehugger = new FacehuggerEntity(EntityRegistry.FACEHUGGER.get(), egg.level());
                facehugger.setIsInfertile(false);

                var openAbove = egg.getOpenSpaceAbove();
                var level = egg.level();
                var eggPos = egg.blockPosition();

                var climb = egg.getClimbDirection();
                matchFacing(facehugger, climb == null ? egg.getYRot() : climb.toYRot());

                if (climb != null && egg.isClimbable(climb)) {
                    facehugger.setPos(
                        egg.position().x + climb.getStepX(),
                        egg.position().y,
                        egg.position().z + climb.getStepZ()
                    );
                    facehugger.setDeltaMovement(Vec3.ZERO);
                    facehugger.beginEmerging();
                } else if (openAbove >= 2) {
                    facehugger.setPos(egg.position().x, egg.position().y + PERCH_HEIGHT, egg.position().z);
                    facehugger.setDeltaMovement(
                        Mth.nextFloat(facehugger.getRandom(), -0.5f, 0.5f),
                        0.7,
                        Mth.nextFloat(facehugger.getRandom(), -0.5f, 0.5f)
                    );
                } else if (openAbove == 1) {
                    var top = eggPos.above();
                    facehugger.setPos(top.getX() + 0.5, top.getY(), top.getZ() + 0.5);
                    facehugger.setDeltaMovement(
                        Mth.nextFloat(facehugger.getRandom(), -0.2f, 0.2f),
                        0.0,
                        Mth.nextFloat(facehugger.getRandom(), -0.2f, 0.2f)
                    );
                } else {
                    var spawned = false;
                    for (
                        var dir : new Direction[] { Direction.NORTH, Direction.SOUTH, Direction.EAST, Direction.WEST }
                    ) {
                        var side = eggPos.relative(dir);
                        if (level.getBlockState(side).isAir()) {
                            facehugger.setPos(side.getX() + 0.5, side.getY(), side.getZ() + 0.5);
                            var nudge = Vec3.atCenterOf(dir.getUnitVec3i()).scale(0.2);
                            facehugger.setDeltaMovement(nudge.x, 0.1, nudge.z);
                            spawned = true;
                            break;
                        }
                    }
                    if (!spawned) {
                        facehugger.setPos(egg.position().x, egg.position().y + 0.5, egg.position().z);
                        facehugger.setDeltaMovement(0, 0, 0);
                    }
                }

                egg.level().addFreshEntity(facehugger);
            }
            return ActionOutcome.success();
        }

        return ActionOutcome.running();
    }

    private static void matchFacing(FacehuggerEntity facehugger, float yaw) {
        facehugger.setYRot(yaw);
        facehugger.yRotO = yaw;
        facehugger.setYBodyRot(yaw);
        facehugger.yBodyRotO = yaw;
        facehugger.setYHeadRot(yaw);
        facehugger.yHeadRotO = yaw;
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
