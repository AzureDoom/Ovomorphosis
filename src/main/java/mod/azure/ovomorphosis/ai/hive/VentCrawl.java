package mod.azure.ovomorphosis.ai.hive;

import com.azure.azurecortex.util.McCompat;
import mod.azure.azurelib.util.math.Mth;
import net.minecraft.entity.Entity;
import net.minecraft.entity.player.EntityPlayer;
import net.minecraft.init.SoundEvents;
import net.minecraft.util.EnumFacing;
import net.minecraft.util.SoundCategory;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Vec3d;
import net.minecraft.world.World;

import javax.annotation.Nullable;

import mod.azure.ovomorphosis.entities.AbstractAlienEntity;
import mod.azure.ovomorphosis.registry.SoundRegistry;
import mod.azure.ovomorphosis.util.EntityCompat;
import mod.azure.ovomorphosis.util.ModTags;
import mod.azure.ovomorphosis.util.VecCompat;

public final class VentCrawl {

    private static final double CRAWL_SPEED = 0.8D;

    private static final int MIN_TICKS = 20;

    private static final int MAX_TICKS = 100;

    private static final int RATTLE_INTERVAL = 25;

    private static final int STRUGGLE_INTERVAL = 10;

    private static final int CARGO_SLOWDOWN = 2;

    private final BlockPos entrance;

    private final BlockPos exit;

    private int remaining;

    private int duration;

    private @Nullable BlockPos entered;

    private @Nullable Entity cargo;

    private boolean cargoWasInvisible;

    private VentCrawl(BlockPos entrance, BlockPos exit) {
        this.entrance = entrance;
        this.exit = exit;
        this.remaining = Mth.clamp(
            (int) Math.round(Math.sqrt(entrance.distanceSq(exit)) / CRAWL_SPEED),
            MIN_TICKS,
            MAX_TICKS
        );
        this.duration = remaining;
    }

    public static VentCrawl enter(AbstractAlienEntity mob, BlockPos entrance, BlockPos exit) {
        VentCrawl crawl = new VentCrawl(entrance, exit);
        crawl.rattle(mob.world, entrance);
        mob.getSurfaceNavigator().release();
        mob.setInvisible(true);
        mob.setNoGravity(true);
        mob.noClip = true;
        crawl.hideCargo(mob);
        crawl.entered = findOpeningFacing(mob.world, entrance, new BlockPos(mob));
        crawl.slowForCargo();
        crawl.hold(mob);
        return crawl;
    }

    public static VentCrawl lurk(AbstractAlienEntity mob, BlockPos vent) {
        return enter(mob, vent, vent);
    }

    public void waitInside(AbstractAlienEntity mob) {
        hold(mob);
    }

    public boolean tick(AbstractAlienEntity mob) {
        if (--remaining <= 0) {
            boolean open = findOpening(mob.world, exit) != null;
            emerge(mob, open ? exit : entrance);
            return false;
        }

        if (cargo != null) {
            struggle(mob.world);
        } else if (remaining % RATTLE_INTERVAL == 0) {
            rattle(mob.world, remaining % (RATTLE_INTERVAL * 2) == 0 ? entrance : exit);
        }

        hold(mob);
        return true;
    }

    public void cancel(AbstractAlienEntity mob) {
        emerge(mob, entrance);
    }

    private void hold(AbstractAlienEntity mob) {
        EntityCompat.setPosition(mob, McCompat.atBottomCenterOf(entrance));
        McCompat.setMotion(mob, Vec3d.ZERO);
        mob.fallDistance = 0.0F;
    }

    private void emerge(AbstractAlienEntity mob, BlockPos vent) {
        BlockPos opening = vent.equals(entrance) && entered != null && isOpening(mob.world, vent, entered)
            ? entered
            : findOpening(mob.world, vent);
        EntityCompat.setPosition(mob, McCompat.atBottomCenterOf(opening == null ? vent : opening));
        McCompat.setMotion(mob, Vec3d.ZERO);
        mob.setInvisible(false);
        mob.setNoGravity(false);
        mob.noClip = false;
        mob.isAirBorne = true;

        if (cargo != null) {
            cargo.setInvisible(cargoWasInvisible);
            cargo = null;
        }

        rattle(mob.world, vent);
    }

    private void hideCargo(AbstractAlienEntity mob) {
        cargo = EntityCompat.getFirstPassenger(mob);

        if (cargo != null) {
            cargoWasInvisible = cargo.isInvisible();
            cargo.setInvisible(true);
        }
    }

    private void slowForCargo() {
        if (cargo != null) {
            remaining *= CARGO_SLOWDOWN;
            duration = remaining;
        }
    }

    private void struggle(World level) {
        if (remaining % STRUGGLE_INTERVAL != 0) {
            return;
        }

        double progress = 1.0D - (double) remaining / duration;
        BlockPos where = new BlockPos(
            VecCompat.lerp(McCompat.atCenterOf(entrance), McCompat.atCenterOf(exit), progress)
        );
        rattle(level, where);

        if (cargo instanceof EntityPlayer) {
            level.playSound(null, where, SoundEvents.ENTITY_PLAYER_HURT, SoundCategory.HOSTILE, 1.0F, 0.8F);
        }
    }

    private void rattle(World level, BlockPos pos) {
        level.playSound(null, pos, SoundRegistry.VENT_RATTLE, SoundCategory.HOSTILE, 1.0F, 1.0F);
    }

    public static @Nullable BlockPos findOpening(World level, BlockPos vent) {
        if (!level.isBlockLoaded(vent) || !ModTags.VENT_BLOCKS.contains(level.getBlockState(vent))) {
            return null;
        }

        for (EnumFacing direction : EnumFacing.values()) {
            BlockPos opening = vent.offset(direction);

            if (direction.getFrontOffsetY() == 0 && isClear(level, opening) && isClear(level, opening.up())) {
                return opening;
            }
        }

        return null;
    }

    public static @Nullable BlockPos findOpeningFacing(World level, BlockPos vent, BlockPos toward) {
        BlockPos best = null;

        for (EnumFacing direction : EnumFacing.values()) {
            BlockPos opening = vent.offset(direction);

            if (
                isOpening(level, vent, opening)
                    && (best == null || opening.distanceSq(toward) < best.distanceSq(toward))
            ) {
                best = opening;
            }
        }

        return best;
    }

    public static boolean isOpening(World level, BlockPos vent, BlockPos opening) {
        return level.isBlockLoaded(vent) && ModTags.VENT_BLOCKS.contains(level.getBlockState(vent))
            && opening.getY() == vent.getY() && opening.distanceSq(vent) == 1.0D
            && isClear(level, opening) && isClear(level, opening.up());
    }

    private static boolean isClear(World level, BlockPos pos) {
        return McCompat.hasNoCollision(level, pos);
    }
}
