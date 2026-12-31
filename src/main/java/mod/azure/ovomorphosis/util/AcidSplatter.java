package mod.azure.ovomorphosis.util;

import com.google.common.collect.ImmutableList;
import mod.azure.azurelib.util.math.Mth;
import net.minecraft.util.EnumFacing;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.RayTraceResult;
import net.minecraft.util.math.Vec3d;

import java.util.ArrayList;
import java.util.List;
import java.util.Random;
import javax.annotation.Nullable;

import mod.azure.ovomorphosis.entities.AcidEntity;

public final class AcidSplatter {

    @FunctionalInterface
    public interface QuadSink {

        void accept(float[] corners, EnumFacing face, int shade);
    }

    private static final class Stain {

        private final Vec3d center;

        private final EnumFacing face;

        private final float lift;

        private final int shade;

        private final float appearsAt;

        private final float dissolvesAt;

        private Stain(Vec3d center, EnumFacing face, float lift, int shade, float appearsAt, float dissolvesAt) {
            this.center = center;
            this.face = face;
            this.lift = lift;
            this.shade = shade;
            this.appearsAt = appearsAt;
            this.dissolvesAt = dissolvesAt;
        }

        public Vec3d center() {
            return center;
        }

        public EnumFacing face() {
            return face;
        }

        public float lift() {
            return lift;
        }

        public int shade() {
            return shade;
        }

        public float appearsAt() {
            return appearsAt;
        }

        public float dissolvesAt() {
            return dissolvesAt;
        }
    }

    private static final class Droplet {

        private final Vec3d from;

        private final Vec3d to;

        private final float flightTicks;

        private final float size;

        private Droplet(Vec3d from, Vec3d to, float flightTicks, float size) {
            this.from = from;
            this.to = to;
            this.flightTicks = flightTicks;
            this.size = size;
        }

        public Vec3d from() {
            return from;
        }

        public Vec3d to() {
            return to;
        }

        public float flightTicks() {
            return flightTicks;
        }

        public float size() {
            return size;
        }
    }

    public static final int SHADES = 4;

    private static final float PIXEL = 1.0F / 16.0F;

    private static final int POOL_REACH = 13;

    private static final int DROPLETS = 15;

    private static final double SPLASH_HEIGHT = 0.7D;

    private static final double SUPPORT_DEPTH = 1.15D;

    private static final int REFRESH_TICKS = 40;

    private static final int SETTLING_REFRESH_TICKS = 5;

    private static final float DISSOLVE_START = 280.0F;

    private static final float DISSOLVE_TICKS = 150.0F;

    private static final float BASE_LIFT = 0.004F;

    private static final float LIFT_STEP = 0.0007F;

    private final AcidEntity acid;

    private List<Stain> stains = ImmutableList.of();

    private List<Droplet> droplets = ImmutableList.of();

    private @Nullable Vec3d origin;

    private Vec3d builtAt = Vec3d.ZERO;

    private int landedAt;

    private int nextRefresh;

    public AcidSplatter(AcidEntity acid) {
        this.acid = acid;
    }

    public void tick() {
        Vec3d position = acid.getPositionVector();

        if (origin == null) {
            if (floorBelow(position.addVector(0.0D, 0.55D, 0.0D), SUPPORT_DEPTH) == null) {
                return;
            }

            origin = position;
            landedAt = acid.age;
        } else if (acid.age < nextRefresh) {
            return;
        }

        nextRefresh = acid.age + (position.equals(builtAt) ? REFRESH_TICKS : SETTLING_REFRESH_TICKS);
        builtAt = position;
        build(position);
    }

    private void build(Vec3d position) {
        Random random = new Random(acid.getUniqueID().getLeastSignificantBits());
        ArrayList<Stain> newStains = new ArrayList<Stain>();
        ArrayList<Droplet> newDroplets = new ArrayList<Droplet>();
        float lift = BASE_LIFT + random.nextInt(8) * LIFT_STEP;
        buildPool(newStains, random, position, lift);

        for (int i = 0; i < DROPLETS; i++) {
            buildDroplet(newStains, newDroplets, random, lift);
        }

        stains = newStains;
        droplets = newDroplets;
    }

    private void buildPool(List<Stain> out, Random random, Vec3d position, float lift) {
        double centerX = position.x + (random.nextDouble() - 0.5D) * 0.35D;
        double centerZ = position.z + (random.nextDouble() - 0.5D) * 0.35D;
        float[][] lobes = new float[4][3];

        for (int i = 0; i < lobes.length; i++) {
            float angle = random.nextFloat() * Mth.TWO_PI;
            float distance = i == 0 ? 0.0F : 2.5F + random.nextFloat() * 5.0F;
            lobes[i][0] = Mth.cos(angle) * distance;
            lobes[i][1] = Mth.sin(angle) * distance;
            lobes[i][2] = i == 0 ? 4.2F + random.nextFloat() * 1.6F : 1.6F + random.nextFloat() * 2.4F;
        }

        for (int x = -POOL_REACH; x <= POOL_REACH; x++) {
            for (int z = -POOL_REACH; z <= POOL_REACH; z++) {
                float edge = random.nextFloat();
                float tone = random.nextFloat();
                float durability = random.nextFloat();
                float depth = poolDepth(lobes, x, z);

                if (depth < -0.75F || depth < 1.0F && edge > 0.35F + depth * 0.45F) {
                    continue;
                }

                RayTraceResult hit = floorBelow(
                    new Vec3d(snap(centerX + x * PIXEL), position.y + 0.55D, snap(centerZ + z * PIXEL)),
                    1.6D
                );

                if (hit == null) {
                    continue;
                }

                float spread = Mth.sqrt(x * x + z * z);
                out.add(
                    new Stain(
                        hit.hitVec,
                        EnumFacing.UP,
                        lift,
                        shade(depth * 0.22F + tone),
                        spread * 0.7F,
                        Mth.clamp(0.15F + depth * 0.1F + durability * 0.55F, 0.05F, 1.0F)
                    )
                );
            }
        }
    }

    private static float poolDepth(float[][] lobes, int x, int z) {
        float depth = -POOL_REACH * 1.0F;

        for (float[] lobe : lobes) {
            float offsetX = x - lobe[0];
            float offsetZ = z - lobe[1];
            depth = Math.max(depth, lobe[2] - Mth.sqrt(offsetX * offsetX + offsetZ * offsetZ));
        }

        return depth;
    }

    private void buildDroplet(List<Stain> out, List<Droplet> flying, Random random, float lift) {
        float angle = random.nextFloat() * Mth.TWO_PI;
        double distance = 0.55D + random.nextDouble() * random.nextDouble() * 2.6D;
        double height = random.nextDouble() * 0.8D - 0.2D;
        int size = 1 + random.nextInt(2) + (random.nextFloat() < 0.3F ? 1 : 0);
        int pattern = random.nextInt();
        float tone = random.nextFloat();
        Vec3d from = origin.addVector(0.0D, SPLASH_HEIGHT, 0.0D);
        Vec3d reach = from.addVector(Mth.cos(angle) * distance, height, Mth.sin(angle) * distance);
        RayTraceResult hit = clip(from, reach);

        if (hit == null) {
            hit = floorBelow(reach, 3.0D);
        }

        if (hit == null) {
            return;
        }

        Vec3d target = hit.hitVec;
        float flightTicks = 2.0F + (float) from.distanceTo(target) * 2.4F;
        flying.add(new Droplet(from, target, flightTicks, PIXEL * (0.8F + size * 0.35F)));
        addSplat(out, hit, size, pattern, tone, flightTicks, lift);
    }

    private void addSplat(
        List<Stain> out,
        RayTraceResult hit,
        int size,
        int pattern,
        float tone,
        float appearsAt,
        float lift
    ) {
        EnumFacing face = hit.sideHit;
        Vec3d center = hit.hitVec;
        int bits = pattern;

        for (int u = 0; u < size; u++) {
            for (int w = 0; w < size; w++) {
                boolean corner = (u == 0 || u == size - 1) && (w == 0 || w == size - 1);
                bits = bits >>> 1 | bits << 31;

                if (size > 1 && corner && (bits & 1) == 0) {
                    continue;
                }

                addStain(out, center, face, (u - size / 2) * PIXEL, (w - size / 2) * PIXEL, tone, appearsAt, lift);
            }
        }

        if (face.getAxis().isHorizontal()) {
            int run = 1 + (pattern >>> 8 & 3) + size;

            for (int i = 1; i <= run; i++) {
                float drop = -(size / 2 + i) * PIXEL;
                addStain(out, center, face, 0.0D, drop, tone * 0.6F, appearsAt + 6.0F + i * 5.0F, lift);
            }
        }
    }

    private void addStain(
        List<Stain> out,
        Vec3d center,
        EnumFacing face,
        double u,
        double w,
        float tone,
        float appearsAt,
        float lift
    ) {
        Vec3d spot;
        switch (face.getAxis()) {
            case Y:
                spot = new Vec3d(snap(center.x + u), center.y, snap(center.z + w));
                break;
            case X:
                spot = new Vec3d(center.x, snap(center.y + w), snap(center.z + u));
                break;
            case Z:
                spot = new Vec3d(snap(center.x + u), snap(center.y + w), center.z);
                break;
            default:
                throw new IllegalStateException();
        }
        Vec3d normal = new Vec3d(face.getFrontOffsetX(), face.getFrontOffsetY(), face.getFrontOffsetZ());
        RayTraceResult hit = clip(spot.add(normal.scale(0.05D)), spot.subtract(normal.scale(0.05D)));

        if (hit != null && hit.sideHit == face) {
            float durability = 0.2F + Math.abs(AngleCompat.frac(tone * 7.31F + (float) (u * 5.0D - w * 3.0D))) * 0.6F;
            out.add(new Stain(spot, face, lift, shade(0.35F + tone * 0.8F), appearsAt, durability));
        }
    }

    private static int shade(float tone) {
        return Mth.clamp((int) (tone * 2.0F), 0, SHADES - 1);
    }

    private static double snap(double value) {
        return (Math.floor(value * 16.0D) + 0.5D) / 16.0D;
    }

    private @Nullable RayTraceResult floorBelow(Vec3d from, double depth) {
        RayTraceResult hit = clip(from, from.subtract(0.0D, depth, 0.0D));
        return hit == null || hit.sideHit != EnumFacing.UP ? null : hit;
    }

    private @Nullable RayTraceResult clip(Vec3d from, Vec3d to) {
        if (!acid.world.isBlockLoaded(new BlockPos(to))) {
            return null;
        }

        RayTraceResult hit = VecCompat.clip(acid.world, from, to);
        return hit == null || VecCompat.isInside(acid.world, hit, from) ? null : hit;
    }

    public void emit(Vec3d viewOrigin, float partialTick, QuadSink sink) {
        if (origin == null) {
            return;
        }

        float age = acid.age + partialTick - landedAt;
        float dissolved = (acid.age + partialTick - DISSOLVE_START) / DISSOLVE_TICKS;
        float[] corners = new float[12];

        for (Stain stain : stains) {
            if (age >= stain.appearsAt() && dissolved < stain.dissolvesAt()) {
                fillFace(corners, stain.center().subtract(viewOrigin), stain.face(), stain.lift(), PIXEL * 0.5F);
                sink.accept(corners, stain.face(), stain.shade());
            }
        }

        for (Droplet droplet : droplets) {
            if (age < droplet.flightTicks()) {
                emitDroplet(droplet, age / droplet.flightTicks(), viewOrigin, corners, sink);
            }
        }
    }

    private static void emitDroplet(
        Droplet droplet,
        float progress,
        Vec3d viewOrigin,
        float[] corners,
        QuadSink sink
    ) {
        double arc = 4.0D * progress * (1.0D - progress) * 0.35D;
        Vec3d center = VecCompat.lerp(droplet.from(), droplet.to(), progress)
            .addVector(0.0D, arc, 0.0D)
            .subtract(viewOrigin);
        float half = droplet.size() * 0.5F;

        for (EnumFacing face : EnumFacing.values()) {
            fillFace(corners, center, face, half, half);
            sink.accept(corners, face, face == EnumFacing.UP ? SHADES - 1 : 1 + (face.ordinal() & 1));
        }
    }

    private static void fillFace(float[] corners, Vec3d center, EnumFacing face, float lift, float half) {
        int normalX = face.getFrontOffsetX();
        int normalY = face.getFrontOffsetY();
        int normalZ = face.getFrontOffsetZ();
        int sign = normalX + normalY + normalZ;

        for (int i = 0; i < 4; i++) {
            float first = i == 0 || i == 3 ? -half : half;
            float second = (i < 2 ? -half : half) * sign;
            float offsetX = normalX != 0 ? 0.0F : normalY != 0 ? second : first;
            float offsetY = normalY != 0 ? 0.0F : normalZ != 0 ? second : first;
            float offsetZ = normalZ != 0 ? 0.0F : normalX != 0 ? second : first;
            corners[i * 3] = (float) center.x + normalX * lift + offsetX;
            corners[i * 3 + 1] = (float) center.y + normalY * lift + offsetY;
            corners[i * 3 + 2] = (float) center.z + normalZ * lift + offsetZ;
        }
    }
}
