package mod.azure.ovomorphosis.client.event;

import net.minecraft.client.Minecraft;
import net.minecraft.client.entity.EntityPlayerSP;
import net.minecraft.util.MouseHelper;
import net.minecraft.util.MovementInput;
import net.minecraft.util.text.TextComponentTranslation;
import net.minecraftforge.client.event.InputUpdateEvent;
import net.minecraftforge.fml.common.eventhandler.EventPriority;
import net.minecraftforge.fml.common.eventhandler.SubscribeEvent;

import mod.azure.ovomorphosis.entities.facehugger.FacehuggerEntity;
import mod.azure.ovomorphosis.util.EntityCompat;

public final class FacehuggerInputEvents {

    private static final long MESSAGE_INTERVAL = 1500L;

    private static long lastMessage;

    private FacehuggerInputEvents() {}

    public static void replaceMouseHelper() {
        Minecraft minecraft = Minecraft.getMinecraft();
        minecraft.mouseHelper = new LockableMouseHelper(minecraft.mouseHelper);
    }

    @SubscribeEvent(priority = EventPriority.LOWEST)
    public static void onInput(InputUpdateEvent event) {
        if (!EntityCompat.isCarrying(event.getEntityPlayer(), FacehuggerEntity.class)) {
            return;
        }
        MovementInput input = event.getMovementInput();
        input.moveForward = 0.0F;
        input.moveStrafe = 0.0F;
        input.forwardKeyDown = false;
        input.backKeyDown = false;
        input.leftKeyDown = false;
        input.rightKeyDown = false;
        input.jump = false;
        input.sneak = false;
        event.getEntityPlayer().setSprinting(false);
    }

    private static boolean isHeadLocked() {
        EntityPlayerSP player = Minecraft.getMinecraft().player;
        return player != null && EntityCompat.isCarrying(player, FacehuggerEntity.class);
    }

    private static void showLockMessage() {
        long now = Minecraft.getSystemTime();
        if (now - lastMessage < MESSAGE_INTERVAL) {
            return;
        }
        lastMessage = now;
        Minecraft.getMinecraft().player.sendStatusMessage(
            new TextComponentTranslation("msg.ovomorphosis.facehugger_head_locked"),
            true
        );
    }

    private static final class LockableMouseHelper extends MouseHelper {

        private final MouseHelper delegate;

        private LockableMouseHelper(MouseHelper delegate) {
            this.delegate = delegate;
        }

        @Override
        public void grabMouseCursor() {
            delegate.grabMouseCursor();
            copyMovement();
        }

        @Override
        public void ungrabMouseCursor() {
            delegate.ungrabMouseCursor();
        }

        @Override
        public void mouseXYChange() {
            delegate.mouseXYChange();
            copyMovement();
            if ((deltaX != 0 || deltaY != 0) && isHeadLocked()) {
                deltaX = 0;
                deltaY = 0;
                showLockMessage();
            }
        }

        private void copyMovement() {
            deltaX = delegate.deltaX;
            deltaY = delegate.deltaY;
        }
    }
}
