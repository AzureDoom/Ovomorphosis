package mod.azure.ovomorphosis.client.facehugger;

import com.mojang.serialization.Codec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import net.minecraft.Util;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.world.phys.Vec3;

import java.util.List;

public record HeadWrap(
    float snoutWidth,
    float snoutDepth,
    float anchor,
    float pitch,
    boolean followPitch,
    Vec3 tiltPivot
) {

    static final Codec<Vec3> VEC3_CODEC = Codec.DOUBLE.listOf()
        .comapFlatMap(
            list -> Util.fixedSize(list, 3).map(l -> new Vec3(l.get(0), l.get(1), l.get(2))),
            vec -> List.of(vec.x, vec.y, vec.z)
        );

    public static final Codec<HeadWrap> CODEC = RecordCodecBuilder.create(
        instance -> instance.group(
            Codec.FLOAT.optionalFieldOf("snout_width", 0.0F).forGetter(HeadWrap::snoutWidth),
            Codec.FLOAT.optionalFieldOf("snout_depth", 0.0F).forGetter(HeadWrap::snoutDepth),
            Codec.FLOAT.fieldOf("anchor").forGetter(HeadWrap::anchor),
            Codec.FLOAT.optionalFieldOf("pitch", 0.0F).forGetter(HeadWrap::pitch),
            Codec.BOOL.optionalFieldOf("follow_pitch", true).forGetter(HeadWrap::followPitch),
            VEC3_CODEC.optionalFieldOf("tilt_pivot", Vec3.ZERO).forGetter(HeadWrap::tiltPivot)
        ).apply(instance, HeadWrap::new)
    );

    private static final float BODY_HEIGHT = 16.978F;

    private static final float BODY_CLEARANCE = 1.1F;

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
        var pivot = data.pivot().scale(16.0D);
        var position = data.position().scale(16.0D);
        var size = data.size().scale(16.0D);
        var tilt = pivot.add(tiltPivot);
        var minX = (float) (position.x - tilt.x);
        var minY = (float) (position.y - tilt.y);
        var front = (float) (tilt.z - position.z);
        var depth = snoutDepth + BODY_CLEARANCE;
        var offsetX = minX + (float) size.x * 0.5F;
        var offsetY = minY + anchor - BODY_HEIGHT;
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

    public void write(FriendlyByteBuf buf) {
        buf.writeFloat(snoutWidth);
        buf.writeFloat(snoutDepth);
        buf.writeFloat(anchor);
        buf.writeFloat(pitch);
        buf.writeBoolean(followPitch);
        EntityHeadData.writeVec3(buf, tiltPivot);
    }

    public static HeadWrap read(FriendlyByteBuf buf) {
        return new HeadWrap(
            buf.readFloat(),
            buf.readFloat(),
            buf.readFloat(),
            buf.readFloat(),
            buf.readBoolean(),
            EntityHeadData.readVec3(buf)
        );
    }

    public record Placement(
        float tiltX,
        float tiltY,
        float tiltZ,
        float offsetX,
        float offsetY,
        float offsetZ,
        HeadBox box
    ) {}
}
