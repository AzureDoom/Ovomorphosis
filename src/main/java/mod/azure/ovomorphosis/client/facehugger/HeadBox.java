package mod.azure.ovomorphosis.client.facehugger;

public final class HeadBox {

    private final float halfWidth;

    private final float bottom;

    private final float top;

    private final float face;

    private final float depth;

    private final float snoutHalf;

    public HeadBox(float halfWidth, float bottom, float top, float face, float depth, float snoutHalf) {
        this.halfWidth = halfWidth;
        this.bottom = bottom;
        this.top = top;
        this.face = face;
        this.depth = depth;
        this.snoutHalf = snoutHalf;
    }

    public float halfWidth() {
        return halfWidth;
    }

    public float bottom() {
        return bottom;
    }

    public float top() {
        return top;
    }

    public float face() {
        return face;
    }

    public float depth() {
        return depth;
    }

    public float snoutHalf() {
        return snoutHalf;
    }

    private static final float LEG_GAP = 0.8F;

    private static final float TAIL_GAP = 1.7F;

    private static final float MAX_TAIL_DEPTH = 8.0F;

    private static final float CHIN_REACH = 2.0F;

    public void legPath(HeadPath path, float x, float y, float z, float directionX, float directionY) {
        float length = (float) Math.sqrt(directionX * directionX + directionY * directionY);
        float stepX = length < 1.0E-4F ? 1.0F : directionX / length;
        float stepY = length < 1.0E-4F ? 0.0F : directionY / length;
        float edge = Math.min(
            distanceToEdge(x, stepX, -halfWidth - LEG_GAP, halfWidth + LEG_GAP),
            distanceToEdge(y, stepY, bottom - LEG_GAP, top + LEG_GAP)
        );
        float height = z - face;
        path.begin(x, y, z);

        if (height > LEG_GAP * 2.0F) {
            float lift = Math.max(0.0F, snoutHalf + LEG_GAP - Math.abs(x));
            path.add(x + stepX * lift, y + stepY * lift, z);
            float landing = lift + height * 0.5F;

            if (landing < edge) {
                path.add(x + stepX * landing, y + stepY * landing, face + LEG_GAP);
            }

            edge = Math.max(edge, lift);
        }

        float edgeX = x + stepX * edge;
        float edgeY = y + stepY * edge;
        path.add(edgeX, edgeY, face + LEG_GAP);
        path.add(edgeX, edgeY, face - 64.0F);
    }

    public void tailPath(HeadPath path, float x, float y, float z) {
        float side = halfWidth + TAIL_GAP;
        float over = top + TAIL_GAP;
        float under = bottom - TAIL_GAP;
        float reach = Math.min(depth, MAX_TAIL_DEPTH);
        path.begin(x, y, z);

        if (y > bottom + CHIN_REACH) {
            float front = Math.max(z, face + TAIL_GAP);
            path.add(side, y - 1.0F, front);
            path.add(side, y, face - reach * 0.4F);
        } else {
            path.add(x, Math.min(y, under), Math.max(z, face + LEG_GAP));
            path.add(side * 0.4F, under, face - reach * 0.25F);
            path.add(side, under, face - reach * 0.45F);
        }

        path.add(side, over, face - reach * 0.75F);
        path.add(-side, over, face - reach * 0.85F);
        path.add(-side, under, face - reach * 0.7F);
        path.add(-side, under - 64.0F, face - reach * 0.7F);
    }

    private static float distanceToEdge(float start, float step, float min, float max) {
        if (Math.abs(step) < 1.0E-4F) {
            return Float.MAX_VALUE;
        }

        return Math.max(0.0F, ((step > 0.0F ? max : min) - start) / step);
    }
}
