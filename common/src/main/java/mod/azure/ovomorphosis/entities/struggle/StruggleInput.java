package mod.azure.ovomorphosis.entities.struggle;

import net.minecraft.world.entity.player.Player;

public final class StruggleInput {

    private static final float THRESHOLD = 0.1F;

    private static final int LEFT = 1;

    private static final int RIGHT = 2;

    private static final int FORWARD = 4;

    private static final int BACK = 8;

    private StruggleInput() {}

    public static int readHeld(Player player) {
        return (player.xxa > THRESHOLD ? LEFT : 0) | (player.xxa < -THRESHOLD ? RIGHT : 0) | (player.zza > THRESHOLD
            ? FORWARD
            : 0) | (player.zza < -THRESHOLD ? BACK : 0);
    }
}
