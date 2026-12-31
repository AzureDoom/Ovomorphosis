package mod.azure.ovomorphosis.blocks;

import net.minecraft.util.IStringSerializable;

public enum ResinWebVariant implements IStringSerializable {

    ONE("one"),
    TWO("two"),
    THREE("three"),
    FOUR("four"),
    FIVE("five"),
    SIX("six");

    private final String dirName;

    ResinWebVariant(String dirName) {
        this.dirName = dirName;
    }

    @Override
    public String getName() {
        return dirName;
    }
}
