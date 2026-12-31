package mod.azure.ovomorphosis.compat.gun;

import net.minecraft.entity.Entity;
import net.minecraft.item.ItemStack;
import net.minecraftforge.common.MinecraftForge;

import java.util.ArrayList;
import java.util.List;
import javax.annotation.Nullable;

import mod.azure.ovomorphosis.CommonMod;
import mod.azure.ovomorphosis.compat.ModCompat;
import mod.azure.ovomorphosis.compat.ModIds;

public final class GunCompat {

    private static final List<GunAdapter> ADAPTERS = new ArrayList<>();

    private GunCompat() {}

    public static void initialize() {
        if (ModCompat.isLoaded(ModIds.TECHGUNS) && CommonMod.getConfig().compatConfigs.enableTechgunsGunfire) {
            ModCompat.run("Techguns", () -> ADAPTERS.add(new TechgunsAdapter()));
        }
        if (CommonMod.getConfig().compatConfigs.enableModernWarfareGunfire) {
            for (String modId : new String[] { ModIds.MODERN_WARFARE, ModIds.MODERN_WARFARE_CUBED }) {
                if (ModCompat.isLoaded(modId)) {
                    ModCompat.run("Modern Warfare (" + modId + ")", () -> {
                        ModernWarfareAdapter adapter = new ModernWarfareAdapter(modId);
                        ADAPTERS.add(adapter);
                        MinecraftForge.EVENT_BUS.register(adapter);
                    });
                }
            }
        }
        if (ModCompat.isLoaded(ModIds.FLANS_MOD) && CommonMod.getConfig().compatConfigs.enableFlansModGunfire) {
            ModCompat.run("Flan's Mod", () -> {
                FlansModAdapter adapter = new FlansModAdapter();
                ADAPTERS.add(adapter);
                MinecraftForge.EVENT_BUS.register(adapter);
            });
        }
    }

    public static boolean isGun(ItemStack stack) {
        if (stack.isEmpty()) {
            return false;
        }
        for (GunAdapter adapter : ADAPTERS) {
            if (adapter.isGun(stack)) {
                return true;
            }
        }
        return false;
    }

    public static boolean isSuppressed(ItemStack stack) {
        for (GunAdapter adapter : ADAPTERS) {
            if (adapter.isGun(stack) && adapter.isSuppressed(stack)) {
                return true;
            }
        }
        return false;
    }

    public static boolean isGunProjectile(Entity entity) {
        for (GunAdapter adapter : ADAPTERS) {
            if (adapter.isProjectile(entity)) {
                return true;
            }
        }
        return false;
    }

    @Nullable
    public static Entity findShooter(Entity projectile) {
        for (GunAdapter adapter : ADAPTERS) {
            if (adapter.isProjectile(projectile)) {
                return adapter.findShooter(projectile);
            }
        }
        return null;
    }
}
