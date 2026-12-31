package mod.azure.ovomorphosis.client.facehugger;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import com.google.gson.JsonSyntaxException;
import net.minecraft.network.PacketBuffer;
import net.minecraft.util.JsonUtils;
import net.minecraft.util.math.Vec3d;

public final class HeadWrap {

    private final float snoutWidth;

    private final float snoutDepth;

    private final float anchor;

    private final float pitch;

    private final boolean followPitch;

    private final Vec3d tiltPivot;

    public HeadWrap(
        float snoutWidth,
        float snoutDepth,
        float anchor,
        float pitch,
        boolean followPitch,
        Vec3d tiltPivot
    ) {
        this.snoutWidth = snoutWidth;
        this.snoutDepth = snoutDepth;
        this.anchor = anchor;
        this.pitch = pitch;
        this.followPitch = followPitch;
        this.tiltPivot = tiltPivot;
    }

    public float snoutWidth() {
        return snoutWidth;
    }

    public float snoutDepth() {
        return snoutDepth;
    }

    public float anchor() {
        return anchor;
    }

    public float pitch() {
        return pitch;
    }

    public boolean followPitch() {
        return followPitch;
    }

    public Vec3d tiltPivot() {
        return tiltPivot;
    }

    private static final float BODY_HEIGHT = 16.978F;

    private static final float BODY_CLEARANCE = 1.1F;

    static HeadWrap parse(JsonObject json) {
        return new HeadWrap(
            JsonUtils.getFloat(json, "snout_width", 0.0F),
            JsonUtils.getFloat(json, "snout_depth", 0.0F),
            JsonUtils.getFloat(json, "anchor"),
            JsonUtils.getFloat(json, "pitch", 0.0F),
            JsonUtils.getBoolean(json, "follow_pitch", true),
            json.has("tilt_pivot") ? parseVec3(json, "tilt_pivot") : Vec3d.ZERO
        );
    }

    static Vec3d parseVec3(JsonObject json, String key) {
        JsonArray values = JsonUtils.getJsonArray(json, key);
        if (values.size() != 3) {
            throw new JsonSyntaxException("Expected " + key + " to have 3 values, found " + values.size());
        }
        return new Vec3d(values.get(0).getAsDouble(), values.get(1).getAsDouble(), values.get(2).getAsDouble());
    }

    public HeadWrap scale(float factor) {
        return new HeadWrap(
            snoutWidth * factor,
            snoutDepth * factor,
            anchor * factor,
            pitch,
            followPitch,
            tiltPivot.scale(factor)
        );
    }

    public Placement place(EntityHeadData data) {
        Vec3d pivot = data.pivot().scale(16.0D);
        Vec3d position = data.position().scale(16.0D);
        Vec3d size = data.size().scale(16.0D);
        Vec3d tilt = pivot.add(tiltPivot);
        float minX = (float) (position.x - tilt.x);
        float minY = (float) (position.y - tilt.y);
        float front = (float) (tilt.z - position.z);
        float depth = snoutDepth + BODY_CLEARANCE;
        float offsetX = minX + (float) size.x * 0.5F;
        float offsetY = minY + anchor - BODY_HEIGHT;
        return new Placement(
            (float) tiltPivot.x,
            (float) tiltPivot.y,
            (float) -tiltPivot.z,
            offsetX,
            offsetY,
            front + depth,
            new HeadBox(
                (float) size.x * 0.5F,
                minY - offsetY,
                minY + (float) size.y - offsetY,
                -depth,
                (float) size.z,
                snoutWidth * 0.5F
            )
        );
    }

    public void write(PacketBuffer buf) {
        buf.writeFloat(snoutWidth);
        buf.writeFloat(snoutDepth);
        buf.writeFloat(anchor);
        buf.writeFloat(pitch);
        buf.writeBoolean(followPitch);
        EntityHeadData.writeVec3(buf, tiltPivot);
    }

    public static HeadWrap read(PacketBuffer buf) {
        return new HeadWrap(
            buf.readFloat(),
            buf.readFloat(),
            buf.readFloat(),
            buf.readFloat(),
            buf.readBoolean(),
            EntityHeadData.readVec3(buf)
        );
    }

    public static final class Placement {

        private final float tiltX;

        private final float tiltY;

        private final float tiltZ;

        private final float offsetX;

        private final float offsetY;

        private final float offsetZ;

        private final HeadBox box;

        public Placement(
            float tiltX,
            float tiltY,
            float tiltZ,
            float offsetX,
            float offsetY,
            float offsetZ,
            HeadBox box
        ) {
            this.tiltX = tiltX;
            this.tiltY = tiltY;
            this.tiltZ = tiltZ;
            this.offsetX = offsetX;
            this.offsetY = offsetY;
            this.offsetZ = offsetZ;
            this.box = box;
        }

        public float tiltX() {
            return tiltX;
        }

        public float tiltY() {
            return tiltY;
        }

        public float tiltZ() {
            return tiltZ;
        }

        public float offsetX() {
            return offsetX;
        }

        public float offsetY() {
            return offsetY;
        }

        public float offsetZ() {
            return offsetZ;
        }

        public HeadBox box() {
            return box;
        }
    }
}
