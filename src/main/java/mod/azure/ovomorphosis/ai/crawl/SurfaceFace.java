package mod.azure.ovomorphosis.ai.crawl;

public final class SurfaceFace {

    public static final int DOWN = 0;

    public static final int UP = 1;

    public static final int NORTH = 2;

    public static final int SOUTH = 3;

    public static final int WEST = 4;

    public static final int EAST = 5;

    public static final int COUNT = 6;

    private static final int[] STEP_X = { 0, 0, 0, 0, -1, 1 };

    private static final int[] STEP_Y = { -1, 1, 0, 0, 0, 0 };

    private static final int[] STEP_Z = { 0, 0, -1, 1, 0, 0 };

    private SurfaceFace() {}

    public static int stepX(int face) {
        return STEP_X[face];
    }

    public static int stepY(int face) {
        return STEP_Y[face];
    }

    public static int stepZ(int face) {
        return STEP_Z[face];
    }

    public static int opposite(int face) {
        return face ^ 1;
    }

    public static boolean isPerpendicular(int first, int second) {
        return first >> 1 != second >> 1;
    }
}
