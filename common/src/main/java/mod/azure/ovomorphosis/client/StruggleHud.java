package mod.azure.ovomorphosis.client;

import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.network.chat.Component;

import mod.azure.ovomorphosis.entities.struggle.Struggle;
import mod.azure.ovomorphosis.entities.xenomorph.XenomorphEntity;

public final class StruggleHud {

    private static final Component TITLE = Component.translatable("hud.ovomorphosis.struggle");

    private static final int KEY_SIZE = 18;

    private static final int KEY_GAP = 2;

    private static final int BAR_WIDTH = 100;

    private static final int BAR_HEIGHT = 6;

    private static final float SMOOTHING = 0.2F;

    private static float shownProgress;

    private StruggleHud() {}

    public static void render(GuiGraphicsExtractor graphics) {
        var minecraft = Minecraft.getInstance();
        var player = minecraft.player;

        if (
            player == null || !(player.getVehicle() instanceof XenomorphEntity xenomorph)
                || xenomorph.getStruggleProgress() < 0.0F
        ) {
            shownProgress = 0.0F;
            return;
        }

        shownProgress += (xenomorph.getStruggleProgress() / Struggle.ESCAPE_PROGRESS - shownProgress) * SMOOTHING;

        var options = minecraft.options;
        var centerX = graphics.guiWidth() / 2;
        var top = graphics.guiHeight() / 2 + 24;
        var step = KEY_SIZE + KEY_GAP;

        graphics.centeredText(
            minecraft.font,
            TITLE,
            centerX,
            top - 14,
            player.tickCount % 8 < 4 ? 0xFFB8E070 : 0xFF7A9C40
        );
        renderKey(graphics, minecraft, options.keyUp, centerX, top);
        renderKey(graphics, minecraft, options.keyLeft, centerX - step, top + step);
        renderKey(graphics, minecraft, options.keyDown, centerX, top + step);
        renderKey(graphics, minecraft, options.keyRight, centerX + step, top + step);
        renderBar(graphics, centerX - BAR_WIDTH / 2, top + step * 2 + 4);
    }

    private static void renderKey(
        GuiGraphicsExtractor graphics,
        Minecraft minecraft,
        KeyMapping key,
        int centerX,
        int top
    ) {
        var left = centerX - KEY_SIZE / 2;
        var held = key.isDown();
        var label = minecraft.font.plainSubstrByWidth(key.getTranslatedKeyMessage().getString(), KEY_SIZE - 2);

        graphics.fill(left, top, left + KEY_SIZE, top + KEY_SIZE, held ? 0xFF9AD048 : 0xFFB0B0B0);
        graphics.fill(
            left + 1,
            top + 1,
            left + KEY_SIZE - 1,
            top + KEY_SIZE - 1,
            held ? 0xFF3C5A1C : 0xFF101418
        );
        graphics.centeredText(minecraft.font, label, centerX, top + (KEY_SIZE - 8) / 2, 0xFFFFFFFF);
    }

    private static void renderBar(GuiGraphicsExtractor graphics, int left, int top) {
        var filled = Math.clamp((int) (BAR_WIDTH * shownProgress), 0, BAR_WIDTH);
        graphics.fill(left - 1, top - 1, left + BAR_WIDTH + 1, top + BAR_HEIGHT + 1, 0xFF000000);
        graphics.fill(left, top, left + BAR_WIDTH, top + BAR_HEIGHT, 0xFF1C2410);
        graphics.fill(left, top, left + filled, top + BAR_HEIGHT, 0xFF9AD048);
    }
}
