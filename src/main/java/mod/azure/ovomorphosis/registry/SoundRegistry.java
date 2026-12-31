package mod.azure.ovomorphosis.registry;

import net.minecraft.util.ResourceLocation;
import net.minecraft.util.SoundEvent;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

import mod.azure.ovomorphosis.CommonMod;

public final class SoundRegistry {

    private static final List<SoundEvent> SOUNDS = new ArrayList<>();

    public static final SoundEvent ACID = register("acid");

    public static final SoundEvent CHEST_BURST = register("chest_burst");

    public static final SoundEvent CHESTBUSTER_FOOTSTEP = register("chestburster_footstep");

    public static final SoundEvent CHESTBUSTER_IDLE = register("chestbuster_idle");

    public static final SoundEvent CHESTBUSTER_PAIN = register("chestbuster_pain");

    public static final SoundEvent FACEHUGGER_DEATH = register("facehugger_death");

    public static final SoundEvent FACEHUGGER_HURT = register("facehugger_hurt");

    public static final SoundEvent FACEHUGGER_IMPLANT = register("facehugger_implant");

    public static final SoundEvent FACEHUGGER_RUN = register("facehugger_run");

    public static final SoundEvent OVOMORPH_OPEN = register("ovomorph_open");

    public static final SoundEvent XENOMORPH_DEATH = register("xenomorph_death");

    public static final SoundEvent XENOMORPH_FOOTSTEP = register("xenomorph_footstep");

    public static final SoundEvent XENOMORPH_HURT = register("xenomorph_hurt");

    public static final SoundEvent XENOMORPH_IDLE = register("xenomorph_idle");

    public static final SoundEvent VENT_RATTLE = register("vent_rattle");

    private SoundRegistry() {}

    private static SoundEvent register(String name) {
        ResourceLocation id = CommonMod.modResource(name);
        SoundEvent sound = new SoundEvent(id);
        sound.setRegistryName(id);
        SOUNDS.add(sound);
        return sound;
    }

    public static List<SoundEvent> all() {
        return Collections.unmodifiableList(SOUNDS);
    }
}
