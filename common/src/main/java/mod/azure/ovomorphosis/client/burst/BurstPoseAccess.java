package mod.azure.ovomorphosis.client.burst;

import org.jetbrains.annotations.Nullable;

public interface BurstPoseAccess {

    @Nullable
    BurstPose ovomorphosis$getBurstPose();

    void ovomorphosis$setBurstPose(@Nullable BurstPose pose);
}
