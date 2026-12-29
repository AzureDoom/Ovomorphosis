package mod.azure.ovomorphosis.util;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.util.Mth;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.List;

import mod.azure.ovomorphosis.entities.AcidEntity;

public final class AcidSplatter {

    @FunctionalInterface
    public interface QuadSink {

        void accept(float[] corners, Direction face, int shade);
    }

    private record Stain(
        Vec3 center,
        Direction face,
        float lift,
        int shade,
        float appearsAt,
        float dissolvesAt
    ) {}

    private record Droplet(
        Vec3 from,
        Vec3 to,
        float flightTicks,
        float size
    ) {}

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

    private List<Stain> stains = List.of();

    private List<Droplet> droplets = List.of();

    private @Nullable Vec3 origin;

    private Vec3 builtAt = Vec3.ZERO;

    private int landedAt;

    private int nextRefresh;

    public AcidSplatter(AcidEntity acid) {
        this.acid = acid;
    }

    public void tick() {
        var position = acid.position();

        if (origin == null) {
            if (floorBelow(position.add(0.0D, 0.55D, 0.0D), SUPPORT_DEPTH) == null) {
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

    private void build(Vec3 position) {
        var random = RandomSource.create(acid.getUUID().getLeastSignificantBits());
        var newStains = new ArrayList<Stain>();
        var newDroplets = new ArrayList<Droplet>();
        var lift = BASE_LIFT + random.nextInt(8) * LIFT_STEP;
        buildPool(newStains, random, position, lift);

        for (var i = 0; i < DROPLETS; i++) {
            buildDroplet(newStains, newDroplets, random, lift);
        }

        stains = newStains;
        droplets = newDroplets;
    }

    private void buildPool(List<Stain> out, RandomSource random, Vec3 position, float lift) {
        var centerX = position.x + (random.nextDouble() - 0.5D) * 0.35D;
        var centerZ = position.z + (random.nextDouble() - 0.5D) * 0.35D;
        var lobes = new float[4][3];

        for (var i = 0; i < lobes.length; i++) {
            var angle = random.nextFloat() * Mth.TWO_PI;
            var distance = i == 0 ? 0.0F : 2.5F + random.nextFloat() * 5.0F;
            lobes[i][0] = Mth.cos(angle) * distance;
            lobes[i][1] = Mth.sin(angle) * distance;
            lobes[i][2] = i == 0 ? 4.2F + random.nextFloat() * 1.6F : 1.6F + random.nextFloat() * 2.4F;
        }

        for (var x = -POOL_REACH; x <= POOL_REACH; x++) {
            for (var z = -POOL_REACH; z <= POOL_REACH; z++) {
                var edge = random.nextFloat();
                var tone = random.nextFloat();
                var durability = random.nextFloat();
                var depth = poolDepth(lobes, x, z);

                if (depth < -0.75F || depth < 1.0F && edge > 0.35F + depth * 0.45F) {
                    continue;
                }

                var hit = floorBelow(
                    new Vec3(snap(centerX + x * PIXEL), position.y + 0.55D, snap(centerZ + z * PIXEL)),
                    1.6D
                );

                if (hit == null) {
                    continue;
                }

                var spread = Mth.sqrt(x * x + z * z);
                out.add(
                    new Stain(
                        hit.getLocation(),
                        Direction.UP,
                        lift,
                        shade(depth * 0.22F + tone),
                        spread * 0.7F,
                        Math.clamp(0.15F + depth * 0.1F + durability * 0.55F, 0.05F, 1.0F)
                    )
                );
            }
        }
    }

    private static float poolDepth(float[][] lobes, int x, int z) {
        var depth = -POOL_REACH * 1.0F;

        for (var lobe : lobes) {
            var offsetX = x - lobe[0];
            var offsetZ = z - lobe[1];
            depth = Math.max(depth, lobe[2] - Mth.sqrt(offsetX * offsetX + offsetZ * offsetZ));
        }

        return depth;
    }

    private void buildDroplet(List<Stain> out, List<Droplet> flying, RandomSource random, float lift) {
        var angle = random.nextFloat() * Mth.TWO_PI;
        var distance = 0.55D + random.nextDouble() * random.nextDouble() * 2.6D;
        var height = random.nextDouble() * 0.8D - 0.2D;
        var size = 1 + random.nextInt(2) + (random.nextFloat() < 0.3F ? 1 : 0);
        var pattern = random.nextInt();
        var tone = random.nextFloat();
        var from = origin.add(0.0D, SPLASH_HEIGHT, 0.0D);
        var reach = from.add(Mth.cos(angle) * distance, height, Mth.sin(angle) * distance);
        var hit = clip(from, reach);

        if (hit == null) {
            hit = floorBelow(reach, 3.0D);
        }

        if (hit == null || hit.isInside()) {
            return;
        }

        var target = hit.getLocation();
        var flightTicks = 2.0F + (float) from.distanceTo(target) * 2.4F;
        flying.add(new Droplet(from, target, flightTicks, PIXEL * (0.8F + size * 0.35F)));
        addSplat(out, hit, size, pattern, tone, flightTicks, lift);
    }

    private void addSplat(
        List<Stain> out,
        BlockHitResult hit,
        int size,
        int pattern,
        float tone,
        float appearsAt,
        float lift
    ) {
        var face = hit.getDirection();
        var center = hit.getLocation();
        var bits = pattern;

        for (var u = 0; u < size; u++) {
            for (var w = 0; w < size; w++) {
                var corner = (u == 0 || u == size - 1) && (w == 0 || w == size - 1);
                bits = bits >>> 1 | bits << 31;

                if (size > 1 && corner && (bits & 1) == 0) {
                    continue;
                }

                addStain(out, center, face, (u - size / 2) * PIXEL, (w - size / 2) * PIXEL, tone, appearsAt, lift);
            }
        }

        if (face.getAxis().isHorizontal()) {
            var run = 1 + (pattern >>> 8 & 3) + size;

            for (var i = 1; i <= run; i++) {
                var drop = -(size / 2 + i) * PIXEL;
                addStain(out, center, face, 0.0D, drop, tone * 0.6F, appearsAt + 6.0F + i * 5.0F, lift);
            }
        }
    }

    private void addStain(
        List<Stain> out,
        Vec3 center,
        Direction face,
        double u,
        double w,
        float tone,
        float appearsAt,
        float lift
    ) {
        var spot = switch (face.getAxis()) {
            case Y -> new Vec3(snap(center.x + u), center.y, snap(center.z + w));
            case X -> new Vec3(center.x, snap(center.y + w), snap(center.z + u));
            case Z -> new Vec3(snap(center.x + u), snap(center.y + w), center.z);
        };
        var normal = new Vec3(face.getStepX(), face.getStepY(), face.getStepZ());
        var hit = clip(spot.add(normal.scale(0.05D)), spot.subtract(normal.scale(0.05D)));

        if (hit != null && !hit.isInside() && hit.getDirection() == face) {
            var durability = 0.2F + Math.abs(Mth.frac(tone * 7.31F + (float) (u * 5.0D - w * 3.0D))) * 0.6F;
            out.add(new Stain(spot, face, lift, shade(0.35F + tone * 0.8F), appearsAt, durability));
        }
    }

    private static int shade(float tone) {
        return Math.clamp((int) (tone * 2.0F), 0, SHADES - 1);
    }

    private static double snap(double value) {
        return (Math.floor(value * 16.0D) + 0.5D) / 16.0D;
    }

    private @Nullable BlockHitResult floorBelow(Vec3 from, double depth) {
        var hit = clip(from, from.subtract(0.0D, depth, 0.0D));
        return hit == null || hit.isInside() || hit.getDirection() != Direction.UP ? null : hit;
    }

    private @Nullable BlockHitResult clip(Vec3 from, Vec3 to) {
        if (!acid.level().hasChunkAt(BlockPos.containing(to))) {
            return null;
        }

        var hit = acid.level()
            .clip(new ClipContext(from, to, ClipContext.Block.COLLIDER, ClipContext.Fluid.NONE, acid));
        return hit.getType() == HitResult.Type.BLOCK ? hit : null;
    }

    public void emit(Vec3 viewOrigin, float partialTick, QuadSink sink) {
        if (origin == null) {
            return;
        }

        var age = acid.age + partialTick - landedAt;
        var dissolved = (acid.age + partialTick - DISSOLVE_START) / DISSOLVE_TICKS;
        var corners = new float[12];

        for (var stain : stains) {
            if (age >= stain.appearsAt() && dissolved < stain.dissolvesAt()) {
                fillFace(corners, stain.center().subtract(viewOrigin), stain.face(), stain.lift(), PIXEL * 0.5F);
                sink.accept(corners, stain.face(), stain.shade());
            }
        }

        for (var droplet : droplets) {
            if (age < droplet.flightTicks()) {
                emitDroplet(droplet, age / droplet.flightTicks(), viewOrigin, corners, sink);
            }
        }
    }

    private static void emitDroplet(
        Droplet droplet,
        float progress,
        Vec3 viewOrigin,
        float[] corners,
        QuadSink sink
    ) {
        var arc = 4.0D * progress * (1.0D - progress) * 0.35D;
        var center = droplet.from().lerp(droplet.to(), progress).add(0.0D, arc, 0.0D).subtract(viewOrigin);
        var half = droplet.size() * 0.5F;

        for (var face : Direction.values()) {
            fillFace(corners, center, face, half, half);
            sink.accept(corners, face, face == Direction.UP ? SHADES - 1 : 1 + (face.ordinal() & 1));
        }
    }

    private static void fillFace(float[] corners, Vec3 center, Direction face, float lift, float half) {
        var normalX = face.getStepX();
        var normalY = face.getStepY();
        var normalZ = face.getStepZ();
        var sign = normalX + normalY + normalZ;

        for (var i = 0; i < 4; i++) {
            var first = i == 0 || i == 3 ? -half : half;
            var second = (i < 2 ? -half : half) * sign;
            var offsetX = normalX != 0 ? 0.0F : normalY != 0 ? second : first;
            var offsetY = normalY != 0 ? 0.0F : normalZ != 0 ? second : first;
            var offsetZ = normalZ != 0 ? 0.0F : normalX != 0 ? second : first;
            corners[i * 3] = (float) center.x + normalX * lift + offsetX;
            corners[i * 3 + 1] = (float) center.y + normalY * lift + offsetY;
            corners[i * 3 + 2] = (float) center.z + normalZ * lift + offsetZ;
        }
    }
}
