package mod.azure.ovomorphosis.client.facehugger;

import mod.azure.azurelib.animation.pose.AzVectors;
import mod.azure.azurelib.util.math.Vector3f;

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
        float fromX = from.x;
        float fromY = from.y;
        float fromZ = from.z;

        for (; segment < count - 1; segment++, progress = 0.0F) {
            int start = segment * 3;
            float stepX = points[start + 3] - points[start];
            float stepY = points[start + 4] - points[start + 1];
            float stepZ = points[start + 5] - points[start + 2];
            float awayX = points[start] - fromX;
            float awayY = points[start + 1] - fromY;
            float awayZ = points[start + 2] - fromZ;
            float a = stepX * stepX + stepY * stepY + stepZ * stepZ;

            if (a < 1.0E-6F) {
                continue;
            }

            float b = awayX * stepX + awayY * stepY + awayZ * stepZ;
            float c = awayX * awayX + awayY * awayY + awayZ * awayZ - length * length;
            float root = b * b - a * c;

            if (root < 0.0F) {
                continue;
            }

            float exit = (-b + (float) Math.sqrt(root)) / a;

            if (exit >= progress && exit <= 1.0F) {
                progress = exit;
                return AzVectors.set(
                    dest,
                    points[start] + stepX * exit,
                    points[start + 1] + stepY * exit,
                    points[start + 2] + stepZ * exit
                );
            }
        }

        return AzVectors.set(dest, fromX, fromY, fromZ - length);
    }
}
