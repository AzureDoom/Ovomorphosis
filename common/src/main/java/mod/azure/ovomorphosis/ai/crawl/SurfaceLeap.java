package mod.azure.ovomorphosis.ai.crawl;

public record SurfaceLeap(
    double fromX,
    double fromY,
    double fromZ,
    double toX,
    double toY,
    double toZ
) {

    private static final double SPEED = 0.55D;

    private static final int MIN_TICKS = 5;

    private static final int MAX_TICKS = 14;

    private static final double ARC = 0.1D;

    private static final double SAMPLE_SPACING = 0.25D;

    private static final double CLEARANCE = 0.04D;

    public static SurfaceLeap between(
        int fromX,
        int fromY,
        int fromZ,
        int fromFace,
        int toX,
        int toY,
        int toZ,
        int toFace,
        double half
    ) {
        var reach = 0.5D - half;
        return new SurfaceLeap(
            fromX + 0.5D + SurfaceFace.stepX(fromFace) * reach,
            fromY + 0.5D + SurfaceFace.stepY(fromFace) * reach,
            fromZ + 0.5D + SurfaceFace.stepZ(fromFace) * reach,
            toX + 0.5D + SurfaceFace.stepX(toFace) * reach,
            toY + 0.5D + SurfaceFace.stepY(toFace) * reach,
            toZ + 0.5D + SurfaceFace.stepZ(toFace) * reach
        );
    }

    public double distance() {
        var x = toX - fromX;
        var y = toY - fromY;
        var z = toZ - fromZ;
        return Math.sqrt(x * x + y * y + z * z);
    }

    public int ticks() {
        return Math.max(MIN_TICKS, Math.min(MAX_TICKS, (int) Math.ceil(distance() / SPEED)));
    }

    public double x(double progress) {
        return fromX + (toX - fromX) * progress;
    }

    public double y(double progress) {
        var x = toX - fromX;
        var z = toZ - fromZ;
        return fromY + (toY - fromY) * progress + Math.sqrt(x * x + z * z) * ARC * 4.0D * progress * (1.0D - progress);
    }

    public double z(double progress) {
        return fromZ + (toZ - fromZ) * progress;
    }

    public boolean isClear(SurfaceGrid grid, double half) {
        var samples = (int) Math.ceil(distance() / SAMPLE_SPACING);

        for (var sample = 1; sample < samples; sample++) {
            var progress = sample / (double) samples;

            if (!isOpen(grid, x(progress), y(progress), z(progress), half + CLEARANCE)) {
                return false;
            }
        }

        return true;
    }

    private boolean isOpen(SurfaceGrid grid, double x, double y, double z, double reach) {
        for (var cellX = floor(x - reach); cellX <= floor(x + reach); cellX++) {
            for (var cellY = floor(y - reach); cellY <= floor(y + reach); cellY++) {
                for (var cellZ = floor(z - reach); cellZ <= floor(z + reach); cellZ++) {
                    if (grid.cell(cellX, cellY, cellZ) != SurfaceGrid.OPEN) {
                        return false;
                    }
                }
            }
        }

        return true;
    }

    private static int floor(double value) {
        return (int) Math.floor(value);
    }
}
