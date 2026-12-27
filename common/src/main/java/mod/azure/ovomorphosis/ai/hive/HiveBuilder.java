package mod.azure.ovomorphosis.ai.hive;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Random;

import mod.azure.ovomorphosis.ai.util.HiveMemory;
import mod.azure.ovomorphosis.blocks.ResinBlock;
import mod.azure.ovomorphosis.registry.BlockRegistry;
import mod.azure.ovomorphosis.services.XenoServices;
import mod.azure.ovomorphosis.util.ModTags;

public final class HiveBuilder {

    private enum Task {
        CARVE,
        LINE,
        VENT,
        WEB
    }

    private record Cell(
        BlockPos pos,
        Task task
    ) {}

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
        ServerLevel level,
        HiveMemory hive,
        Mob worker,
        BlockPos standing,
        @Nullable BlockPos previous
    ) {
        while (!section.isFinished()) {
            if (preparedStage != section.stage()) {
                preparedStage = section.stage();
                prepareStage(hive);
            }

            var open = openCells(level, hive, worker);

            if (open.isEmpty()) {
                section.advance();
                continue;
            }

            return pickNearest(level, open, standing, previous);
        }

        return null;
    }

    public boolean isBreaking(ServerLevel level, BlockPos target) {
        return !HiveTerrain.isOpen(level, target);
    }

    public List<BlockPos> work(ServerLevel level, HiveMemory hive, Mob worker, BlockPos target, int limit) {
        var open = openCells(level, hive, worker);
        var aimed = open.stream().filter(cell -> cell.pos().equals(target)).findFirst().orElse(null);

        if (aimed == null) {
            return List.of();
        }

        open.removeIf(cell -> cell.task() != aimed.task() || cell.pos().distSqr(target) > SWING_SPREAD_SQR);
        open.sort(Comparator.comparingDouble(cell -> cell.pos().distSqr(target)));
        var changed = new ArrayList<BlockPos>();

        for (var cell : open) {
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

    private List<Cell> openCells(ServerLevel level, HiveMemory hive, Mob worker) {
        var open = new ArrayList<Cell>();
        Task current = null;

        for (var cell : cells) {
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
        ServerLevel level,
        List<Cell> open,
        BlockPos standing,
        @Nullable BlockPos previous
    ) {
        BlockPos best = null;
        var bestScore = Double.MAX_VALUE;

        for (var cell : open) {
            var pos = cell.pos();
            var score = Math.sqrt(pos.distSqr(standing.above()));

            if (previous != null) {
                score += Math.sqrt(pos.distSqr(previous)) * TURNING_WEIGHT;
            }

            if (cell.task() != Task.CARVE && (pos.equals(standing) || pos.equals(standing.above()))) {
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

    private static boolean isExposed(ServerLevel level, BlockPos pos) {
        for (var direction : Direction.values()) {
            if (HiveTerrain.isOpen(level, pos.relative(direction))) {
                return true;
            }
        }

        return false;
    }

    public static boolean repair(ServerLevel level, HiveMemory hive, BlockPos pos) {
        hive.forgetBreach(pos);
        return HiveTerrain.isOpen(level, pos)
            && !hive.isPlannedInterior(pos)
            && level.setBlockAndUpdate(pos, BlockRegistry.RESIN_BLOCK.get().defaultBlockState());
    }

    private void prepareStage(HiveMemory hive) {
        cells.clear();
        attempts.clear();
        var random = new Random(section.start().asLong() * 31L + section.stage());
        for (var pos : section.interiorCells()) {
            cells.add(new Cell(pos, Task.CARVE));
        }

        var lining = new ArrayList<>(section.liningCells());

        for (var pos : lining) {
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
        var vents = new ArrayList<>(section.wallBaseCells());
        vents.removeIf(section::isDoorway);
        Collections.shuffle(vents, random);

        for (var pos : vents.subList(0, Math.min(vents.size(), section.kind() == HiveSection.Kind.CHAMBER ? 3 : 1))) {
            cells.add(new Cell(pos, Task.VENT));
        }

        var webs = new ArrayList<>(section.outerFloorCells());
        webs.removeIf(section::isDoorway);
        Collections.shuffle(webs, random);

        for (var pos : webs.subList(0, Math.min(webs.size(), section.kind().radius() * 2))) {
            cells.add(new Cell(pos, Task.WEB));
        }
    }

    private void furnishTunnel(ArrayList<BlockPos> lining, Random random) {
        var node = section.path().get(section.stage());

        if (section.stage() % TUNNEL_VENT_SPACING == TUNNEL_VENT_SPACING - 1) {
            lining.removeIf(pos -> pos.getY() != node.getY());

            if (!lining.isEmpty()) {
                cells.add(new Cell(lining.get(random.nextInt(lining.size())), Task.VENT));
            }
        }

        if (section.kind() == HiveSection.Kind.TUNNEL && section.stage() % TUNNEL_WEB_SPACING == 3) {
            var side = Direction.from2DDataValue(random.nextInt(4));
            cells.add(new Cell(node.relative(side), Task.WEB));
        }
    }

    private boolean needsWork(ServerLevel level, HiveMemory hive, Mob worker, Cell cell) {
        var pos = cell.pos();

        if (!level.isLoaded(pos) || attempts.getOrDefault(pos, 0) >= MAX_ATTEMPTS) {
            return false;
        }

        var state = level.getBlockState(pos);

        return switch (cell.task()) {
            case CARVE -> needsCarving(level, worker, pos, state);
            case LINE -> needsLining(level, hive, worker, pos, state);
            case VENT -> !hive.isPlannedInterior(pos) && !state.is(ModTags.VENT_BLOCKS)
                && (state.is(ModTags.RESIN) || canDig(level, worker, pos));
            case WEB -> state.isAir()
                && level.getBlockState(pos.below()).isFaceSturdy(level, pos.below(), Direction.UP);
        };
    }

    private static boolean needsCarving(ServerLevel level, Mob worker, BlockPos pos, BlockState state) {
        if (state.isAir() || state.is(BlockRegistry.RESIN_WEB_CROSS.get()) || !state.getFluidState().isEmpty()) {
            return false;
        }

        return state.canBeReplaced() || state.is(ModTags.RESIN) || canDig(level, worker, pos);
    }

    private boolean needsLining(ServerLevel level, HiveMemory hive, Mob worker, BlockPos pos, BlockState state) {
        if (state.is(ModTags.RESIN) || state.is(ModTags.VENT_BLOCKS) || hive.isPlannedInterior(pos)) {
            return false;
        }

        var floor = isFloor(pos);

        if (HiveTerrain.isOpen(level, pos)) {
            return floor || section.kind().isHollow() && !section.isDoorway(pos);
        }

        if (!state.getFluidState().isEmpty()) {
            return true;
        }

        return canDig(level, worker, pos) && (floor || section.kind().isHollow() || isCoated(pos));
    }

    private static boolean canDig(ServerLevel level, Mob worker, BlockPos pos) {
        return HiveTerrain.isDiggable(level, pos) && XenoServices.COMMON_REGISTRY.canEntityGrief(level, worker);
    }

    private static boolean isCoated(BlockPos pos) {
        return new Random(pos.asLong() * 0x9E3779B97F4A7C15L).nextFloat() <= TUNNEL_WALL_COVERAGE;
    }

    private boolean apply(ServerLevel level, HiveMemory hive, Mob worker, Cell cell) {
        var pos = cell.pos();
        var state = level.getBlockState(pos);

        if (!HiveTerrain.isOpen(level, pos)) {
            level.levelEvent(2001, pos, Block.getId(state));

            if (!state.is(ModTags.RESIN) && state.getFluidState().isEmpty()) {
                HiveStorage.collect(level, worker, pos, state);
            }
        }

        return switch (cell.task()) {
            case CARVE -> level.setBlockAndUpdate(pos, Blocks.CAVE_AIR.defaultBlockState());
            case LINE -> level.setBlockAndUpdate(pos, resinFor(level, worker, pos, isFloor(pos)));
            case VENT -> placeVent(level, hive, pos);
            case WEB -> placeWeb(level, hive, pos);
        };
    }

    private BlockState resinFor(ServerLevel level, Mob worker, BlockPos pos, boolean floor) {
        var below = pos.below();

        if (floor && level.getBlockState(below).isFaceSturdy(level, below, Direction.UP)) {
            return BlockRegistry.RESIN.get()
                .defaultBlockState()
                .setValue(ResinBlock.LAYERS, 8)
                .setValue(ResinBlock.FACING, Direction.from2DDataValue(worker.getRandom().nextInt(4)));
        }

        return BlockRegistry.RESIN_BLOCK.get().defaultBlockState();
    }

    private static boolean placeVent(ServerLevel level, HiveMemory hive, BlockPos pos) {
        level.setBlockAndUpdate(pos, BlockRegistry.RESIN_VENT.get().defaultBlockState());
        hive.registerVentBlock(pos);
        return true;
    }

    private static boolean placeWeb(ServerLevel level, HiveMemory hive, BlockPos pos) {
        level.setBlockAndUpdate(pos, BlockRegistry.RESIN_WEB_CROSS.get().defaultBlockState());
        hive.trackOwnedWebCross(pos);
        return true;
    }

    private boolean isFloor(BlockPos pos) {
        return section.isInterior(pos.above()) && !section.isInterior(pos.below());
    }
}
