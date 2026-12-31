package mod.azure.ovomorphosis.mixins;

import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.Vec3;
import org.jetbrains.annotations.NotNull;
import org.jspecify.annotations.NonNull;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

import mod.azure.ovomorphosis.ai.util.TargetingUtils;
import mod.azure.ovomorphosis.client.facehugger.EntityHeadData;
import mod.azure.ovomorphosis.entities.AbstractAlienEntity;
import mod.azure.ovomorphosis.entities.facehugger.FacehuggerEntity;
import mod.azure.ovomorphosis.infection.BurstingHost;
import mod.azure.ovomorphosis.infection.EggmorphTracker;
import mod.azure.ovomorphosis.infection.InfectionManager;

/**
 * @author Boston Vanseghi/AzureDoom
 */
@Mixin(LivingEntity.class)
public abstract class LivingEntityMixin extends Entity implements BurstingHost {

    @Unique
    private boolean ovomorphosis$bursting;

    @Unique
    private int ovomorphosis$burstStart;

    protected LivingEntityMixin(EntityType<?> type, Level world) {
        super(type, world);
    }

    @Shadow
    public abstract boolean hurtServer(@NonNull ServerLevel level, @NotNull DamageSource source, float damage);

    @Inject(method = "die", at = @At("TAIL"))
    public void ovomorphosis$onDie(DamageSource source, CallbackInfo ci) {
        InfectionManager.clearInfection(TargetingUtils.self(this));
    }

    @Inject(method = { "hurtServer" }, at = { @At("HEAD") }, cancellable = true)
    public void ovomorphosis$hurt(
        @NonNull ServerLevel level,
        DamageSource source,
        float damage,
        CallbackInfoReturnable<Boolean> callbackInfo
    ) {
        if (
            this.getVehicle() != null && this.getVehicle() instanceof AbstractAlienEntity && (source == damageSources()
                .drown() || source == damageSources().inWall())
        )
            callbackInfo.setReturnValue(false);
        if (damage < 2) {
            return;
        }

        var facehugger = this.getPassengers()
            .stream()
            .filter(FacehuggerEntity.class::isInstance)
            .map(FacehuggerEntity.class::cast)
            .findFirst()
            .orElse(null);

        if (facehugger != null) {
            facehugger.hurtServer(level, source, damage / 2);
            facehugger.addEffect(
                new MobEffectInstance(
                    MobEffects.NAUSEA,
                    40,
                    60,
                    false,
                    false
                )
            );
            facehugger.addEffect(new MobEffectInstance(MobEffects.SLOWNESS, 60, 10, false, false));
            // facehugger.animationDispatcher.sendStunned();
            facehugger.unRide();
        }
    }

    @Inject(method = { "tick" }, at = { @At("HEAD") })
    void ovomorphosis$tick(CallbackInfo callbackInfo) {
        if (!this.level().isClientSide()) {
            if (this.getPassengers().stream().anyMatch(AbstractAlienEntity.class::isInstance)) {
                this.setAirSupply(this.getMaxAirSupply());
            }
        }
    }

    @Override
    public void ovomorphosis$setBursting(boolean bursting) {
        ovomorphosis$bursting = bursting;
        ovomorphosis$burstStart = this.tickCount;
    }

    @Override
    public float ovomorphosis$getBurstAge(float partialTick) {
        var age = this.tickCount - ovomorphosis$burstStart + partialTick;
        return ovomorphosis$bursting && age < WIND_UP_TICKS + RECOIL_TICKS ? age : -1.0F;
    }

    @Inject(method = "handleEntityEvent", at = @At("HEAD"), cancellable = true)
    private void ovomorphosis$handleBurstEvent(byte id, CallbackInfo ci) {
        if (id == START_EVENT || id == STOP_EVENT) {
            ovomorphosis$setBursting(id == START_EVENT);
            ci.cancel();
        }
    }

    @Inject(method = { "isImmobile" }, at = { @At("RETURN") }, cancellable = true)
    protected void ovomorphosis$isImmobile(CallbackInfoReturnable<Boolean> callbackInfo) {
        if (
            this.getPassengers().stream().anyMatch(FacehuggerEntity.class::isInstance)
                || ovomorphosis$isBursting()
                || !this.level().isClientSide() && EggmorphTracker.isHeld(TargetingUtils.self(this))
        )
            callbackInfo.setReturnValue(true);
    }

    @Inject(method = "getPassengerRidingPosition", at = @At("RETURN"), cancellable = true)
    private void ovomorphosis$faceRidingPosition(Entity passenger, CallbackInfoReturnable<Vec3> cir) {
        if (!(passenger instanceof FacehuggerEntity))
            return;

        var self = (LivingEntity) (Object) this;
        var data = EntityHeadData.get(self);
        if (data == null)
            return;

        var yaw = Math.toRadians(self.yBodyRot);
        var px = data.pivot().x;
        var py = data.pivot().y;
        var pz = -data.pivot().z;

        var worldX = px * Math.cos(yaw) - pz * Math.sin(yaw);
        var worldZ = px * Math.sin(yaw) + pz * Math.cos(yaw);

        cir.setReturnValue(self.position().add(worldX, py, worldZ));
    }
}
