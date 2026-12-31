package mod.azure.ovomorphosis.tags;

import net.minecraft.block.Block;
import net.minecraft.block.state.IBlockState;

import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

public final class BlockTag extends RegistryTag {

    private final Map<IBlockState, Boolean> cache = new ConcurrentHashMap<>();

    public BlockTag(String name) {
        super(TagKind.BLOCKS, name);
    }

    @Override
    protected void invalidate() {
        cache.clear();
    }

    public boolean contains(IBlockState state) {
        Boolean cached = cache.get(state);
        if (cached == null) {
            cached = lookUp(state);
            cache.put(state, cached);
        }
        return cached;
    }

    private boolean lookUp(IBlockState state) {
        Block block = state.getBlock();
        return matches(block.getRegistryName(), block.getMetaFromState(state));
    }
}
