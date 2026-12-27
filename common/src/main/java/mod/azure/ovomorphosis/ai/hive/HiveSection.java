package mod.azure.ovomorphosis.ai.hive;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.NbtUtils;
import net.minecraft.nbt.Tag;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.List;

public final class HiveSection {

    public enum Kind {

        ENTRANCE(1, 4),
        CHAMBER(7, 5),
        TUNNEL(1, 4),
        ROOM(4, 4);

        private final int radius;

        private final int height;

        Kind(int radius, int height) {
            this.radius = radius;
            this.height = height;
        }

        public int radius() {
            return radius;
        }

        public int height() {
            return height;
        }

        public boolean isHollow() {
            return this == CHAMBER || this == ROOM;
        }
    }

    private static final int DOOR_HALF_WIDTH = 1;

    private static final int DOOR_HEIGHT = 3;

    private final Kind kind;

    private final List<BlockPos> path;

    private int stage;

    public HiveSection(Kind kind, List<BlockPos> path) {
        this(kind, path, 0);
    }

    private HiveSection(Kind kind, List<BlockPos> path, int stage) {
        this.kind = kind;
        this.path = List.copyOf(path);
        this.stage = stage;
    }

    public Kind kind() {
        return kind;
    }

    public List<BlockPos> path() {
        return path;
    }

    public BlockPos start() {
        return path.get(0);
    }

    public BlockPos end() {
        return path.get(path.size() - 1);
    }

    public int stage() {
        return stage;
    }

    public void advance() {
        stage++;
    }

    public int stageCount() {
        return kind.isHollow() ? carvingStages() + kind.height() + 4 : path.size();
    }

    public boolean isFurnishing() {
        return kind.isHollow() && stage == stageCount() - 1;
    }

    private int carvingStages() {
        return kind.radius() + 2;
    }

    public static HiveSection finished(Kind kind, BlockPos center) {
        return new HiveSection(kind, List.of(center), Integer.MAX_VALUE);
    }

    public boolean isFinished() {
        return stage >= stageCount();
    }

    public BlockPos workFront() {
        return kind.isHollow() ? start() : path.get(Math.min(stage, path.size() - 1));
    }

    public List<BlockPos> openPath() {
        if (isFinished()) {
            return path;
        }

        return kind.isHollow()
            ? stage > 1 ? path : List.of()
            : path.subList(0, Math.min(stage, path.size()));
    }

    public boolean isInterior(int x, int y, int z) {
        if (kind.isHollow()) {
            return isInsideHollow(x - start().getX(), y - start().getY(), z - start().getZ());
        }

        for (var node : path) {
            if (isInsideTunnel(x - node.getX(), y - node.getY(), z - node.getZ())) {
                return true;
            }
        }

        return false;
    }

    public boolean isInterior(BlockPos pos) {
        return isInterior(pos.getX(), pos.getY(), pos.getZ());
    }

    public boolean isLining(BlockPos pos) {
        if (isInterior(pos)) {
            return false;
        }

        for (var direction : Direction.values()) {
            if (isInterior(pos.relative(direction))) {
                return true;
            }
        }

        return false;
    }

    public boolean isDoorway(BlockPos pos) {
        if (kind != Kind.CHAMBER) {
            return false;
        }

        var x = Math.abs(pos.getX() - start().getX());
        var y = pos.getY() - start().getY();
        var z = Math.abs(pos.getZ() - start().getZ());
        return y >= 0 && y < DOOR_HEIGHT && Math.min(x, z) <= DOOR_HALF_WIDTH;
    }

    public List<BlockPos> interiorCells() {
        return kind.isHollow() ? hollowInterior() : tunnelCells(true);
    }

    public List<BlockPos> liningCells() {
        return kind.isHollow() ? hollowLining() : tunnelCells(false);
    }

    public List<BlockPos> outerFloorCells() {
        return hollowCells((x, y, z) -> y == 0 && isInsideHollow(x, 0, z) && ring(x, z) >= kind.radius() - 1);
    }

    public List<BlockPos> wallBaseCells() {
        return hollowCells((x, y, z) -> y == 0 && isHollowLining(x, 0, z));
    }

    private List<BlockPos> hollowInterior() {
        return stage < carvingStages()
            ? hollowCells((x, y, z) -> ring(x, z) == stage && isInsideHollow(x, y, z))
            : List.of();
    }

    private List<BlockPos> hollowLining() {
        return hollowCells((x, y, z) -> y == stage - carvingStages() - 1 && isHollowLining(x, y, z));
    }

    private static int ring(int x, int z) {
        return (int) Math.sqrt(x * x + z * z);
    }

    @FunctionalInterface
    private interface CellFilter {

        boolean accepts(int x, int y, int z);
    }

    private List<BlockPos> hollowCells(CellFilter filter) {
        var cells = new ArrayList<BlockPos>();
        var reach = kind.radius() + 1;

        for (var y = -1; y <= kind.height() + 1; y++) {
            for (var x = -reach; x <= reach; x++) {
                for (var z = -reach; z <= reach; z++) {
                    if (filter.accepts(x, y, z)) {
                        cells.add(start().offset(x, y, z));
                    }
                }
            }
        }

        return cells;
    }

    private List<BlockPos> tunnelCells(boolean interior) {
        var cells = new ArrayList<BlockPos>();
        var node = path.get(stage);
        var reach = kind.radius() + 1;

        for (var y = -1; y <= kind.height(); y++) {
            for (var x = -reach; x <= reach; x++) {
                for (var z = -reach; z <= reach; z++) {
                    var inside = isInsideTunnel(x, y, z);

                    if (interior && inside) {
                        cells.add(node.offset(x, y, z));
                    } else if (!interior && !inside && touchesTunnel(x, y, z)) {
                        cells.add(node.offset(x, y, z));
                    }
                }
            }
        }

        return cells;
    }

    private boolean isInsideHollow(int x, int y, int z) {
        if (y < 0) {
            return false;
        }

        var radius = kind.radius() + 0.3D;
        var height = (double) kind.height();
        return (x * x + z * z) / (radius * radius) + y * y / (height * height) < 1.0D;
    }

    private boolean isHollowLining(int x, int y, int z) {
        if (isInsideHollow(x, y, z)) {
            return false;
        }

        for (var direction : Direction.values()) {
            if (isInsideHollow(x + direction.getStepX(), y + direction.getStepY(), z + direction.getStepZ())) {
                return true;
            }
        }

        return false;
    }

    private boolean isInsideTunnel(int x, int y, int z) {
        if (y < 0 || y >= kind.height()) {
            return false;
        }

        var limit = y == kind.height() - 1 ? 1 : 2;
        return x * x + z * z <= limit;
    }

    private boolean touchesTunnel(int x, int y, int z) {
        for (var direction : Direction.values()) {
            if (isInsideTunnel(x + direction.getStepX(), y + direction.getStepY(), z + direction.getStepZ())) {
                return true;
            }
        }

        return false;
    }

    public CompoundTag save() {
        var tag = new CompoundTag();
        tag.putString("kind", kind.name());
        tag.putInt("stage", stage);
        var nodes = new ListTag();

        for (var node : path) {
            var entry = new CompoundTag();
            entry.put("pos", NbtUtils.writeBlockPos(node));
            nodes.add(entry);
        }

        tag.put("path", nodes);
        return tag;
    }

    public static @Nullable HiveSection load(CompoundTag tag) {
        var name = tag.getString("kind");
        var path = new ArrayList<BlockPos>();
        var nodes = tag.getList("path", Tag.TAG_COMPOUND);

        for (var i = 0; i < nodes.size(); i++) {
            path.add(NbtUtils.readBlockPos(nodes.getCompound(i).getCompound("pos")));
        }

        for (var kind : Kind.values()) {
            if (kind.name().equals(name) && !path.isEmpty()) {
                return new HiveSection(kind, path, Math.max(0, tag.getInt("stage")));
            }
        }

        return null;
    }
}
