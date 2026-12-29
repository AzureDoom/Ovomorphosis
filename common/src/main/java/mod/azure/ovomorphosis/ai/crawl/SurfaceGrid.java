package mod.azure.ovomorphosis.ai.crawl;

public abstract class SurfaceGrid {

    public static final byte OPEN = 0;

    public static final byte SOLID = 1;

    public static final byte HAZARD = 2;

    public static final byte FLUID = 3;

    public static final byte RAISED_FLOOR = 4;

    public static final byte DOORWAY = 5;

    public abstract byte cell(int x, int y, int z);

    public abstract boolean isSupport(int x, int y, int z, int side);

    public abstract boolean isTallBarrier(int x, int y, int z);

    public abstract double doorwayShiftX(int x, int y, int z);

    public abstract double doorwayShiftZ(int x, int y, int z);

    public final boolean isDoorway(int x, int y, int z) {
        return cell(x, y, z) == DOORWAY;
    }

    public final boolean isAcrossDoorway(int x, int y, int z, int side) {
        if (!isDoorway(x, y, z)) {
            return false;
        }

        return SurfaceFace.stepX(side) != 0 && doorwayShiftX(x, y, z) != 0.0D
            || SurfaceFace.stepZ(side) != 0 && doorwayShiftZ(x, y, z) != 0.0D;
    }

    public final boolean isPassable(int x, int y, int z) {
        var cell = cell(x, y, z);
        return cell != SOLID && cell != HAZARD;
    }

    public final boolean canAttach(int x, int y, int z, int face) {
        var cell = cell(x, y, z);

        if (cell == SOLID || cell == HAZARD) {
            return false;
        }

        if (cell == DOORWAY && face != SurfaceFace.DOWN) {
            return false;
        }

        if (face == SurfaceFace.DOWN && (cell == FLUID || cell == RAISED_FLOOR)) {
            return true;
        }

        var supportX = x + SurfaceFace.stepX(face);
        var supportY = y + SurfaceFace.stepY(face);
        var supportZ = z + SurfaceFace.stepZ(face);

        return cell(supportX, supportY, supportZ) == SOLID
            && isSupport(supportX, supportY, supportZ, SurfaceFace.opposite(face));
    }

    public final boolean canStand(int x, int y, int z, int heightInCells) {
        for (var offset = 1; offset < heightInCells; offset++) {
            if (!isPassable(x, y + offset, z)) {
                return false;
            }
        }

        return true;
    }

    public final boolean touchesHazard(int x, int y, int z) {
        for (var face = 0; face < SurfaceFace.COUNT; face++) {
            if (
                cell(
                    x + SurfaceFace.stepX(face),
                    y + SurfaceFace.stepY(face),
                    z + SurfaceFace.stepZ(face)
                ) == HAZARD
            ) {
                return true;
            }
        }

        return false;
    }
}
