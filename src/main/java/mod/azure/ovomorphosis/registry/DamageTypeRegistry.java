package mod.azure.ovomorphosis.registry;

import net.minecraft.util.DamageSource;

public final class DamageTypeRegistry {

    public static final DamageSource XENOMORPH_INFECTION = new DamageSource("chest_burst").setDamageBypassesArmor();

    public static final DamageSource CHEST_BURST = new DamageSource("chest_burst").setDamageBypassesArmor()
        .setDamageIsAbsolute()
        .setDamageAllowedInCreativeMode();

    public static final DamageSource EGGMORPH = new DamageSource("eggmorph").setDamageBypassesArmor()
        .setDamageIsAbsolute()
        .setDamageAllowedInCreativeMode();

    private DamageTypeRegistry() {}
}
