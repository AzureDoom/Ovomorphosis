package mod.azure.ovomorphosis.util;

import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.Registries;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.ServerLevelAccessor;

public final class OvomorphStructureChecks {

    private OvomorphStructureChecks() {}

    public static boolean isInTargetStructure(ServerLevelAccessor level, BlockPos pos) {
        if (!(level instanceof ServerLevel serverLevel)) {
            return false;
        }

        var structureRegistry =
            serverLevel.registryAccess().lookupOrThrow(Registries.STRUCTURE);

        for (var holder : structureRegistry.getTagOrEmpty(ModTags.INFESTABLE_STRUCTURES)) {
            var structure = holder.value();

            var start =
                serverLevel.structureManager().getStructureAt(pos, structure);

            if (start != null) {
                return true;
            }
        }

        return false;
    }
}
