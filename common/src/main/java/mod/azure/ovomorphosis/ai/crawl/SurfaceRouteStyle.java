package mod.azure.ovomorphosis.ai.crawl;

public record SurfaceRouteStyle(
    float floorCost,
    float wallCost,
    float ceilingCost,
    float dropCost
) {

    public static final SurfaceRouteStyle DIRECT = new SurfaceRouteStyle(1.0F, 1.0F, 1.05F, 3.0F);

    public static final SurfaceRouteStyle FLOOR = new SurfaceRouteStyle(0.85F, 1.1F, 1.2F, 16.0F);

    public static final SurfaceRouteStyle WALL = new SurfaceRouteStyle(1.35F, 0.7F, 1.0F, 16.0F);

    public static final SurfaceRouteStyle CEILING = new SurfaceRouteStyle(1.45F, 0.9F, 0.65F, 16.0F);

    public static final SurfaceRouteStyle CARRYING = new SurfaceRouteStyle(1.0F, 4.0F, 8.0F, 3.0F);

    public float costOf(int face) {
        return switch (face) {
            case SurfaceFace.DOWN -> floorCost;
            case SurfaceFace.UP -> ceilingCost;
            default -> wallCost;
        };
    }

    public float cheapest() {
        return Math.min(floorCost, Math.min(wallCost, ceilingCost));
    }
}
