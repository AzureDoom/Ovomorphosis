package mod.azure.ovomorphosis.ai.crawl;

import com.azure.azurecortex.util.McCompat;
import it.unimi.dsi.fastutil.longs.Long2ByteOpenHashMap;
import it.unimi.dsi.fastutil.longs.LongOpenHashSet;
import net.minecraft.block.BlockDoor;
import net.minecraft.block.material.Material;
import net.minecraft.block.state.IBlockState;
import net.minecraft.entity.Entity;
import net.minecraft.util.EnumFacing;
import net.minecraft.util.math.BlockPos;
import net.minecraft.world.World;

import mod.azure.ovomorphosis.compat.block.DoorCompat;
import mod.azure.ovomorphosis.entities.AbstractAlienEntity;
import mod.azure.ovomorphosis.entities.ovomorph.OvomorphEntity;
import mod.azure.ovomorphosis.util.BlockCompat;
import mod.azure.ovomorphosis.util.CollisionShape;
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

    private static final EnumFacing[] DIRECTIONS = EnumFacing.values();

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
        long key = new BlockPos(x, y, z).toLong();
        byte cached = cells.get(key);

        if (cached != UNKNOWN) {
            return cached;
        }

        byte cell = classify(x, y, z);
        cells.put(key, cell);
        return cell;
    }

    @Override
    public boolean isSupport(int x, int y, int z, int side) {
        long key = new BlockPos(x, y, z).toLong();
        byte mask = supports.get(key);

        if (mask == UNKNOWN) {
            mask = findSupportingSides(x, y, z);
            supports.put(key, mask);
        }

        return (mask & 1 << side) != 0;
    }

    private byte classify(int x, int y, int z) {
        World level = mob.world;
        cursor.setPos(x, y, z);

        if (!level.isValid(cursor) || !level.isBlockLoaded(cursor)) {
            return HAZARD;
        }

        IBlockState state = level.getBlockState(cursor);

        if (BlockCompat.isAir(state)) {
            return isBlockedByEgg(x, y, z) ? HAZARD : openCell(x, y, z);
        }

        if (ModTags.DANGER_BLOCKS.contains(state)) {
            return HAZARD;
        }

        boolean isLiquid = state.getMaterial().isLiquid();

        if (isLiquid && state.getMaterial() != Material.WATER) {
            return HAZARD;
        }

        if (state.getBlock() instanceof BlockDoor) {
            return isUsableDoor(state) ? DOORWAY : SOLID;
        }

        CollisionShape shape = CollisionShape.of(level, cursor, mob);

        if (shape.isEmpty()) {
            return isLiquid ? FLUID : openCell(x, y, z);
        }

        double top = shape.max(EnumFacing.Axis.Y);

        if (findPanelSide(shape) >= 0) {
            return PANEL;
        }

        if (shape.min(EnumFacing.Axis.Y) <= 0.01D && top <= maxRaisedFloor()) {
            return top <= MAX_FLUSH_FLOOR || mob.width < SMALL_BODY_WIDTH || isEmptyAbove(level, x, y, z)
                ? RAISED_FLOOR
                : SOLID;
        }

        return SOLID;
    }

    private byte openCell(int x, int y, int z) {
        if (!isTallBarrier(x, y - 1, z)) {
            return OPEN;
        }

        return mob.width < SMALL_BODY_WIDTH || isEmptyAbove(mob.world, x, y, z) ? RAISED_FLOOR : SOLID;
    }

    private double maxRaisedFloor() {
        return Math.max(MAX_RAISED_FLOOR, 0.98D - mob.getCrawlHalf());
    }

    @Override
    public double floorHeight(int x, int y, int z) {
        if (cell(x, y, z) != RAISED_FLOOR) {
            return 0.0D;
        }

        World level = mob.world;
        cursor.setPos(x, y, z);
        CollisionShape shape = CollisionShape.of(level, cursor, mob);

        if (!shape.isEmpty()) {
            return shape.max(EnumFacing.Axis.Y);
        }

        cursor.setPos(x, y - 1, z);
        CollisionShape below = CollisionShape.of(level, cursor, mob);
        return below.isEmpty() ? 0.0D : Math.max(0.0D, below.max(EnumFacing.Axis.Y) - 1.0D);
    }

    @Override
    public int panelSide(int x, int y, int z) {
        if (cell(x, y, z) != PANEL) {
            return -1;
        }

        cursor.setPos(x, y, z);
        CollisionShape shape = CollisionShape.of(mob.world, cursor, mob);
        return shape.isEmpty() ? -1 : findPanelSide(shape);
    }

    private static int findPanelSide(CollisionShape shape) {
        double fromX = shape.min(EnumFacing.Axis.X);
        double toX = shape.max(EnumFacing.Axis.X);
        double fromZ = shape.min(EnumFacing.Axis.Z);
        double toZ = shape.max(EnumFacing.Axis.Z);

        if (shape.min(EnumFacing.Axis.Y) > 0.01D || shape.max(EnumFacing.Axis.Y) < 0.99D) {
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
        World level = mob.world;
        cursor.setPos(x, y, z);

        if (!level.isValid(cursor) || !level.isBlockLoaded(cursor)) {
            return false;
        }

        IBlockState state = level.getBlockState(cursor);

        if (BlockCompat.isAir(state) || ModTags.DANGER_BLOCKS.contains(state)) {
            return false;
        }

        CollisionShape shape = CollisionShape.of(level, cursor, mob);
        return !shape.isEmpty() && shape.max(EnumFacing.Axis.Y) > BARRIER_HEIGHT;
    }

    @Override
    public boolean canSlipUnder(int x, int y, int z) {
        if (mob.getUprightHeight() >= LOW_BODY_HEIGHT) {
            return false;
        }

        cursor.setPos(x, y, z);
        CollisionShape shape = CollisionShape.of(mob.world, cursor, mob);
        return !shape.isEmpty() && !shape.coversFace(EnumFacing.DOWN);
    }

    private boolean isUsableDoor(IBlockState state) {
        return state.getBlock() instanceof BlockDoor
            && (state.getValue(BlockDoor.OPEN) || mob.canOpenDoors() && DoorCompat.canOpen(state));
    }

    public void openDoor(int x, int y, int z) {
        if (cell(x, y, z) != DOORWAY) {
            return;
        }

        BlockPos pos = new BlockPos(x, y, z);
        IBlockState state = mob.world.getBlockState(pos);

        if (state.getBlock() instanceof BlockDoor && !state.getValue(BlockDoor.OPEN) && isUsableDoor(state)) {
            DoorCompat.open(mob.world, pos, state);
        }
    }

    @Override
    public double doorwayShiftX(int x, int y, int z) {
        return doorwayShift(x, y, z, EnumFacing.Axis.X);
    }

    @Override
    public double doorwayShiftZ(int x, int y, int z) {
        return doorwayShift(x, y, z, EnumFacing.Axis.Z);
    }

    private double doorwayShift(int x, int y, int z, EnumFacing.Axis axis) {
        cursor.setPos(x, y, z);
        IBlockState state = mob.world.getBlockState(cursor);

        IBlockState opened = state.getBlock() instanceof BlockDoor ? state.withProperty(BlockDoor.OPEN, true) : state;
        CollisionShape panel = CollisionShape.of(mob.world, cursor, opened, mob, true);

        if (panel.isEmpty()) {
            return 0.0D;
        }

        double from = panel.min(axis);
        double to = panel.max(axis);

        if (to - from > 0.5D) {
            return 0.0D;
        }

        return from < 0.5D ? to * 0.5D : (from - 1.0D) * 0.5D;
    }

    private boolean isBlockedByEgg(int x, int y, int z) {
        if (!eggsKnown) {
            findEggs();
        }

        return !eggs.isEmpty() && eggs.contains(new BlockPos(x, y, z).toLong());
    }

    private void findEggs() {
        eggsKnown = true;
        eggs.clear();

        for (
            OvomorphEntity egg : mob.world.getEntitiesWithinAABB(
                OvomorphEntity.class,
                mob.getEntityBoundingBox().grow(EGG_RANGE),
                Entity::isEntityAlive
            )
        ) {
            if (egg != (Object) mob && !egg.getEntityBoundingBox().intersects(mob.getEntityBoundingBox())) {
                eggs.add(new BlockPos(egg).toLong());
            }
        }
    }

    private boolean isEmptyAbove(World level, int x, int y, int z) {
        cursor.setPos(x, y + 1, z);
        return McCompat.hasNoCollision(level, cursor);
    }

    private byte findSupportingSides(int x, int y, int z) {
        World level = mob.world;
        cursor.setPos(x, y, z);
        IBlockState state = level.getBlockState(cursor);

        if (state.isFullCube()) {
            return 0x3F;
        }

        CollisionShape shape = CollisionShape.of(level, cursor, mob);
        int mask = 1 << SurfaceFace.UP;

        for (EnumFacing direction : DIRECTIONS) {
            if (shape.touchesFace(direction)) {
                mask |= 1 << direction.ordinal();
            }
        }

        return (byte) mask;
    }
}
