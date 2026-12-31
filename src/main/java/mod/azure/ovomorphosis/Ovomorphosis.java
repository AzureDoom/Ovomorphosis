package mod.azure.ovomorphosis;

import net.minecraftforge.common.MinecraftForge;
import net.minecraftforge.fml.common.Mod;
import net.minecraftforge.fml.common.SidedProxy;
import net.minecraftforge.fml.common.event.FMLInitializationEvent;
import net.minecraftforge.fml.common.event.FMLPostInitializationEvent;
import net.minecraftforge.fml.common.event.FMLPreInitializationEvent;

import java.io.File;

import mod.azure.ovomorphosis.client.facehugger.EntityHeadData;
import mod.azure.ovomorphosis.compat.ModCompat;
import mod.azure.ovomorphosis.compat.XenomorphTypesCompat;
import mod.azure.ovomorphosis.event.HostEvents;
import mod.azure.ovomorphosis.event.MountEvents;
import mod.azure.ovomorphosis.event.PlayerEvents;
import mod.azure.ovomorphosis.event.SpawnEvents;
import mod.azure.ovomorphosis.event.SurvivorNoteLoot;
import mod.azure.ovomorphosis.event.WorldEvents;
import mod.azure.ovomorphosis.network.OvomorphosisNetwork;
import mod.azure.ovomorphosis.platform.CommonProxy;
import mod.azure.ovomorphosis.registry.BlockEntityRegistry;
import mod.azure.ovomorphosis.registry.RegistryEvents;
import mod.azure.ovomorphosis.tags.TagLoader;
import mod.azure.ovomorphosis.util.ModTags;

@Mod(
    modid = CommonMod.MOD_ID,
    name = CommonMod.MOD_NAME,
    useMetadata = true,
    acceptedMinecraftVersions = "[1.12.2]",
    dependencies = "required-after:azurelib;required-after:azurecortex;after:techguns;after:mw;after:mwc;after:flansmod;"
        + "after:srparasites;after:avp;after:iceandfire;after:mowziesmobs;after:lycanitesmobs;after:galacticraftcore;"
        + "after:advancedrocketry;after:securitycraft;after:malisisdoors;after:dynamiclights;after:albedo;"
        + "after:hardcoredarkness"
)
public final class Ovomorphosis {

    @Mod.Instance(CommonMod.MOD_ID)
    public static Ovomorphosis instance;

    @SidedProxy(
        clientSide = "mod.azure.ovomorphosis.platform.ClientProxy",
        serverSide = "mod.azure.ovomorphosis.platform.CommonProxy"
    )
    public static CommonProxy proxy;

    private static File configDirectory;

    public Ovomorphosis() {
        MinecraftForge.EVENT_BUS.register(RegistryEvents.class);
    }

    @Mod.EventHandler
    public void preInit(FMLPreInitializationEvent event) {
        configDirectory = event.getModConfigurationDirectory();
        BlockEntityRegistry.initialize();
        SurvivorNoteLoot.register();
        OvomorphosisNetwork.initialize();
        XenomorphTypesCompat.registerScanner();
        MinecraftForge.EVENT_BUS.register(HostEvents.class);
        MinecraftForge.EVENT_BUS.register(MountEvents.class);
        MinecraftForge.EVENT_BUS.register(PlayerEvents.class);
        MinecraftForge.EVENT_BUS.register(SpawnEvents.class);
        MinecraftForge.EVENT_BUS.register(WorldEvents.class);
        proxy.preInit();
    }

    @Mod.EventHandler
    public void init(FMLInitializationEvent event) {
        proxy.init();
    }

    @Mod.EventHandler
    public void postInit(FMLPostInitializationEvent event) {
        reloadData();
        ModCompat.initialize();
        proxy.postInit();
    }

    public static void reloadData() {
        ModTags.init();
        XenomorphTypesCompat.init();
        TagLoader.loadAll(configDirectory);
        EntityHeadData.loadAll(configDirectory);
    }
}
