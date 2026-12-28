package mod.azure.ovomorphosis.compat;

import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.tags.TagKey;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.LivingEntity;

import mod.azure.ovomorphosis.CommonMod;
import mod.azure.ovomorphosis.api.scanner.InfectionScanners;
import mod.azure.ovomorphosis.api.scanner.ScanReading;

public final class XenomorphTypesCompat {

    private static final ResourceLocation GESTATION = new ResourceLocation("xenomorph_types", "gestation");

    private static final TagKey<EntityType<?>> ALIENS = TagKey.create(
        Registries.ENTITY_TYPE,
        CommonMod.modResource("compat/xenomorph_types")
    );

    private XenomorphTypesCompat() {}

    public static void registerScanner() {
        InfectionScanners.register(
            (target, scanner, detailed) -> hasGestation(target)
                ? new ScanReading(
                    Component.translatable("item.ovomorphosis.infection_scanner.tooltip.xenomorph_types_gestation"),
                    ScanReading.Severity.CRITICAL
                )
                : null
        );
    }

    public static boolean hasGestation(LivingEntity entity) {
        return BuiltInRegistries.MOB_EFFECT.getOptional(GESTATION)
            .filter(entity::hasEffect)
            .isPresent();
    }

    public static boolean blocksHost(LivingEntity entity) {
        return entity.getType().is(ALIENS) || hasGestation(entity);
    }
}
