package mod.azure.ovomorphosis.client.facehugger;

import org.joml.Vector3f;

public final class HeadPath {

    private static final int MAX_POINTS = 9;

    private final float[] points = new float[MAX_POINTS * 3];

    private int count;

    private int segment;

    private float progress;

    public void begin(float x, float y, float z) {
        count = 0;
        segment = 0;
        progress = 0.0F;
        add(x, y, z);
    }

    public void add(float x, float y, float z) {
        points[count * 3] = x;
        points[count * 3 + 1] = y;
        points[count * 3 + 2] = z;
        count++;
    }

    public Vector3f advance(Vector3f from, float length, Vector3f dest) {
        var fromX = from.x;
        var fromY = from.y;
        var fromZ = from.z;

        for (; segment < count - 1; segment++, progress = 0.0F) {
            var start = segment * 3;
            var stepX = points[start + 3] - points[start];
            var stepY = points[start + 4] - points[start + 1];
            var stepZ = points[start + 5] - points[start + 2];
            var awayX = points[start] - fromX;
            var awayY = points[start + 1] - fromY;
            var awayZ = points[start + 2] - fromZ;
            var a = stepX * stepX + stepY * stepY + stepZ * stepZ;

            if (a < 1.0E-6F) {
                continue;
            }

            var b = awayX * stepX + awayY * stepY + awayZ * stepZ;
            var c = awayX * awayX + awayY * awayY + awayZ * awayZ - length * length;
            var root = b * b - a * c;

            if (root < 0.0F) {
                continue;
            }

            var exit = (-b + (float) Math.sqrt(root)) / a;

            if (exit >= progress && exit <= 1.0F) {
                progress = exit;
                return dest.set(
                    points[start] + stepX * exit,
                    points[start + 1] + stepY * exit,
                    points[start + 2] + stepZ * exit
                );
            }
        }

        return dest.set(fromX, fromY, fromZ - length);
    }
}
