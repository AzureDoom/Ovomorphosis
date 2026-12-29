package mod.azure.ovomorphosis.ai.crawl;

import it.unimi.dsi.fastutil.longs.Long2ByteOpenHashMap;
import it.unimi.dsi.fastutil.longs.LongOpenHashSet;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.tags.FluidTags;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.DoorBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.shapes.CollisionContext;
import net.minecraft.world.phys.shapes.VoxelShape;

import mod.azure.ovomorphosis.entities.AbstractAlienEntity;
import mod.azure.ovomorphosis.entities.ovomorph.OvomorphEntity;
import mod.azure.ovomorphosis.util.ModTags;

public final class LevelSurfaceGrid extends SurfaceGrid {

    private static final byte UNKNOWN = -1;

    private static final double MAX_RAISED_FLOOR = 0.5D;

    private static final double MAX_PANEL_THICKNESS = 0.19D;

    private static final double MAX_FLUSH_FLOOR = 0.1D;

    private static final double BARRIER_HEIGHT = 1.01D;

    private static final double EGG_RANGE = 24.0D;

    private static final double LOW_BODY_HEIGHT = 0.8D;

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
            return isBlockedByEgg(x, y, z) ? HAZARD : openCell(x, y, z);
        }

        if (state.is(ModTags.DANGER_BLOCKS)) {
            return HAZARD;
        }

        var fluid = state.getFluidState();

        if (!fluid.isEmpty() && !fluid.is(FluidTags.WATER)) {
            return HAZARD;
        }

        if (state.getBlock() instanceof DoorBlock) {
            return isUsableDoor(state) ? DOORWAY : SOLID;
        }

        var shape = state.getCollisionShape(level, cursor, CollisionContext.of(mob));

        if (shape.isEmpty()) {
            return fluid.isEmpty() ? openCell(x, y, z) : FLUID;
        }

        var top = shape.max(Direction.Axis.Y);

        if (findPanelSide(shape) >= 0) {
            return PANEL;
        }

        if (shape.min(Direction.Axis.Y) <= 0.01D && top <= maxRaisedFloor()) {
            return top <= MAX_FLUSH_FLOOR || mob.getBbWidth() < SMALL_BODY_WIDTH || isEmptyAbove(level, x, y, z)
                ? RAISED_FLOOR
                : SOLID;
        }

        return SOLID;
    }

    private byte openCell(int x, int y, int z) {
        if (!isTallBarrier(x, y - 1, z)) {
            return OPEN;
        }

        return mob.getBbWidth() < SMALL_BODY_WIDTH || isEmptyAbove(mob.level(), x, y, z) ? RAISED_FLOOR : SOLID;
    }

    private double maxRaisedFloor() {
        return Math.max(MAX_RAISED_FLOOR, 0.98D - mob.getCrawlHalf());
    }

    @Override
    public double floorHeight(int x, int y, int z) {
        if (cell(x, y, z) != RAISED_FLOOR) {
            return 0.0D;
        }

        var level = mob.level();
        cursor.set(x, y, z);
        var shape = level.getBlockState(cursor).getCollisionShape(level, cursor, CollisionContext.of(mob));

        if (!shape.isEmpty()) {
            return shape.max(Direction.Axis.Y);
        }

        cursor.set(x, y - 1, z);
        var below = level.getBlockState(cursor).getCollisionShape(level, cursor, CollisionContext.of(mob));
        return below.isEmpty() ? 0.0D : Math.max(0.0D, below.max(Direction.Axis.Y) - 1.0D);
    }

    @Override
    public int panelSide(int x, int y, int z) {
        if (cell(x, y, z) != PANEL) {
            return -1;
        }

        cursor.set(x, y, z);
        var shape = mob.level()
            .getBlockState(cursor)
            .getCollisionShape(mob.level(), cursor, CollisionContext.of(mob));
        return shape.isEmpty() ? -1 : findPanelSide(shape);
    }

    private static int findPanelSide(VoxelShape shape) {
        var fromX = shape.min(Direction.Axis.X);
        var toX = shape.max(Direction.Axis.X);
        var fromZ = shape.min(Direction.Axis.Z);
        var toZ = shape.max(Direction.Axis.Z);

        if (shape.min(Direction.Axis.Y) > 0.01D || shape.max(Direction.Axis.Y) < 0.99D) {
            return -1;
        }

        if (toX - fromX <= MAX_PANEL_THICKNESS) {
            return fromX <= 0.01D ? SurfaceFace.WEST : toX >= 0.99D ? SurfaceFace.EAST : -1;
        }

        if (toZ - fromZ <= MAX_PANEL_THICKNESS) {
            return fromZ <= 0.01D ? SurfaceFace.NORTH : toZ >= 0.99D ? SurfaceFace.SOUTH : -1;
        }

        return -1;
    }

    @Override
    public boolean isTallBarrier(int x, int y, int z) {
        var level = mob.level();
        cursor.set(x, y, z);

        if (!level.isInWorldBounds(cursor) || !level.isLoaded(cursor)) {
            return false;
        }

        var state = level.getBlockState(cursor);

        if (state.isAir() || state.is(ModTags.DANGER_BLOCKS)) {
            return false;
        }

        var shape = state.getCollisionShape(level, cursor, CollisionContext.of(mob));
        return !shape.isEmpty() && shape.max(Direction.Axis.Y) > BARRIER_HEIGHT;
    }

    @Override
    public boolean canSlipUnder(int x, int y, int z) {
        if (mob.getUprightDimensions().height() >= LOW_BODY_HEIGHT) {
            return false;
        }

        cursor.set(x, y, z);
        var shape = mob.level()
            .getBlockState(cursor)
            .getCollisionShape(mob.level(), cursor, CollisionContext.of(mob));
        return !shape.isEmpty() && !Block.isFaceFull(shape, Direction.DOWN);
    }

    private boolean isUsableDoor(BlockState state) {
        return state.getBlock() instanceof DoorBlock
            && (state.getValue(DoorBlock.OPEN) || mob.canOpenDoors() && state.is(ModTags.OPENABLE_DOORS));
    }

    public void openDoor(int x, int y, int z) {
        if (cell(x, y, z) != DOORWAY) {
            return;
        }

        var pos = new BlockPos(x, y, z);
        var state = mob.level().getBlockState(pos);

        if (state.getBlock() instanceof DoorBlock door && !state.getValue(DoorBlock.OPEN) && isUsableDoor(state)) {
            door.setOpen(mob, mob.level(), state, pos, true);
        }
    }

    @Override
    public double doorwayShiftX(int x, int y, int z) {
        return doorwayShift(x, y, z, Direction.Axis.X);
    }

    @Override
    public double doorwayShiftZ(int x, int y, int z) {
        return doorwayShift(x, y, z, Direction.Axis.Z);
    }

    private double doorwayShift(int x, int y, int z, Direction.Axis axis) {
        cursor.set(x, y, z);
        var state = mob.level().getBlockState(cursor);

        var opened = state.getBlock() instanceof DoorBlock ? state.setValue(DoorBlock.OPEN, true) : state;
        var panel = opened.getCollisionShape(mob.level(), cursor, CollisionContext.of(mob));

        if (panel.isEmpty()) {
            return 0.0D;
        }

        var from = panel.min(axis);
        var to = panel.max(axis);

        if (to - from > 0.5D) {
            return 0.0D;
        }

        return from < 0.5D ? to * 0.5D : (from - 1.0D) * 0.5D;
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
