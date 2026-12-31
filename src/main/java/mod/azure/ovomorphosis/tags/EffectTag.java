package mod.azure.ovomorphosis.tags;

import net.minecraft.potion.Potion;

public final class EffectTag extends RegistryTag {

    public EffectTag(String name) {
        super(TagKind.MOB_EFFECTS, name);
    }

    public boolean contains(Potion potion) {
        return matches(potion.getRegistryName());
    }
}
