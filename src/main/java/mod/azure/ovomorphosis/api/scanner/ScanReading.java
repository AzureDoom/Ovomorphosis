package mod.azure.ovomorphosis.api.scanner;

import net.minecraft.util.text.ITextComponent;
import net.minecraft.util.text.TextFormatting;

public final class ScanReading {

    private final ITextComponent detail;

    private final Severity severity;

    public ScanReading(ITextComponent detail, Severity severity) {
        this.detail = detail;
        this.severity = severity;
    }

    public ITextComponent detail() {
        return detail;
    }

    public Severity severity() {
        return severity;
    }

    public enum Severity {

        NOTICE(0, 1.0F, TextFormatting.YELLOW),
        WARNING(2, 0.7F, TextFormatting.GOLD),
        CRITICAL(3, 0.5F, TextFormatting.RED);

        public final int model;

        public final float pitch;

        public final TextFormatting color;

        Severity(int model, float pitch, TextFormatting color) {
            this.model = model;
            this.pitch = pitch;
            this.color = color;
        }
    }
}
