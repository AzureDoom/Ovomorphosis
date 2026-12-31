package mod.azure.ovomorphosis.blocks;

import net.minecraft.block.SoundType;
import net.minecraft.block.material.Material;

public class ResinSolidBlock extends AbstractResinBlock {

    public ResinSolidBlock() {
        super(Material.CLAY, SoundType.SLIME, 5.0F, 8.0F);
        this.setTickRandomly(true);
    }
}
