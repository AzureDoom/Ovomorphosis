package mod.azure.ovomorphosis.ai.crawl;

import javax.annotation.Nullable;

public final class SurfaceLocator {

    private static final int[][] NEIGHBOURS = {
        { 0, 0 },
        { 1, 0 },
        { -1, 0 },
        { 0, 1 },
        { 0, -1 },
        { 1, 1 },
        { 1, -1 },
        { -1, 1 },
        { -1, -1 } };

    private SurfaceLocator() {}

    public static @Nullable SurfaceNode locate(
        SurfaceGrid grid,
        double x,
        double y,
        double z,
        double half,
        int preferredFace,
        boolean grounded
    ) {
        int cellX = (int) Math.floor(x);
        int cellY = (int) Math.floor(y);
        int cellZ = (int) Math.floor(z);

        if (grid.canAttach(cellX, cellY, cellZ, preferredFace)) {
            return start(cellX, cellY, cellZ, preferredFace);
        }

        if (grid.canAttach(cellX, cellY, cellZ, SurfaceFace.DOWN)) {
            return start(cellX, cellY, cellZ, SurfaceFace.DOWN);
        }

        if (grounded) {
            SurfaceNode footing = nearestFooting(grid, x, z, cellX, cellY, cellZ, half);

            if (footing != null) {
                return footing;
            }
        }

        for (int face = SurfaceFace.COUNT - 1; face > SurfaceFace.DOWN; face--) {
            if (grid.canAttach(cellX, cellY, cellZ, face)) {
                return start(cellX, cellY, cellZ, face);
            }
        }

        if (!grid.isPassable(cellX, cellY, cellZ)) {
            SurfaceNode footing = nearestFooting(grid, x, z, cellX, cellY, cellZ, half);
            return footing != null || !grounded ? footing : nearestOpening(grid, cellX, cellY, cellZ);
        }

        return grounded ? start(cellX, cellY, cellZ, SurfaceFace.DOWN) : null;
    }

    public static @Nullable SurfaceNode nearestCorner(SurfaceGrid grid, double x, double y, double z, double half) {
        int cellX = (int) Math.floor(x);
        int cellY = (int) Math.floor(y);
        int cellZ = (int) Math.floor(z);
        double reach = 0.5D - half;
        SurfaceNode best = null;
        double bestDistance = Double.MAX_VALUE;

        for (int side = 0; side < SurfaceFace.COUNT; side++) {
            int nextX = cellX + SurfaceFace.stepX(side);
            int nextY = cellY + SurfaceFace.stepY(side);
            int nextZ = cellZ + SurfaceFace.stepZ(side);

            for (int face = 0; face < SurfaceFace.COUNT; face++) {
                if (!SurfaceFace.isPerpendicular(side, face) || !grid.canAttach(nextX, nextY, nextZ, face)) {
                    continue;
                }

                double dx = nextX + 0.5D + SurfaceFace.stepX(face) * reach - x;
                double dy = nextY + 0.5D + SurfaceFace.stepY(face) * reach - y;
                double dz = nextZ + 0.5D + SurfaceFace.stepZ(face) * reach - z;
                double distance = dx * dx + dy * dy + dz * dz;

                if (distance < bestDistance) {
                    bestDistance = distance;
                    best = start(nextX, nextY, nextZ, face);
                }
            }
        }

        return best;
    }

    private static @Nullable SurfaceNode nearestFooting(
        SurfaceGrid grid,
        double x,
        double z,
        int cellX,
        int cellY,
        int cellZ,
        double half
    ) {
        SurfaceNode best = null;
        double bestDistance = Double.MAX_VALUE;

        for (int offsetY = 0; offsetY <= 1; offsetY++) {
            for (int[] neighbour : NEIGHBOURS) {
                int nextX = cellX + neighbour[0];
                int nextZ = cellZ + neighbour[1];

                if (!grid.canAttach(nextX, cellY + offsetY, nextZ, SurfaceFace.DOWN)) {
                    continue;
                }

                double dx = nextX + 0.5D - x;
                double dz = nextZ + 0.5D - z;

                if (Math.max(Math.abs(dx), Math.abs(dz)) > 0.5D + half + 0.1D) {
                    continue;
                }

                double distance = dx * dx + dz * dz + offsetY * 2.0D;

                if (distance < bestDistance) {
                    bestDistance = distance;
                    best = start(nextX, cellY + offsetY, nextZ, SurfaceFace.DOWN);
                }
            }
        }

        return best;
    }

    private static @Nullable SurfaceNode nearestOpening(SurfaceGrid grid, int cellX, int cellY, int cellZ) {
        for (int offsetY = 0; offsetY <= 1; offsetY++) {
            for (int[] neighbour : NEIGHBOURS) {
                int nextX = cellX + neighbour[0];
                int nextZ = cellZ + neighbour[1];

                if (grid.isPassable(nextX, cellY + offsetY, nextZ)) {
                    return start(nextX, cellY + offsetY, nextZ, SurfaceFace.DOWN);
                }
            }
        }

        return null;
    }

    private static SurfaceNode start(int x, int y, int z, int face) {
        return new SurfaceNode(x, y, z, face, SurfaceMove.START);
    }
}
