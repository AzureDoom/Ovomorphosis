package mod.azure.ovomorphosis.compat;

import net.minecraft.entity.EntityLivingBase;
import net.minecraft.potion.Potion;
import net.minecraft.util.ResourceLocation;
import net.minecraft.util.text.TextComponentTranslation;

import javax.annotation.Nullable;

import mod.azure.ovomorphosis.api.scanner.InfectionScanners;
import mod.azure.ovomorphosis.api.scanner.ScanReading;
import mod.azure.ovomorphosis.tags.EntityTag;

public final class XenomorphTypesCompat {

    private static final ResourceLocation GESTATION = new ResourceLocation("xenomorph_types", "gestation");

    private static final EntityTag ALIENS = new EntityTag("compat/xenomorph_types");

    @Nullable
    private static Potion gestation;

    private XenomorphTypesCompat() {}

    public static void init() {
        gestation = Potion.REGISTRY.getObject(GESTATION);
    }

    public static void registerScanner() {
        InfectionScanners.register(
            (target, scanner, detailed) -> hasGestation(target)
                ? new ScanReading(
                    new TextComponentTranslation(
                        "item.ovomorphosis.infection_scanner.tooltip.xenomorph_types_gestation"
                    ),
                    ScanReading.Severity.CRITICAL
                )
                : null
        );
    }

    public static boolean hasGestation(EntityLivingBase entity) {
        return gestation != null && entity.isPotionActive(gestation);
    }

    public static boolean blocksHost(EntityLivingBase entity) {
        return ALIENS.contains(entity) || hasGestation(entity);
    }
}
