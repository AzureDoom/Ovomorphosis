package mod.azure.ovomorphosis;

import net.minecraft.util.ResourceLocation;
import net.minecraftforge.common.config.Config;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;

import mod.azure.ovomorphosis.config.OvomorphosisConfig;

public final class CommonMod {

    public static final String MOD_ID = "ovomorphosis";

    public static final String MOD_NAME = "Ovomorphosis";

    public static final Logger LOGGER = LogManager.getLogger(MOD_ID);

    private CommonMod() {}

    public static ResourceLocation modResource(String name) {
        return new ResourceLocation(MOD_ID, name);
    }

    public static OvomorphosisConfig getConfig() {
        return Settings.general;
    }

    @Config(modid = MOD_ID, name = MOD_ID, category = "")
    public static final class Settings {

        @Config.Name("general")
        public static OvomorphosisConfig general = new OvomorphosisConfig();

        private Settings() {}
    }
}
