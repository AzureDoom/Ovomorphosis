package mod.azure.ovomorphosis.infection;

public interface BurstingHost {

    int WIND_UP_TICKS = 50;

    int RECOIL_TICKS = 12;

    byte START_EVENT = 101;

    byte STOP_EVENT = 102;

    void ovomorphosis$setBursting(boolean bursting);

    float ovomorphosis$getBurstAge(float partialTick);

    default boolean ovomorphosis$isBursting() {
        return ovomorphosis$getBurstAge(0.0F) >= 0.0F;
    }
}
