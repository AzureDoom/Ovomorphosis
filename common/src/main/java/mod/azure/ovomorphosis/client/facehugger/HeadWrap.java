package mod.azure.ovomorphosis.client.facehugger;

import com.mojang.serialization.Codec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import io.netty.buffer.ByteBuf;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.world.phys.Vec3;

public record HeadWrap(
    float snoutWidth,
    float snoutDepth,
    float anchor,
    float pitch,
    boolean followPitch,
    Vec3 tiltPivot
) {

    static final StreamCodec<ByteBuf, Vec3> VEC3_STREAM_CODEC = StreamCodec.composite(
        ByteBufCodecs.DOUBLE,
        Vec3::x,
        ByteBufCodecs.DOUBLE,
        Vec3::y,
        ByteBufCodecs.DOUBLE,
        Vec3::z,
        Vec3::new
    );

    public static final Codec<HeadWrap> CODEC = RecordCodecBuilder.create(
        instance -> instance.group(
            Codec.FLOAT.optionalFieldOf("snout_width", 0.0F).forGetter(HeadWrap::snoutWidth),
            Codec.FLOAT.optionalFieldOf("snout_depth", 0.0F).forGetter(HeadWrap::snoutDepth),
            Codec.FLOAT.fieldOf("anchor").forGetter(HeadWrap::anchor),
            Codec.FLOAT.optionalFieldOf("pitch", 0.0F).forGetter(HeadWrap::pitch),
            Codec.BOOL.optionalFieldOf("follow_pitch", true).forGetter(HeadWrap::followPitch),
            Vec3.CODEC.optionalFieldOf("tilt_pivot", Vec3.ZERO).forGetter(HeadWrap::tiltPivot)
        ).apply(instance, HeadWrap::new)
    );

    public static final StreamCodec<ByteBuf, HeadWrap> STREAM_CODEC = StreamCodec.composite(
        ByteBufCodecs.FLOAT,
        HeadWrap::snoutWidth,
        ByteBufCodecs.FLOAT,
        HeadWrap::snoutDepth,
        ByteBufCodecs.FLOAT,
        HeadWrap::anchor,
        ByteBufCodecs.FLOAT,
        HeadWrap::pitch,
        ByteBufCodecs.BOOL,
        HeadWrap::followPitch,
        VEC3_STREAM_CODEC,
        HeadWrap::tiltPivot,
        HeadWrap::new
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
