package mod.azure.ovomorphosis.client;

import mod.azure.azurelib.util.math.Mth;
import net.minecraft.client.Minecraft;
import net.minecraft.client.entity.EntityPlayerSP;
import net.minecraft.client.gui.FontRenderer;
import net.minecraft.client.gui.Gui;
import net.minecraft.client.gui.ScaledResolution;
import net.minecraft.client.settings.GameSettings;
import net.minecraft.client.settings.KeyBinding;
import net.minecraft.util.text.ITextComponent;
import net.minecraft.util.text.TextComponentTranslation;

import mod.azure.ovomorphosis.entities.struggle.Struggle;
import mod.azure.ovomorphosis.entities.xenomorph.XenomorphEntity;

public final class StruggleHud {

    private static final ITextComponent TITLE = new TextComponentTranslation("hud.ovomorphosis.struggle");

    private static final int KEY_SIZE = 18;

    private static final int KEY_GAP = 2;

    private static final int BAR_WIDTH = 100;

    private static final int BAR_HEIGHT = 6;

    private static final float SMOOTHING = 0.2F;

    private static float shownProgress;

    private StruggleHud() {}

    public static void render(ScaledResolution resolution) {
        Minecraft minecraft = Minecraft.getMinecraft();
        EntityPlayerSP player = minecraft.player;

        if (
            player == null || !(player.getRidingEntity() instanceof XenomorphEntity)
                || ((XenomorphEntity) player.getRidingEntity()).getStruggleProgress() < 0.0F
        ) {
            shownProgress = 0.0F;
            return;
        }

        XenomorphEntity xenomorph = (XenomorphEntity) player.getRidingEntity();

        shownProgress += (xenomorph.getStruggleProgress() / Struggle.ESCAPE_PROGRESS - shownProgress) * SMOOTHING;

        GameSettings options = minecraft.gameSettings;
        int centerX = resolution.getScaledWidth() / 2;
        int top = resolution.getScaledHeight() / 2 + 24;
        int step = KEY_SIZE + KEY_GAP;

        drawCentered(
            minecraft.fontRenderer,
            TITLE.getFormattedText(),
            centerX,
            top - 14,
            player.ticksExisted % 8 < 4 ? 0xFFB8E070 : 0xFF7A9C40
        );
        renderKey(minecraft, options.keyBindForward, centerX, top);
        renderKey(minecraft, options.keyBindLeft, centerX - step, top + step);
        renderKey(minecraft, options.keyBindBack, centerX, top + step);
        renderKey(minecraft, options.keyBindRight, centerX + step, top + step);
        renderBar(centerX - BAR_WIDTH / 2, top + step * 2 + 4);
    }

    private static void renderKey(Minecraft minecraft, KeyBinding key, int centerX, int top) {
        int left = centerX - KEY_SIZE / 2;
        boolean held = key.isKeyDown();
        String label = minecraft.fontRenderer.trimStringToWidth(
            GameSettings.getKeyDisplayString(key.getKeyCode()),
            KEY_SIZE - 2
        );

        Gui.drawRect(left, top, left + KEY_SIZE, top + KEY_SIZE, held ? 0xFF9AD048 : 0xFFB0B0B0);
        Gui.drawRect(
            left + 1,
            top + 1,
            left + KEY_SIZE - 1,
            top + KEY_SIZE - 1,
            held ? 0xFF3C5A1C : 0xFF101418
        );
        drawCentered(minecraft.fontRenderer, label, centerX, top + (KEY_SIZE - 8) / 2, 0xFFFFFFFF);
    }

    private static void drawCentered(FontRenderer font, String text, int centerX, int top, int color) {
        font.drawStringWithShadow(text, centerX - font.getStringWidth(text) / 2.0F, top, color);
    }

    private static void renderBar(int left, int top) {
        int filled = Mth.clamp((int) (BAR_WIDTH * shownProgress), 0, BAR_WIDTH);
        Gui.drawRect(left - 1, top - 1, left + BAR_WIDTH + 1, top + BAR_HEIGHT + 1, 0xFF000000);
        Gui.drawRect(left, top, left + BAR_WIDTH, top + BAR_HEIGHT, 0xFF1C2410);
        Gui.drawRect(left, top, left + filled, top + BAR_HEIGHT, 0xFF9AD048);
    }
}
