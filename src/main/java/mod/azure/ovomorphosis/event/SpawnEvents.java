package mod.azure.ovomorphosis.event;

import net.minecraft.entity.EnumCreatureType;
import net.minecraft.world.biome.Biome;
import net.minecraftforge.event.world.WorldEvent;
import net.minecraftforge.fml.common.eventhandler.SubscribeEvent;

import mod.azure.ovomorphosis.CommonMod;
import mod.azure.ovomorphosis.compat.space.SpaceCompat;
import mod.azure.ovomorphosis.entities.ovomorph.OvomorphEntity;
import mod.azure.ovomorphosis.util.SpawnRules;

public final class SpawnEvents {

    private static final Biome.SpawnListEntry STRUCTURE_EGGS = new Biome.SpawnListEntry(OvomorphEntity.class, 1, 1, 2);

    private static final Biome.SpawnListEntry PLANET_EGGS = new Biome.SpawnListEntry(OvomorphEntity.class, 1, 1, 2);

    private SpawnEvents() {}

    @SubscribeEvent
    public static void onPotentialSpawns(WorldEvent.PotentialSpawns event) {
        if (event.getType() != EnumCreatureType.MONSTER) {
            return;
        }
        int structureWeight = CommonMod.getConfig().spawnConfigs.structureSpawnWeight;
        int planetWeight = CommonMod.getConfig().spawnConfigs.planetSpawnWeight;
        if (structureWeight > 0 && SpawnRules.isInInfestableStructure(event.getWorld(), event.getPos())) {
            STRUCTURE_EGGS.itemWeight = structureWeight;
            event.getList().add(STRUCTURE_EGGS);
        } else if (planetWeight > 0 && SpaceCompat.allowsOvomorphs(event.getWorld())) {
            PLANET_EGGS.itemWeight = planetWeight;
            event.getList().add(PLANET_EGGS);
        }
    }
}
