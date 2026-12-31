package mod.azure.ovomorphosis.client.facehugger;

import com.google.gson.JsonObject;
import net.minecraft.entity.Entity;
import net.minecraft.entity.EntityLivingBase;
import net.minecraft.network.PacketBuffer;
import net.minecraft.util.JsonUtils;
import net.minecraft.util.ResourceLocation;
import net.minecraft.util.math.Vec3d;

import java.io.File;
import java.util.Collections;
import java.util.HashMap;
import java.util.Map;
import java.util.Optional;
import javax.annotation.Nullable;

import mod.azure.ovomorphosis.util.EntityCompat;
import mod.azure.ovomorphosis.util.EntityIds;

public final class EntityHeadData {

    private final Vec3d size;

    private final Vec3d position;

    private final Vec3d pivot;

    private final OffsetExpression verticalOffset;

    private final OffsetExpression faceOffset;

    private final Optional<HeadWrap> wrap;

    public EntityHeadData(
        Vec3d size,
        Vec3d position,
        Vec3d pivot,
        OffsetExpression verticalOffset,
        OffsetExpression faceOffset,
        Optional<HeadWrap> wrap
    ) {
        this.size = size;
        this.position = position;
        this.pivot = pivot;
        this.verticalOffset = verticalOffset;
        this.faceOffset = faceOffset;
        this.wrap = wrap;
    }

    public Vec3d size() {
        return size;
    }

    public Vec3d position() {
        return position;
    }

    public Vec3d pivot() {
        return pivot;
    }

    public OffsetExpression verticalOffset() {
        return verticalOffset;
    }

    public OffsetExpression faceOffset() {
        return faceOffset;
    }

    public Optional<HeadWrap> wrap() {
        return wrap;
    }

    private static final double PIXEL = 1 / 16.0;

    public static final String DIRECTORY = "ovomorphosis_head_data";

    public static volatile Map<ResourceLocation, EntityHeadData> ENTITY_HEAD_DATA_BY_TYPE = Collections.emptyMap();

    public static volatile Map<ResourceLocation, EntityHeadData> BABY_HEAD_DATA_BY_TYPE = Collections.emptyMap();

    static EntityHeadData parse(JsonObject json) {
        return new EntityHeadData(
            HeadWrap.parseVec3(json, "size"),
            HeadWrap.parseVec3(json, "position"),
            HeadWrap.parseVec3(json, "pivot"),
            OffsetExpression.parse(JsonUtils.getString(json, "vertical_offset")),
            OffsetExpression.parse(JsonUtils.getString(json, "face_offset")),
            json.has("wrap") ? Optional.of(HeadWrap.parse(JsonUtils.getJsonObject(json, "wrap"))) : Optional.empty()
        ).scaleGeometry(PIXEL);
    }

    public static void replaceAll(
        Map<ResourceLocation, EntityHeadData> adults,
        Map<ResourceLocation, EntityHeadData> babies
    ) {
        ENTITY_HEAD_DATA_BY_TYPE = Collections.unmodifiableMap(new HashMap<>(adults));
        BABY_HEAD_DATA_BY_TYPE = Collections.unmodifiableMap(new HashMap<>(babies));
    }

    public static void loadAll(File configDirectory) {
        new HeadDataLoader(configDirectory).load();
    }

    @Nullable
    public static EntityHeadData get(ResourceLocation type) {
        return ENTITY_HEAD_DATA_BY_TYPE.get(type);
    }

    public static @Nullable EntityHeadData get(EntityLivingBase host) {
        if (!host.isChild()) {
            return get(EntityIds.of(host));
        }

        EntityHeadData baby = BABY_HEAD_DATA_BY_TYPE.get(EntityIds.of(host));

        if (baby != null) {
            return baby;
        }

        EntityHeadData adult = get(EntityIds.of(host));
        return adult == null ? null : adult.scaleGeometry(EntityCompat.getScale(host));
    }

    @Nullable
    public static OffsetResult resolve(ResourceLocation hostType, Entity parasite) {
        EntityHeadData data = get(hostType);
        return data == null ? null : data.resolveOffsets(parasite);
    }

    public OffsetResult resolveOffsets(Entity parasite) {
        OffsetExpression.OffsetContext ctx = new OffsetExpression.OffsetContext(
            size.x,
            size.y,
            size.z,
            pivot.x,
            pivot.y,
            pivot.z,
            parasite.height,
            parasite.width
        );
        return new OffsetResult(verticalOffset.evaluate(ctx), faceOffset.evaluate(ctx));
    }

    public void write(PacketBuffer buf) {
        writeVec3(buf, size);
        writeVec3(buf, position);
        writeVec3(buf, pivot);
        buf.writeString(verticalOffset.source());
        buf.writeString(faceOffset.source());
        buf.writeBoolean(wrap.isPresent());
        wrap.ifPresent(value -> value.write(buf));
    }

    public static EntityHeadData read(PacketBuffer buf) {
        return new EntityHeadData(
            readVec3(buf),
            readVec3(buf),
            readVec3(buf),
            OffsetExpression.parse(buf.readString(32767)),
            OffsetExpression.parse(buf.readString(32767)),
            buf.readBoolean() ? Optional.of(HeadWrap.read(buf)) : Optional.empty()
        );
    }

    static void writeVec3(PacketBuffer buf, Vec3d vec) {
        buf.writeDouble(vec.x);
        buf.writeDouble(vec.y);
        buf.writeDouble(vec.z);
    }

    static Vec3d readVec3(PacketBuffer buf) {
        return new Vec3d(buf.readDouble(), buf.readDouble(), buf.readDouble());
    }

    private EntityHeadData scaleGeometry(double factor) {
        return new EntityHeadData(
            size.scale(factor),
            position.scale(factor),
            pivot.scale(factor),
            verticalOffset,
            faceOffset,
            factor == PIXEL || factor == 16.0D ? wrap : wrap.map(shape -> shape.scale((float) factor))
        );
    }

    public static final class OffsetResult {

        private final double vertical;

        private final double face;

        public OffsetResult(double vertical, double face) {
            this.vertical = vertical;
            this.face = face;
        }

        public double vertical() {
            return vertical;
        }

        public double face() {
            return face;
        }
    }
}
