package mod.azure.ovomorphosis.config;

public enum AcidStyle {

    SPLATTER,
    PARTICLES,
    BOTH;

    public boolean showsSplatter() {
        return this != PARTICLES;
    }

    public boolean showsParticles() {
        return this != SPLATTER;
    }
}
