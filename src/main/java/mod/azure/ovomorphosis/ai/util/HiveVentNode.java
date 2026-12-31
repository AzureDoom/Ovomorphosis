package mod.azure.ovomorphosis.ai.util;

import com.google.common.collect.ImmutableList;
import net.minecraft.util.math.BlockPos;

import java.util.List;
import java.util.Objects;

public final class HiveVentNode {

    private final BlockPos position;

    private final List<BlockPos> linkedExits;

    private final long lastUsedTick;

    private final boolean blocked;

    public HiveVentNode(BlockPos position, List<BlockPos> linkedExits, long lastUsedTick, boolean blocked) {
        this.position = position;
        this.linkedExits = linkedExits;
        this.lastUsedTick = lastUsedTick;
        this.blocked = blocked;
    }

    public BlockPos position() {
        return position;
    }

    public List<BlockPos> linkedExits() {
        return linkedExits;
    }

    public long lastUsedTick() {
        return lastUsedTick;
    }

    public boolean blocked() {
        return blocked;
    }

    @Override
    public boolean equals(Object other) {
        if (this == other) {
            return true;
        }
        if (!(other instanceof HiveVentNode)) {
            return false;
        }
        HiveVentNode that = (HiveVentNode) other;
        return Objects.equals(position, that.position)
            && Objects.equals(linkedExits, that.linkedExits)
            && lastUsedTick == that.lastUsedTick
            && blocked == that.blocked;
    }

    @Override
    public int hashCode() {
        return Objects.hash(position, linkedExits, lastUsedTick, blocked);
    }

    public HiveVentNode withLinkedExits(List<BlockPos> newLinkedExits) {
        return new HiveVentNode(position, ImmutableList.copyOf(newLinkedExits), lastUsedTick, blocked);
    }

    public HiveVentNode withLastUsedTick(long tick) {
        return new HiveVentNode(position, linkedExits, tick, blocked);
    }

    public HiveVentNode withBlocked(boolean isBlocked) {
        return new HiveVentNode(position, linkedExits, lastUsedTick, isBlocked);
    }
}
