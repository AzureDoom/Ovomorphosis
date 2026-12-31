package mod.azure.ovomorphosis.client.burst;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.math.Axis;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import org.jetbrains.annotations.Nullable;

import mod.azure.ovomorphosis.infection.BurstingHost;

public record BurstPose(
    float bodyYaw,
    float pitch,
    float roll,
    float shakeX,
    float shakeZ,
    float swell
) {

    private static final float HUNCH_DEGREES = 14.0F;

    private static final float SPASM_DEGREES = 24.0F;

    private static final float CLIMAX_DEGREES = 38.0F;

    private static final float CLIMAX_TICKS = 6.0F;

    private static final float CLIMAX_SWELL = 0.16F;

    private static final float UPRIGHT_RATIO = 3.0F;

    private static final float MIN_LEAN = 0.35F;

    public static @Nullable BurstPose of(Entity entity, float partialTick) {
        if (!(entity instanceof LivingEntity living) || !(entity instanceof BurstingHost host)) {
            return null;
        }

        var age = host.ovomorphosis$getBurstAge(partialTick);

        if (age < 0.0F) {
            return null;
        }

        var bodyYaw = Mth.rotLerp(partialTick, living.yBodyRotO, living.yBodyRot);
        var lean = living.isSleeping()
            ? 0.0F
            : Mth.clamp(living.getBbHeight() / (living.getBbWidth() * UPRIGHT_RATIO), MIN_LEAN, 1.0F);
        return at(age, bodyYaw, lean, living.getBbWidth(), living.getId());
    }

    static BurstPose at(float age, float bodyYaw, float lean, float width, int seed) {
        var progress = Math.min(age / BurstingHost.WIND_UP_TICKS, 1.0F);
        var intensity = 0.2F + 0.8F * progress * progress;
        var spasm = Math.max(0.0F, Mth.sin(age * (0.3F + 0.3F * progress)));
        spasm *= spasm;

        var climax = smooth((age - BurstingHost.WIND_UP_TICKS + CLIMAX_TICKS) / CLIMAX_TICKS);
        var recoil = 1.0F - smooth((age - BurstingHost.WIND_UP_TICKS) / BurstingHost.RECOIL_TICKS);

        var hunch = HUNCH_DEGREES * smooth(progress * 3.0F);
        var pitch = Mth.lerp(climax, hunch - (hunch + SPASM_DEGREES * intensity) * spasm, -CLIMAX_DEGREES);
        var swell = Mth.lerp(climax, 0.07F * intensity * spasm, CLIMAX_SWELL);
        var tremor = intensity * recoil * smooth(age / 5.0F);

        return new BurstPose(
            bodyYaw,
            pitch * lean * recoil,
            Mth.sin(age * 1.9F + seed) * 4.0F * lean * tremor,
            Mth.sin(age * 2.7F + seed) * 0.05F * width * tremor,
            Mth.cos(age * 2.3F + seed) * 0.05F * width * tremor,
            swell * recoil
        );
    }

    public void apply(PoseStack poseStack) {
        poseStack.translate(shakeX, 0.0F, shakeZ);
        poseStack.mulPose(Axis.YP.rotationDegrees(-bodyYaw));
        poseStack.mulPose(Axis.XP.rotationDegrees(pitch));
        poseStack.mulPose(Axis.ZP.rotationDegrees(roll));
        poseStack.scale(1.0F + swell, 1.0F - swell * 0.3F, 1.0F + swell);
        poseStack.mulPose(Axis.YP.rotationDegrees(bodyYaw));
    }

    private static float smooth(float value) {
        var clamped = Mth.clamp(value, 0.0F, 1.0F);
        return clamped * clamped * (3.0F - 2.0F * clamped);
    }
}
