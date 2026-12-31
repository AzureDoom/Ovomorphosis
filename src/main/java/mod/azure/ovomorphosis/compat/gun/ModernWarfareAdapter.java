package mod.azure.ovomorphosis.compat.gun;

import net.minecraft.entity.Entity;
import net.minecraft.entity.EntityLivingBase;
import net.minecraft.item.ItemStack;
import net.minecraft.util.ResourceLocation;
import net.minecraft.util.SoundEvent;
import net.minecraft.world.WorldServer;
import net.minecraftforge.event.entity.PlaySoundAtEntityEvent;
import net.minecraftforge.fml.common.eventhandler.SubscribeEvent;

import java.lang.reflect.Method;
import java.util.Collections;
import java.util.Locale;
import java.util.Map;
import java.util.WeakHashMap;
import javax.annotation.Nullable;

import mod.azure.ovomorphosis.CommonMod;
import mod.azure.ovomorphosis.ai.util.GunfireAlarm;

public final class ModernWarfareAdapter implements GunAdapter {

    private final String modId;

    private final Class<?> gun = Reflection.find(
        "com.paneedah.weaponlib.Weapon",
        "com.vicmatskiv.weaponlib.Weapon"
    );

    private final Class<?> projectile = Reflection.find(
        "com.paneedah.weaponlib.WeaponSpawnEntity",
        "com.vicmatskiv.weaponlib.WeaponSpawnEntity"
    );

    private final Method getThrower = Reflection.method(projectile, "getThrower");

    private final Map<ItemStack, Boolean> suppressed = Collections.synchronizedMap(new WeakHashMap<>());

    private Method getInstance;

    private Method getAttachmentIds;

    private int silencerSlot;

    ModernWarfareAdapter(String modId) {
        this.modId = modId;
        try {
            Class<?> tags = Reflection.find(
                "com.paneedah.mwc.instancing.Tags",
                "com.paneedah.weaponlib.Tags",
                "com.vicmatskiv.weaponlib.Tags"
            );
            Class<?> instance = Reflection.find(
                "com.paneedah.mwc.instancing.PlayerWeaponInstance",
                "com.paneedah.weaponlib.PlayerWeaponInstance",
                "com.vicmatskiv.weaponlib.PlayerWeaponInstance"
            );
            Class<?> category = Reflection.find(
                "com.paneedah.weaponlib.AttachmentCategory",
                "com.vicmatskiv.weaponlib.AttachmentCategory"
            );
            silencerSlot = ((Enum<?>) Reflection.get(Reflection.field(category, "SILENCER"), null)).ordinal();
            getAttachmentIds = Reflection.method(instance, "getActiveAttachmentIds");
            getInstance = Reflection.method(tags, "getInstance", ItemStack.class);
        } catch (IllegalStateException e) {
            CommonMod.LOGGER.debug("Falling back to sound names for {} silencers: {}", modId, e.getMessage());
        }
    }

    @Override
    public boolean isGun(ItemStack stack) {
        return gun.isInstance(stack.getItem());
    }

    @Override
    public boolean isSuppressed(ItemStack stack) {
        if (getInstance != null) {
            Object instance = Reflection.call(getInstance, null, stack);
            Object ids = instance == null ? null : Reflection.call(getAttachmentIds, instance);
            if (ids instanceof int[] && ((int[]) ids).length > silencerSlot) {
                return ((int[]) ids)[silencerSlot] > 0;
            }
        }
        return suppressed.getOrDefault(stack, false);
    }

    @Override
    public boolean isProjectile(Entity entity) {
        return projectile.isInstance(entity);
    }

    @Nullable
    @Override
    public Entity findShooter(Entity entity) {
        return (Entity) Reflection.call(getThrower, entity);
    }

    @SubscribeEvent
    public void onSound(PlaySoundAtEntityEvent event) {
        Entity entity = event.getEntity();
        if (
            !(entity instanceof EntityLivingBase) || !(entity.world instanceof WorldServer) || event.getSound() == null
        ) {
            return;
        }

        EntityLivingBase shooter = (EntityLivingBase) entity;
        ItemStack stack = shooter.getHeldItemMainhand();
        ResourceLocation sound = SoundEvent.REGISTRY.getNameForObject(event.getSound());
        if (sound == null || !isGun(stack) || !modId.equals(sound.getResourceDomain())) {
            return;
        }

        String name = sound.getResourcePath().toLowerCase(Locale.ROOT);
        if (isHandlingSound(name)) {
            return;
        }

        suppressed.put(stack, name.contains("silence") || name.contains("suppress"));
        GunfireAlarm.report((WorldServer) entity.world, shooter, stack);
    }

    private static boolean isHandlingSound(String name) {
        return name.contains("reload") || name.contains("unload") || name.contains("draw") || name.contains("inspect")
            || name.contains("magazine") || name.contains("mag_") || name.contains("bolt") || name.contains("rack")
            || name.contains("attachment") || name.contains("zoom") || name.contains("firemode")
            || name.contains("dry") || name.contains("click") || name.contains("switch");
    }
}
