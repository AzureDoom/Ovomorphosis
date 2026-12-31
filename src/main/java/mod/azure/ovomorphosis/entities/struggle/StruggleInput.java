package mod.azure.ovomorphosis.entities.struggle;

import net.minecraft.entity.player.EntityPlayer;

public final class StruggleInput {

    private static final float THRESHOLD = 0.1F;

    private static final int LEFT = 1;

    private static final int RIGHT = 2;

    private static final int FORWARD = 4;

    private static final int BACK = 8;

    private StruggleInput() {}

    public static int readHeld(EntityPlayer player) {
        return (player.moveStrafing > THRESHOLD ? LEFT : 0) | (player.moveStrafing < -THRESHOLD
            ? RIGHT
            : 0) | (player.moveForward > THRESHOLD
                ? FORWARD
                : 0) | (player.moveForward < -THRESHOLD ? BACK : 0);
    }
}
