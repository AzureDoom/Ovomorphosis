package mod.azure.ovomorphosis.mixins.client;

import net.minecraft.client.renderer.entity.state.EntityRenderState;
import org.jetbrains.annotations.Nullable;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;

import mod.azure.ovomorphosis.client.burst.BurstPose;
import mod.azure.ovomorphosis.client.burst.BurstPoseAccess;

@Mixin(EntityRenderState.class)
public class EntityRenderStateMixin implements BurstPoseAccess {

    @Unique
    private @Nullable BurstPose ovomorphosis$burstPose;

    @Override
    public @Nullable BurstPose ovomorphosis$getBurstPose() {
        return ovomorphosis$burstPose;
    }

    @Override
    public void ovomorphosis$setBurstPose(@Nullable BurstPose pose) {
        this.ovomorphosis$burstPose = pose;
    }
}
