package mod.azure.ovomorphosis.entities.struggle;

import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.player.Player;

public final class StruggleInput {

    private static final int LEFT = 1;

    private static final int RIGHT = 2;

    private static final int FORWARD = 4;

    private static final int BACK = 8;

    private StruggleInput() {}

    public static int readHeld(Player player) {
        if (!(player instanceof ServerPlayer serverPlayer)) {
            return 0;
        }

        var input = serverPlayer.getLastClientInput();
        return (input.left() ? LEFT : 0) | (input.right() ? RIGHT : 0) | (input.forward() ? FORWARD : 0) | (input
            .backward() ? BACK : 0);
    }
}
