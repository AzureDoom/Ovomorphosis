package mod.azure.ovomorphosis.ai.crawl;

public record SurfaceNode(
    int x,
    int y,
    int z,
    int face,
    SurfaceMove move
) {

    public double centerX() {
        return x + 0.5D;
    }

    public double centerY() {
        return y + 0.5D;
    }

    public double centerZ() {
        return z + 0.5D;
    }

    public boolean isSamePlace(SurfaceNode other) {
        return x == other.x && y == other.y && z == other.z && face == other.face;
    }
}
