package mod.azure.ovomorphosis.ai.util;

public enum NoiseKind {

    ACTIVITY,
    SHOT,
    EXPLOSION,
    RESIN_BROKEN;

    public boolean wakesHiding() {
        return this == SHOT || this == EXPLOSION || this == RESIN_BROKEN;
    }
}
