package mod.azure.ovomorphosis.compat.space;

import net.minecraft.world.World;

interface SpaceWorlds {

    boolean isEnabled();

    boolean isPlanet(World world);

    boolean isStation(World world);
}
