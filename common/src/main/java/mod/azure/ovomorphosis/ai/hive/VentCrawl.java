package mod.azure.ovomorphosis.ai.hive;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.sounds.SoundSource;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.Vec3;
import org.jetbrains.annotations.Nullable;

import mod.azure.ovomorphosis.entities.AbstractAlienEntity;
import mod.azure.ovomorphosis.registry.SoundRegistry;
import mod.azure.ovomorphosis.util.ModTags;

public final class VentCrawl {

    private static final double CRAWL_SPEED = 0.8D;

    private static final int MIN_TICKS = 20;

    private static final int MAX_TICKS = 100;

    private static final int RATTLE_INTERVAL = 25;

    private final BlockPos entrance;

    private final BlockPos exit;

    private int remaining;

    private @Nullable Entity cargo;

    private boolean cargoWasInvisible;

    private VentCrawl(BlockPos entrance, BlockPos exit) {
        this.entrance = entrance;
        this.exit = exit;
        this.remaining = Mth.clamp(
            (int) Math.round(Math.sqrt(entrance.distSqr(exit)) / CRAWL_SPEED),
            MIN_TICKS,
            MAX_TICKS
        );
    }

    public static VentCrawl enter(AbstractAlienEntity mob, BlockPos entrance, BlockPos exit) {
        var crawl = new VentCrawl(entrance, exit);
        crawl.rattle(mob.level(), entrance);
        mob.getSurfaceNavigator().release();
        mob.setInvisible(true);
        mob.setNoGravity(true);
        mob.noPhysics = true;
        crawl.hideCargo(mob);
        crawl.hold(mob);
        return crawl;
    }

    public boolean tick(AbstractAlienEntity mob) {
        if (--remaining <= 0) {
            var open = findOpening(mob.level(), exit) != null;
            emerge(mob, open ? exit : entrance);
            return false;
        }

        if (remaining % RATTLE_INTERVAL == 0) {
            rattle(mob.level(), remaining % (RATTLE_INTERVAL * 2) == 0 ? entrance : exit);
        }

        hold(mob);
        return true;
    }

    public void cancel(AbstractAlienEntity mob) {
        emerge(mob, entrance);
    }

    private void hold(AbstractAlienEntity mob) {
        mob.setPos(Vec3.atBottomCenterOf(entrance));
        mob.setDeltaMovement(Vec3.ZERO);
        mob.resetFallDistance();
    }

    private void emerge(AbstractAlienEntity mob, BlockPos vent) {
        var opening = findOpening(mob.level(), vent);
        mob.setPos(Vec3.atBottomCenterOf(opening == null ? vent : opening));
        mob.setDeltaMovement(Vec3.ZERO);
        mob.setInvisible(false);
        mob.setNoGravity(false);
        mob.noPhysics = false;
        mob.hasImpulse = true;

        if (cargo != null) {
            cargo.setInvisible(cargoWasInvisible);
            cargo = null;
        }

        rattle(mob.level(), vent);
    }

    private void hideCargo(AbstractAlienEntity mob) {
        cargo = mob.getFirstPassenger();

        if (cargo != null) {
            cargoWasInvisible = cargo.isInvisible();
            cargo.setInvisible(true);
        }
    }

    private void rattle(Level level, BlockPos pos) {
        level.playSound(null, pos, SoundRegistry.VENT_RATTLE.get(), SoundSource.HOSTILE, 1.0F, 1.0F);
    }

    public static @Nullable BlockPos findOpening(Level level, BlockPos vent) {
        if (!level.isLoaded(vent) || !level.getBlockState(vent).is(ModTags.VENT_BLOCKS)) {
            return null;
        }

        for (var direction : Direction.values()) {
            var opening = vent.relative(direction);

            if (direction.getStepY() == 0 && isClear(level, opening) && isClear(level, opening.above())) {
                return opening;
            }
        }

        return null;
    }

    private static boolean isClear(Level level, BlockPos pos) {
        return level.getBlockState(pos).getCollisionShape(level, pos).isEmpty();
    }
}
