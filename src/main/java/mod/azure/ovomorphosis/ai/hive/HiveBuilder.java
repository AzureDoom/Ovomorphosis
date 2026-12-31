package mod.azure.ovomorphosis.ai.hive;

import com.google.common.collect.ImmutableList;
import net.minecraft.block.Block;
import net.minecraft.block.state.IBlockState;
import net.minecraft.entity.EntityLiving;
import net.minecraft.init.Blocks;
import net.minecraft.util.EnumFacing;
import net.minecraft.util.math.BlockPos;
import net.minecraft.world.WorldServer;

import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Random;
import javax.annotation.Nullable;

import mod.azure.ovomorphosis.ai.util.HiveMemory;
import mod.azure.ovomorphosis.blocks.ResinBlock;
import mod.azure.ovomorphosis.registry.BlockRegistry;
import mod.azure.ovomorphosis.util.BlockCompat;
import mod.azure.ovomorphosis.util.GriefingRules;
import mod.azure.ovomorphosis.util.ModTags;

public final class HiveBuilder {

    private enum Task {
        CARVE,
        LINE,
        VENT,
        WEB
    }

    private static final class Cell {

        private final BlockPos pos;

        private final Task task;

        private Cell(BlockPos pos, Task task) {
            this.pos = pos;
            this.task = task;
        }

        public BlockPos pos() {
            return pos;
        }

        public Task task() {
            return task;
        }

        @Override
        public boolean equals(Object other) {
            if (this == other) {
                return true;
            }
            if (!(other instanceof Cell)) {
                return false;
            }
            Cell that = (Cell) other;
            return Objects.equals(pos, that.pos)
                && Objects.equals(task, that.task);
        }

        @Override
        public int hashCode() {
            return Objects.hash(pos, task);
        }
    }

    private static final float TUNNEL_WALL_COVERAGE = 0.8F;

    private static final int TUNNEL_VENT_SPACING = 5;

    private static final int TUNNEL_WEB_SPACING = 7;

    private static final int MAX_ATTEMPTS = 6;

    private static final double SWING_SPREAD_SQR = 2.3D * 2.3D;

    private static final double TURNING_WEIGHT = 0.6D;

    private static final double UNDERFOOT_PENALTY = 6.0D;

    private final HiveSection section;

    private final List<Cell> cells = new ArrayList<>();

    private final Map<BlockPos, Integer> attempts = new HashMap<>();

    private int preparedStage = -1;

    public HiveBuilder(HiveSection section) {
        this.section = section;
    }

    public HiveSection section() {
        return section;
    }

    public @Nullable BlockPos findTarget(
        WorldServer level,
        HiveMemory hive,
        EntityLiving worker,
        BlockPos standing,
        @Nullable BlockPos previous
    ) {
        while (!section.isFinished()) {
            if (preparedStage != section.stage()) {
                preparedStage = section.stage();
                prepareStage(hive);
            }

            List<Cell> open = openCells(level, hive, worker);

            if (open.isEmpty()) {
                section.advance();
                continue;
            }

            return pickNearest(level, open, standing, previous);
        }

        return null;
    }

    public boolean isBreaking(WorldServer level, BlockPos target) {
        return !HiveTerrain.isOpen(level, target);
    }

    public List<BlockPos> work(WorldServer level, HiveMemory hive, EntityLiving worker, BlockPos target, int limit) {
        List<Cell> open = openCells(level, hive, worker);
        Cell aimed = open.stream().filter(cell -> cell.pos().equals(target)).findFirst().orElse(null);

        if (aimed == null) {
            return ImmutableList.of();
        }

        open.removeIf(cell -> cell.task() != aimed.task() || cell.pos().distanceSq(target) > SWING_SPREAD_SQR);
        open.sort(Comparator.comparingDouble(cell -> cell.pos().distanceSq(target)));
        ArrayList<BlockPos> changed = new ArrayList<BlockPos>();

        for (Cell cell : open) {
            if (changed.size() >= limit) {
                break;
            }

            if (cell.task() == Task.CARVE && !cell.equals(aimed) && !isExposed(level, cell.pos())) {
                continue;
            }

            attempts.merge(cell.pos(), 1, Integer::sum);

            if (apply(level, hive, worker, cell)) {
                changed.add(cell.pos());
            }
        }

        return changed;
    }

    public void giveUpOn(BlockPos target) {
        cells.removeIf(cell -> cell.task() != Task.CARVE && cell.pos().equals(target));
    }

    private List<Cell> openCells(WorldServer level, HiveMemory hive, EntityLiving worker) {
        ArrayList<Cell> open = new ArrayList<Cell>();
        Task current = null;

        for (Cell cell : cells) {
            if (current != null && cell.task().compareTo(current) > 0) {
                break;
            }

            if (needsWork(level, hive, worker, cell)) {
                current = cell.task();
                open.add(cell);
            }
        }

        return open;
    }

    private static BlockPos pickNearest(
        WorldServer level,
        List<Cell> open,
        BlockPos standing,
        @Nullable BlockPos previous
    ) {
        BlockPos best = null;
        double bestScore = Double.MAX_VALUE;

        for (Cell cell : open) {
            BlockPos pos = cell.pos();
            double score = Math.sqrt(pos.distanceSq(standing.up()));

            if (previous != null) {
                score += Math.sqrt(pos.distanceSq(previous)) * TURNING_WEIGHT;
            }

            if (cell.task() != Task.CARVE && (pos.equals(standing) || pos.equals(standing.up()))) {
                score += UNDERFOOT_PENALTY;
            }

            if (cell.task() == Task.CARVE && !isExposed(level, pos)) {
                score += 1000.0D;
            }

            if (score < bestScore) {
                bestScore = score;
                best = pos;
            }
        }

        return best;
    }

    private static boolean isExposed(WorldServer level, BlockPos pos) {
        for (EnumFacing direction : EnumFacing.values()) {
            if (HiveTerrain.isOpen(level, pos.offset(direction))) {
                return true;
            }
        }

        return false;
    }

    public static boolean repair(WorldServer level, HiveMemory hive, BlockPos pos) {
        hive.forgetBreach(pos);
        return HiveTerrain.isOpen(level, pos)
            && !hive.isPlannedInterior(pos)
            && level.setBlockState(pos, BlockRegistry.RESIN_BLOCK.getDefaultState());
    }

    private void prepareStage(HiveMemory hive) {
        cells.clear();
        attempts.clear();
        Random random = new Random(section.start().toLong() * 31L + section.stage());
        for (BlockPos pos : section.interiorCells()) {
            cells.add(new Cell(pos, Task.CARVE));
        }

        ArrayList<BlockPos> lining = new ArrayList<>(section.liningCells());

        for (BlockPos pos : lining) {
            if (!hive.isPlannedInterior(pos)) {
                cells.add(new Cell(pos, Task.LINE));
            }
        }

        if (section.isFurnishing()) {
            furnishHollow(random);
        } else if (!section.kind().isHollow()) {
            furnishTunnel(lining, random);
        }
    }

    private void furnishHollow(Random random) {
        ArrayList<BlockPos> vents = new ArrayList<>(section.wallBaseCells());
        vents.removeIf(section::isDoorway);
        Collections.shuffle(vents, random);

        for (
            BlockPos pos : vents.subList(0, Math.min(vents.size(), section.kind() == HiveSection.Kind.CHAMBER ? 3 : 1))
        ) {
            cells.add(new Cell(pos, Task.VENT));
        }

        ArrayList<BlockPos> webs = new ArrayList<>(section.outerFloorCells());
        webs.removeIf(section::isDoorway);
        Collections.shuffle(webs, random);

        for (BlockPos pos : webs.subList(0, Math.min(webs.size(), section.kind().radius() * 2))) {
            cells.add(new Cell(pos, Task.WEB));
        }
    }

    private void furnishTunnel(ArrayList<BlockPos> lining, Random random) {
        BlockPos node = section.path().get(section.stage());

        if (section.stage() % TUNNEL_VENT_SPACING == TUNNEL_VENT_SPACING - 1) {
            lining.removeIf(pos -> pos.getY() != node.getY());

            if (!lining.isEmpty()) {
                cells.add(new Cell(lining.get(random.nextInt(lining.size())), Task.VENT));
            }
        }

        if (section.kind() == HiveSection.Kind.TUNNEL && section.stage() % TUNNEL_WEB_SPACING == 3) {
            EnumFacing side = EnumFacing.getHorizontal(random.nextInt(4));
            cells.add(new Cell(node.offset(side), Task.WEB));
        }
    }

    private boolean needsWork(WorldServer level, HiveMemory hive, EntityLiving worker, Cell cell) {
        BlockPos pos = cell.pos();

        if (!level.isBlockLoaded(pos) || attempts.getOrDefault(pos, 0) >= MAX_ATTEMPTS) {
            return false;
        }

        IBlockState state = level.getBlockState(pos);

        switch (cell.task()) {
            case CARVE:
                return needsCarving(level, worker, pos, state);
            case LINE:
                return needsLining(level, hive, worker, pos, state);
            case VENT:
                return !hive.isPlannedInterior(pos) && !ModTags.VENT_BLOCKS.contains(state)
                    && (ModTags.RESIN.contains(state) || canDig(level, worker, pos));
            case WEB:
                return BlockCompat.isAir(state)
                    && level.getBlockState(pos.down()).isSideSolid(level, pos.down(), EnumFacing.UP);
            default:
                throw new IllegalStateException();
        }
    }

    private static boolean needsCarving(WorldServer level, EntityLiving worker, BlockPos pos, IBlockState state) {
        if (
            BlockCompat.isAir(state) || (state.getBlock() == BlockRegistry.RESIN_WEB_CROSS) || state.getMaterial()
                .isLiquid()
        ) {
            return false;
        }

        return state.getMaterial().isReplaceable() || ModTags.RESIN.contains(state) || canDig(level, worker, pos);
    }

    private boolean needsLining(
        WorldServer level,
        HiveMemory hive,
        EntityLiving worker,
        BlockPos pos,
        IBlockState state
    ) {
        if (ModTags.RESIN.contains(state) || ModTags.VENT_BLOCKS.contains(state) || hive.isPlannedInterior(pos)) {
            return false;
        }

        boolean floor = isFloor(pos);

        if (HiveTerrain.isOpen(level, pos)) {
            return floor || section.kind().isHollow() && !section.isDoorway(pos);
        }

        if (state.getMaterial().isLiquid()) {
            return true;
        }

        return canDig(level, worker, pos) && (floor || section.kind().isHollow() || isCoated(pos));
    }

    private static boolean canDig(WorldServer level, EntityLiving worker, BlockPos pos) {
        return HiveTerrain.isDiggable(level, pos) && GriefingRules.canEntityGrief(level, worker);
    }

    private static boolean isCoated(BlockPos pos) {
        return new Random(pos.toLong() * 0x9E3779B97F4A7C15L).nextFloat() <= TUNNEL_WALL_COVERAGE;
    }

    private boolean apply(WorldServer level, HiveMemory hive, EntityLiving worker, Cell cell) {
        BlockPos pos = cell.pos();
        IBlockState state = level.getBlockState(pos);

        if (!HiveTerrain.isOpen(level, pos)) {
            level.playEvent(2001, pos, Block.getStateId(state));

            if (!ModTags.RESIN.contains(state) && !state.getMaterial().isLiquid()) {
                HiveStorage.collect(level, worker, pos, state);
            }
        }

        switch (cell.task()) {
            case CARVE:
                return level.setBlockState(pos, Blocks.AIR.getDefaultState());
            case LINE:
                return level.setBlockState(pos, resinFor(level, worker, pos, isFloor(pos)));
            case VENT:
                return placeVent(level, hive, pos);
            case WEB:
                return placeWeb(level, hive, pos);
            default:
                throw new IllegalStateException();
        }
    }

    private IBlockState resinFor(WorldServer level, EntityLiving worker, BlockPos pos, boolean floor) {
        BlockPos below = pos.down();

        if (floor && level.getBlockState(below).isSideSolid(level, below, EnumFacing.UP)) {
            return BlockRegistry.RESIN.getDefaultState()
                .withProperty(ResinBlock.LAYERS, 8)
                .withProperty(ResinBlock.FACING, EnumFacing.getHorizontal(worker.getRNG().nextInt(4)));
        }

        return BlockRegistry.RESIN_BLOCK.getDefaultState();
    }

    private static boolean placeVent(WorldServer level, HiveMemory hive, BlockPos pos) {
        level.setBlockState(pos, BlockRegistry.RESIN_VENT.getDefaultState());
        hive.registerVentBlock(pos);
        return true;
    }

    private static boolean placeWeb(WorldServer level, HiveMemory hive, BlockPos pos) {
        level.setBlockState(pos, BlockRegistry.RESIN_WEB_CROSS.getDefaultState());
        hive.trackOwnedWebCross(pos);
        return true;
    }

    private boolean isFloor(BlockPos pos) {
        return section.isInterior(pos.up()) && !section.isInterior(pos.down());
    }
}
