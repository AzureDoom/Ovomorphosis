package mod.azure.ovomorphosis.compat.space;

import micdoodle8.mods.galacticraft.api.world.IGalacticraftWorldProvider;
import micdoodle8.mods.galacticraft.api.world.IOrbitDimension;
import net.minecraft.world.World;

import mod.azure.ovomorphosis.CommonMod;

final class GalacticraftWorlds implements SpaceWorlds {

    @Override
    public boolean isEnabled() {
        return CommonMod.getConfig().spawnConfigs.spawnOnGalacticraftWorlds;
    }

    @Override
    public boolean isPlanet(World world) {
        return world.provider instanceof IGalacticraftWorldProvider;
    }

    @Override
    public boolean isStation(World world) {
        return world.provider instanceof IOrbitDimension;
    }
}
