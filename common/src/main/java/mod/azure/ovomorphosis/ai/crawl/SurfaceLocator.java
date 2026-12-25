package mod.azure.ovomorphosis.ai.crawl;

import org.jetbrains.annotations.Nullable;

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
        var cellX = (int) Math.floor(x);
        var cellY = (int) Math.floor(y);
        var cellZ = (int) Math.floor(z);

        if (grid.canAttach(cellX, cellY, cellZ, preferredFace)) {
            return start(cellX, cellY, cellZ, preferredFace);
        }

        if (grid.canAttach(cellX, cellY, cellZ, SurfaceFace.DOWN)) {
            return start(cellX, cellY, cellZ, SurfaceFace.DOWN);
        }

        if (grounded) {
            var footing = nearestFooting(grid, x, z, cellX, cellY, cellZ, half);

            if (footing != null) {
                return footing;
            }
        }

        for (var face = SurfaceFace.COUNT - 1; face > SurfaceFace.DOWN; face--) {
            if (grid.canAttach(cellX, cellY, cellZ, face)) {
                return start(cellX, cellY, cellZ, face);
            }
        }

        if (!grid.isPassable(cellX, cellY, cellZ)) {
            var footing = nearestFooting(grid, x, z, cellX, cellY, cellZ, half);
            return footing != null || !grounded ? footing : nearestOpening(grid, cellX, cellY, cellZ);
        }

        return grounded ? start(cellX, cellY, cellZ, SurfaceFace.DOWN) : null;
    }

    public static @Nullable SurfaceNode nearestCorner(SurfaceGrid grid, double x, double y, double z, double half) {
        var cellX = (int) Math.floor(x);
        var cellY = (int) Math.floor(y);
        var cellZ = (int) Math.floor(z);
        var reach = 0.5D - half;
        SurfaceNode best = null;
        var bestDistance = Double.MAX_VALUE;

        for (var side = 0; side < SurfaceFace.COUNT; side++) {
            var nextX = cellX + SurfaceFace.stepX(side);
            var nextY = cellY + SurfaceFace.stepY(side);
            var nextZ = cellZ + SurfaceFace.stepZ(side);

            for (var face = 0; face < SurfaceFace.COUNT; face++) {
                if (!SurfaceFace.isPerpendicular(side, face) || !grid.canAttach(nextX, nextY, nextZ, face)) {
                    continue;
                }

                var dx = nextX + 0.5D + SurfaceFace.stepX(face) * reach - x;
                var dy = nextY + 0.5D + SurfaceFace.stepY(face) * reach - y;
                var dz = nextZ + 0.5D + SurfaceFace.stepZ(face) * reach - z;
                var distance = dx * dx + dy * dy + dz * dz;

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
        var bestDistance = Double.MAX_VALUE;

        for (var offsetY = 0; offsetY <= 1; offsetY++) {
            for (var neighbour : NEIGHBOURS) {
                var nextX = cellX + neighbour[0];
                var nextZ = cellZ + neighbour[1];

                if (!grid.canAttach(nextX, cellY + offsetY, nextZ, SurfaceFace.DOWN)) {
                    continue;
                }

                var dx = nextX + 0.5D - x;
                var dz = nextZ + 0.5D - z;

                if (Math.max(Math.abs(dx), Math.abs(dz)) > 0.5D + half + 0.1D) {
                    continue;
                }

                var distance = dx * dx + dz * dz + offsetY * 2.0D;

                if (distance < bestDistance) {
                    bestDistance = distance;
                    best = start(nextX, cellY + offsetY, nextZ, SurfaceFace.DOWN);
                }
            }
        }

        return best;
    }

    private static @Nullable SurfaceNode nearestOpening(SurfaceGrid grid, int cellX, int cellY, int cellZ) {
        for (var offsetY = 0; offsetY <= 1; offsetY++) {
            for (var neighbour : NEIGHBOURS) {
                var nextX = cellX + neighbour[0];
                var nextZ = cellZ + neighbour[1];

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
