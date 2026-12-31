package mod.azure.ovomorphosis.ai.hive;

import com.google.common.collect.ImmutableList;
import net.minecraft.nbt.NBTTagCompound;
import net.minecraft.nbt.NBTTagList;
import net.minecraft.nbt.NBTUtil;
import net.minecraft.util.EnumFacing;
import net.minecraft.util.math.BlockPos;
import net.minecraftforge.common.util.Constants;

import java.util.ArrayList;
import java.util.List;
import javax.annotation.Nullable;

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
        this.path = ImmutableList.copyOf(path);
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
        return new HiveSection(kind, ImmutableList.of(center), Integer.MAX_VALUE);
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
            ? stage > 1 ? path : ImmutableList.of()
            : path.subList(0, Math.min(stage, path.size()));
    }

    public boolean isInterior(int x, int y, int z) {
        if (kind.isHollow()) {
            return isInsideHollow(x - start().getX(), y - start().getY(), z - start().getZ());
        }

        for (BlockPos node : path) {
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

        for (EnumFacing direction : EnumFacing.values()) {
            if (isInterior(pos.offset(direction))) {
                return true;
            }
        }

        return false;
    }

    public boolean isDoorway(BlockPos pos) {
        if (kind != Kind.CHAMBER) {
            return false;
        }

        int x = Math.abs(pos.getX() - start().getX());
        int y = pos.getY() - start().getY();
        int z = Math.abs(pos.getZ() - start().getZ());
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
            : ImmutableList.of();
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
        ArrayList<BlockPos> cells = new ArrayList<BlockPos>();
        int reach = kind.radius() + 1;

        for (int y = -1; y <= kind.height() + 1; y++) {
            for (int x = -reach; x <= reach; x++) {
                for (int z = -reach; z <= reach; z++) {
                    if (filter.accepts(x, y, z)) {
                        cells.add(start().add(x, y, z));
                    }
                }
            }
        }

        return cells;
    }

    private List<BlockPos> tunnelCells(boolean interior) {
        ArrayList<BlockPos> cells = new ArrayList<BlockPos>();
        BlockPos node = path.get(stage);
        int reach = kind.radius() + 1;

        for (int y = -1; y <= kind.height(); y++) {
            for (int x = -reach; x <= reach; x++) {
                for (int z = -reach; z <= reach; z++) {
                    boolean inside = isInsideTunnel(x, y, z);

                    if (interior && inside) {
                        cells.add(node.add(x, y, z));
                    } else if (!interior && !inside && touchesTunnel(x, y, z)) {
                        cells.add(node.add(x, y, z));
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

        double radius = kind.radius() + 0.3D;
        double height = (double) kind.height();
        return (x * x + z * z) / (radius * radius) + y * y / (height * height) < 1.0D;
    }

    private boolean isHollowLining(int x, int y, int z) {
        if (isInsideHollow(x, y, z)) {
            return false;
        }

        for (EnumFacing direction : EnumFacing.values()) {
            if (
                isInsideHollow(
                    x + direction.getFrontOffsetX(),
                    y + direction.getFrontOffsetY(),
                    z + direction.getFrontOffsetZ()
                )
            ) {
                return true;
            }
        }

        return false;
    }

    private boolean isInsideTunnel(int x, int y, int z) {
        if (y < 0 || y >= kind.height()) {
            return false;
        }

        int limit = y == kind.height() - 1 ? 1 : 2;
        return x * x + z * z <= limit;
    }

    private boolean touchesTunnel(int x, int y, int z) {
        for (EnumFacing direction : EnumFacing.values()) {
            if (
                isInsideTunnel(
                    x + direction.getFrontOffsetX(),
                    y + direction.getFrontOffsetY(),
                    z + direction.getFrontOffsetZ()
                )
            ) {
                return true;
            }
        }

        return false;
    }

    public NBTTagCompound save() {
        NBTTagCompound tag = new NBTTagCompound();
        tag.setString("kind", kind.name());
        tag.setInteger("stage", stage);
        NBTTagList nodes = new NBTTagList();

        for (BlockPos node : path) {
            NBTTagCompound entry = new NBTTagCompound();
            entry.setTag("pos", NBTUtil.createPosTag(node));
            nodes.appendTag(entry);
        }

        tag.setTag("path", nodes);
        return tag;
    }

    public static @Nullable HiveSection load(NBTTagCompound tag) {
        String name = tag.getString("kind");
        ArrayList<BlockPos> path = new ArrayList<BlockPos>();
        NBTTagList nodes = tag.getTagList("path", Constants.NBT.TAG_COMPOUND);

        for (int i = 0; i < nodes.tagCount(); i++) {
            path.add(NBTUtil.getPosFromTag(nodes.getCompoundTagAt(i).getCompoundTag("pos")));
        }

        for (Kind kind : Kind.values()) {
            if (kind.name().equals(name) && !path.isEmpty()) {
                return new HiveSection(kind, path, Math.max(0, tag.getInteger("stage")));
            }
        }

        return null;
    }
}
