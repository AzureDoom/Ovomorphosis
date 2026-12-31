package mod.azure.ovomorphosis.ai.crawl;

public abstract class SurfaceGrid {

    public static final byte OPEN = 0;

    public static final byte SOLID = 1;

    public static final byte HAZARD = 2;

    public static final byte FLUID = 3;

    public static final byte RAISED_FLOOR = 4;

    public static final byte DOORWAY = 5;

    public static final byte PANEL = 6;

    public abstract byte cell(int x, int y, int z);

    public abstract boolean isSupport(int x, int y, int z, int side);

    public abstract boolean isTallBarrier(int x, int y, int z);

    public abstract boolean canSlipUnder(int x, int y, int z);

    public abstract double floorHeight(int x, int y, int z);

    public abstract int panelSide(int x, int y, int z);

    public abstract double doorwayShiftX(int x, int y, int z);

    public abstract double doorwayShiftZ(int x, int y, int z);

    public final boolean isTight(int x, int y, int z) {
        byte cell = cell(x, y, z);
        return cell == DOORWAY || cell == PANEL;
    }

    public final boolean isBlockedLeaving(int x, int y, int z, int side) {
        switch (cell(x, y, z)) {
            case PANEL:
                return panelSide(x, y, z) == side;
            case RAISED_FLOOR:
                return side == SurfaceFace.DOWN;
            default:
                return isAcrossDoorway(x, y, z, side);
        }
    }

    public final boolean isBlockedEntering(int x, int y, int z, int side) {
        switch (cell(x, y, z)) {
            case PANEL:
                return panelSide(x, y, z) == SurfaceFace.opposite(side);
            case RAISED_FLOOR:
                return side == SurfaceFace.UP;
            default:
                return isAcrossDoorway(x, y, z, side);
        }
    }

    private boolean isAcrossDoorway(int x, int y, int z, int side) {
        if (cell(x, y, z) != DOORWAY) {
            return false;
        }

        return SurfaceFace.stepX(side) != 0 && doorwayShiftX(x, y, z) != 0.0D
            || SurfaceFace.stepZ(side) != 0 && doorwayShiftZ(x, y, z) != 0.0D;
    }

    public final boolean isPassable(int x, int y, int z) {
        byte cell = cell(x, y, z);
        return cell != SOLID && cell != HAZARD;
    }

    public final boolean canAttach(int x, int y, int z, int face) {
        byte cell = cell(x, y, z);

        if (cell == SOLID || cell == HAZARD) {
            return false;
        }

        if (cell == DOORWAY && face != SurfaceFace.DOWN) {
            return false;
        }

        if (cell == PANEL && face == panelSide(x, y, z)) {
            return true;
        }

        if (face == SurfaceFace.DOWN && (cell == FLUID || cell == RAISED_FLOOR)) {
            return true;
        }

        int supportX = x + SurfaceFace.stepX(face);
        int supportY = y + SurfaceFace.stepY(face);
        int supportZ = z + SurfaceFace.stepZ(face);

        return cell(supportX, supportY, supportZ) == SOLID
            && isSupport(supportX, supportY, supportZ, SurfaceFace.opposite(face));
    }

    public final boolean canStand(int x, int y, int z, int heightInCells) {
        for (int offset = 1; offset < heightInCells; offset++) {
            byte cell = cell(x, y + offset, z);

            if (cell != OPEN && cell != FLUID) {
                return false;
            }
        }

        return true;
    }

    public final boolean touchesHazard(int x, int y, int z) {
        for (int face = 0; face < SurfaceFace.COUNT; face++) {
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
