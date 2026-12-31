package mod.azure.ovomorphosis.ai.crawl;

public final class SurfaceLeap {

    private final double fromX;

    private final double fromY;

    private final double fromZ;

    private final double toX;

    private final double toY;

    private final double toZ;

    public SurfaceLeap(double fromX, double fromY, double fromZ, double toX, double toY, double toZ) {
        this.fromX = fromX;
        this.fromY = fromY;
        this.fromZ = fromZ;
        this.toX = toX;
        this.toY = toY;
        this.toZ = toZ;
    }

    public double fromX() {
        return fromX;
    }

    public double fromY() {
        return fromY;
    }

    public double fromZ() {
        return fromZ;
    }

    public double toX() {
        return toX;
    }

    public double toY() {
        return toY;
    }

    public double toZ() {
        return toZ;
    }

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
        double reach = 0.5D - half;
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
        double x = toX - fromX;
        double y = toY - fromY;
        double z = toZ - fromZ;
        return Math.sqrt(x * x + y * y + z * z);
    }

    public int ticks() {
        return Math.max(MIN_TICKS, Math.min(MAX_TICKS, (int) Math.ceil(distance() / SPEED)));
    }

    public double x(double progress) {
        return fromX + (toX - fromX) * progress;
    }

    public double y(double progress) {
        double x = toX - fromX;
        double z = toZ - fromZ;
        return fromY + (toY - fromY) * progress + Math.sqrt(x * x + z * z) * ARC * 4.0D * progress * (1.0D - progress);
    }

    public double z(double progress) {
        return fromZ + (toZ - fromZ) * progress;
    }

    public boolean isClear(SurfaceGrid grid, double half) {
        int samples = (int) Math.ceil(distance() / SAMPLE_SPACING);

        for (int sample = 1; sample < samples; sample++) {
            double progress = sample / (double) samples;

            if (!isOpen(grid, x(progress), y(progress), z(progress), half + CLEARANCE)) {
                return false;
            }
        }

        return true;
    }

    private boolean isOpen(SurfaceGrid grid, double x, double y, double z, double reach) {
        for (int cellX = floor(x - reach); cellX <= floor(x + reach); cellX++) {
            for (int cellY = floor(y - reach); cellY <= floor(y + reach); cellY++) {
                for (int cellZ = floor(z - reach); cellZ <= floor(z + reach); cellZ++) {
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
