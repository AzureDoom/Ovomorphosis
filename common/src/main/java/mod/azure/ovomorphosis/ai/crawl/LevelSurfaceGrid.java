package mod.azure.ovomorphosis.ai.crawl;

import it.unimi.dsi.fastutil.longs.Long2ByteOpenHashMap;
import it.unimi.dsi.fastutil.longs.LongOpenHashSet;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.tags.FluidTags;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.shapes.CollisionContext;

import mod.azure.ovomorphosis.entities.AbstractAlienEntity;
import mod.azure.ovomorphosis.entities.ovomorph.OvomorphEntity;
import mod.azure.ovomorphosis.util.ModTags;

public final class LevelSurfaceGrid extends SurfaceGrid {

    private static final byte UNKNOWN = -1;

    private static final double MAX_RAISED_FLOOR = 0.5D;

    private static final double MAX_FLUSH_FLOOR = 0.1D;

    private static final double EGG_RANGE = 24.0D;

    private static final double SMALL_BODY_WIDTH = 0.5D;

    private static final Direction[] DIRECTIONS = Direction.values();

    private final AbstractAlienEntity mob;

    private final Long2ByteOpenHashMap cells = new Long2ByteOpenHashMap();

    private final Long2ByteOpenHashMap supports = new Long2ByteOpenHashMap();

    private final LongOpenHashSet eggs = new LongOpenHashSet();

    private boolean eggsKnown;

    private final BlockPos.MutableBlockPos cursor = new BlockPos.MutableBlockPos();

    public LevelSurfaceGrid(AbstractAlienEntity mob) {
        this.mob = mob;
        this.cells.defaultReturnValue(UNKNOWN);
        this.supports.defaultReturnValue(UNKNOWN);
    }

    public void clear() {
        cells.clear();
        supports.clear();
        eggsKnown = false;
    }

    @Override
    public byte cell(int x, int y, int z) {
        var key = BlockPos.asLong(x, y, z);
        var cached = cells.get(key);

        if (cached != UNKNOWN) {
            return cached;
        }

        var cell = classify(x, y, z);
        cells.put(key, cell);
        return cell;
    }

    @Override
    public boolean isSupport(int x, int y, int z, int side) {
        var key = BlockPos.asLong(x, y, z);
        var mask = supports.get(key);

        if (mask == UNKNOWN) {
            mask = findSupportingSides(x, y, z);
            supports.put(key, mask);
        }

        return (mask & 1 << side) != 0;
    }

    private byte classify(int x, int y, int z) {
        var level = mob.level();
        cursor.set(x, y, z);

        if (!level.isInWorldBounds(cursor) || !level.isLoaded(cursor)) {
            return HAZARD;
        }

        var state = level.getBlockState(cursor);

        if (state.isAir()) {
            return isBlockedByEgg(x, y, z) ? HAZARD : OPEN;
        }

        if (state.is(ModTags.DANGER_BLOCKS)) {
            return HAZARD;
        }

        var fluid = state.getFluidState();

        if (!fluid.isEmpty() && !fluid.is(FluidTags.WATER)) {
            return HAZARD;
        }

        var shape = state.getCollisionShape(level, cursor, CollisionContext.of(mob));

        if (shape.isEmpty()) {
            return fluid.isEmpty() ? OPEN : FLUID;
        }

        var top = shape.max(Direction.Axis.Y);

        if (shape.min(Direction.Axis.Y) <= 0.01D && top <= MAX_RAISED_FLOOR) {
            return top <= MAX_FLUSH_FLOOR || mob.getBbWidth() < SMALL_BODY_WIDTH || isEmptyAbove(level, x, y, z)
                ? RAISED_FLOOR
                : SOLID;
        }

        return SOLID;
    }

    private boolean isBlockedByEgg(int x, int y, int z) {
        if (!eggsKnown) {
            findEggs();
        }

        return !eggs.isEmpty() && eggs.contains(BlockPos.asLong(x, y, z));
    }

    private void findEggs() {
        eggsKnown = true;
        eggs.clear();

        for (
            var egg : mob.level()
                .getEntitiesOfClass(
                    OvomorphEntity.class,
                    mob.getBoundingBox().inflate(EGG_RANGE),
                    OvomorphEntity::isAlive
                )
        ) {
            if (egg != (Object) mob && !egg.getBoundingBox().intersects(mob.getBoundingBox())) {
                eggs.add(egg.blockPosition().asLong());
            }
        }
    }

    private boolean isEmptyAbove(Level level, int x, int y, int z) {
        cursor.set(x, y + 1, z);
        return level.getBlockState(cursor).getCollisionShape(level, cursor, CollisionContext.of(mob)).isEmpty();
    }

    private byte findSupportingSides(int x, int y, int z) {
        var level = mob.level();
        cursor.set(x, y, z);
        var state = level.getBlockState(cursor);

        if (state.isCollisionShapeFullBlock(level, cursor)) {
            return 0x3F;
        }

        var shape = state.getCollisionShape(level, cursor, CollisionContext.of(mob));
        var mask = 1 << SurfaceFace.UP;

        for (var direction : DIRECTIONS) {
            if (!shape.getFaceShape(direction).isEmpty()) {
                mask |= 1 << direction.ordinal();
            }
        }

        return (byte) mask;
    }
}
