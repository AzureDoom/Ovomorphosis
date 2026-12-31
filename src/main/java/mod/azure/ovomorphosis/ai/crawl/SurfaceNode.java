package mod.azure.ovomorphosis.ai.crawl;

import java.util.Objects;

public final class SurfaceNode {

    private final int x;

    private final int y;

    private final int z;

    private final int face;

    private final SurfaceMove move;

    public SurfaceNode(int x, int y, int z, int face, SurfaceMove move) {
        this.x = x;
        this.y = y;
        this.z = z;
        this.face = face;
        this.move = move;
    }

    public int x() {
        return x;
    }

    public int y() {
        return y;
    }

    public int z() {
        return z;
    }

    public int face() {
        return face;
    }

    public SurfaceMove move() {
        return move;
    }

    @Override
    public boolean equals(Object other) {
        if (this == other) {
            return true;
        }
        if (!(other instanceof SurfaceNode)) {
            return false;
        }
        SurfaceNode that = (SurfaceNode) other;
        return x == that.x
            && y == that.y
            && z == that.z
            && face == that.face
            && Objects.equals(move, that.move);
    }

    @Override
    public int hashCode() {
        return Objects.hash(x, y, z, face, move);
    }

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
