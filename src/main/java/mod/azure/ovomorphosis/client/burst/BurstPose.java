package mod.azure.ovomorphosis.client.burst;

import mod.azure.azurelib.util.math.Mth;
import net.minecraft.client.renderer.GlStateManager;
import net.minecraft.entity.Entity;
import net.minecraft.entity.EntityLivingBase;

import javax.annotation.Nullable;

import mod.azure.ovomorphosis.infection.BurstingHosts;

public final class BurstPose {

    private final float bodyYaw;

    private final float pitch;

    private final float roll;

    private final float shakeX;

    private final float shakeZ;

    private final float swell;

    public BurstPose(float bodyYaw, float pitch, float roll, float shakeX, float shakeZ, float swell) {
        this.bodyYaw = bodyYaw;
        this.pitch = pitch;
        this.roll = roll;
        this.shakeX = shakeX;
        this.shakeZ = shakeZ;
        this.swell = swell;
    }

    public float bodyYaw() {
        return bodyYaw;
    }

    public float pitch() {
        return pitch;
    }

    public float roll() {
        return roll;
    }

    public float shakeX() {
        return shakeX;
    }

    public float shakeZ() {
        return shakeZ;
    }

    public float swell() {
        return swell;
    }

    private static final float HUNCH_DEGREES = 14.0F;

    private static final float SPASM_DEGREES = 24.0F;

    private static final float CLIMAX_DEGREES = 38.0F;

    private static final float CLIMAX_TICKS = 6.0F;

    private static final float CLIMAX_SWELL = 0.16F;

    private static final float UPRIGHT_RATIO = 3.0F;

    private static final float MIN_LEAN = 0.35F;

    public static @Nullable BurstPose of(Entity entity, float partialTick) {
        if (!(entity instanceof EntityLivingBase)) {
            return null;
        }

        EntityLivingBase living = (EntityLivingBase) entity;

        float age = BurstingHosts.getBurstAge(living, partialTick);

        if (age < 0.0F) {
            return null;
        }

        float bodyYaw = Mth.rotLerp(partialTick, living.prevRenderYawOffset, living.renderYawOffset);
        float lean = living.isPlayerSleeping()
            ? 0.0F
            : Mth.clamp(living.height / (living.width * UPRIGHT_RATIO), MIN_LEAN, 1.0F);
        return at(age, bodyYaw, lean, living.width, living.getEntityId());
    }

    static BurstPose at(float age, float bodyYaw, float lean, float width, int seed) {
        float progress = Math.min(age / BurstingHosts.WIND_UP_TICKS, 1.0F);
        float intensity = 0.2F + 0.8F * progress * progress;
        float spasm = Math.max(0.0F, Mth.sin(age * (0.3F + 0.3F * progress)));
        spasm *= spasm;

        float climax = smooth((age - BurstingHosts.WIND_UP_TICKS + CLIMAX_TICKS) / CLIMAX_TICKS);
        float recoil = 1.0F - smooth((age - BurstingHosts.WIND_UP_TICKS) / BurstingHosts.RECOIL_TICKS);

        float hunch = HUNCH_DEGREES * smooth(progress * 3.0F);
        float pitch = Mth.lerp(climax, hunch - (hunch + SPASM_DEGREES * intensity) * spasm, -CLIMAX_DEGREES);
        float swell = Mth.lerp(climax, 0.07F * intensity * spasm, CLIMAX_SWELL);
        float tremor = intensity * recoil * smooth(age / 5.0F);

        return new BurstPose(
            bodyYaw,
            pitch * lean * recoil,
            Mth.sin(age * 1.9F + seed) * 4.0F * lean * tremor,
            Mth.sin(age * 2.7F + seed) * 0.05F * width * tremor,
            Mth.cos(age * 2.3F + seed) * 0.05F * width * tremor,
            swell * recoil
        );
    }

    public void apply() {
        GlStateManager.translate(shakeX, 0.0F, shakeZ);
        GlStateManager.rotate(-bodyYaw, 0.0F, 1.0F, 0.0F);
        GlStateManager.rotate(pitch, 1.0F, 0.0F, 0.0F);
        GlStateManager.rotate(roll, 0.0F, 0.0F, 1.0F);
        GlStateManager.scale(1.0F + swell, 1.0F - swell * 0.3F, 1.0F + swell);
        GlStateManager.rotate(bodyYaw, 0.0F, 1.0F, 0.0F);
    }

    private static float smooth(float value) {
        float clamped = Mth.clamp(value, 0.0F, 1.0F);
        return clamped * clamped * (3.0F - 2.0F * clamped);
    }
}
