package mod.azure.ovomorphosis.infection;

import com.azure.azurecortex.util.McCompat;
import mod.azure.azurelib.util.math.Mth;
import net.minecraft.entity.Entity;
import net.minecraft.entity.EntityLiving;
import net.minecraft.entity.EntityLivingBase;
import net.minecraft.entity.player.EntityPlayer;
import net.minecraft.entity.player.EntityPlayerMP;
import net.minecraft.init.MobEffects;
import net.minecraft.potion.PotionEffect;
import net.minecraft.util.EnumParticleTypes;
import net.minecraft.util.SoundCategory;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.ChunkPos;
import net.minecraft.util.math.Vec3d;
import net.minecraft.util.text.TextComponentTranslation;
import net.minecraft.world.WorldServer;

import java.util.HashMap;
import java.util.HashSet;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.stream.Collectors;

import mod.azure.ovomorphosis.CommonMod;
import mod.azure.ovomorphosis.compat.XenomorphTypesCompat;
import mod.azure.ovomorphosis.data.OvomorphosisSavedData;
import mod.azure.ovomorphosis.entities.AbstractAlienEntity;
import mod.azure.ovomorphosis.entities.chestburster.ChestbursterEntity;
import mod.azure.ovomorphosis.entities.runner.RunnerEntity;
import mod.azure.ovomorphosis.network.OvomorphosisNetwork;
import mod.azure.ovomorphosis.registry.DamageTypeRegistry;
import mod.azure.ovomorphosis.registry.SoundRegistry;
import mod.azure.ovomorphosis.util.AdvancementUtils;
import mod.azure.ovomorphosis.util.ModTags;

public final class InfectionManager {

    private InfectionManager() {}

    private static final Map<UUID, InfectionState> INFECTIONS = new ConcurrentHashMap<>();

    private static final int BURST_RETRY_DELAY = 20;

    private static final int MISSING_HOST_TICKS = 1200;

    private static final int DIAGNOSTICS_INTERVAL_TICKS = 1200;

    private static final int HELD_CHUNK_RADIUS = 2;

    private static final int SPASM_INTERVAL = 10;

    private static boolean hadInfections;

    public static Map<UUID, InfectionState> snapshotForSave() {
        return new HashMap<>(INFECTIONS);
    }

    public static void restore(UUID uuid, InfectionState state) {
        INFECTIONS.put(uuid, state);
        hadInfections = true;
    }

    public static void removeInfection(UUID uuid) {
        INFECTIONS.remove(uuid);
    }

    public static void clearAll() {
        INFECTIONS.clear();
        hadInfections = false;
    }

    public static void infect(EntityLivingBase host, int random) {
        if (isInfected(host) || XenomorphTypesCompat.blocksHost(host))
            return;

        int duration = rollInfectionDuration(random);
        InfectionState state = new InfectionState(duration);
        state.lastKnownPos = new BlockPos(host);
        state.dimension = host.world.provider.getDimension();
        state.isPlayer = host instanceof EntityPlayer;
        INFECTIONS.put(host.getUniqueID(), state);
        host.world
            .playSound(
                null,
                new BlockPos(host),
                SoundRegistry.FACEHUGGER_IMPLANT,
                SoundCategory.HOSTILE,
                1.0F,
                1.0F
            );
        if (host instanceof EntityPlayerMP) {
            EntityPlayerMP serverPlayer = (EntityPlayerMP) host;
            AdvancementUtils.triggerAdvancement(serverPlayer, "facehugged");
        }
    }

    static int rollInfectionDuration(int random) {
        int min = Math.max(1, CommonMod.getConfig().infectionMinTicks);
        int max = Math.max(min, CommonMod.getConfig().infectionMaxTicks);
        long span = (long) max - min + 1L;
        return (int) (min + Math.floorMod(random, span));
    }

    public static boolean hasInfections() {
        return !INFECTIONS.isEmpty();
    }

    public static boolean isInfected(EntityLivingBase entity) {
        return INFECTIONS.containsKey(entity.getUniqueID());
    }

    public static void clearInfection(EntityLivingBase entity) {
        INFECTIONS.remove(entity.getUniqueID());

        if (entity.isEntityAlive()) {
            stopBursting(entity);
        }
    }

    public static void tick(WorldServer level) {
        HashSet<ChunkPos> heldChunks = new HashSet<ChunkPos>();
        Iterator<Map.Entry<UUID, InfectionState>> it = INFECTIONS.entrySet().iterator();

        while (it.hasNext()) {
            Map.Entry<UUID, InfectionState> entry = it.next();
            UUID uuid = entry.getKey();
            InfectionState state = entry.getValue();

            Entity entity = level.getEntityFromUuid(uuid);
            if (!(entity instanceof EntityLivingBase)) {
                keepHostChunkLoaded(level, state, heldChunks);
                continue;
            }

            EntityLivingBase host = (EntityLivingBase) entity;

            state.missingTicks = 0;
            state.dimension = level.provider.getDimension();
            state.isPlayer = host instanceof EntityPlayer;

            if (!host.isEntityAlive() || state.hasBurst) {
                it.remove();
                continue;
            }

            if (
                entity instanceof EntityPlayer
                    && (((EntityPlayer) entity).isCreative() || ((EntityPlayer) entity).isSpectator())
            ) {
                state.hasBurst = false;
                stopBursting(host);
                it.remove();
                continue;
            }

            state.lastKnownPos = new BlockPos(host);
            state.ticks++;

            state.ticksSinceLastDamage++;
            if (entity instanceof EntityLiving) {
                EntityLiving mob = (EntityLiving) entity;
                mob.enablePersistence();
            }

            InfectionState.Phase phase = state.getPhase();
            if (state.ticks % 100 == 0) {
                switch (phase) {
                    case SYMPTOMATIC:
                        host.addPotionEffect(new PotionEffect(MobEffects.WEAKNESS, 140, 0, true, false));
                        host.addPotionEffect(new PotionEffect(MobEffects.HUNGER, 140, 0, true, false));
                        break;
                    case CRITICAL:
                        host.addPotionEffect(new PotionEffect(MobEffects.NAUSEA, 160, 1, true, false));
                        host.addPotionEffect(new PotionEffect(MobEffects.WEAKNESS, 160, 1, true, false));
                        host.addPotionEffect(new PotionEffect(MobEffects.HUNGER, 160, 1, true, false));
                        host.addPotionEffect(new PotionEffect(MobEffects.BLINDNESS, 60, 0, true, false));
                        break;
                }
            }

            if (state.burstRetryDelay > 0) {
                state.burstRetryDelay--;
                if (state.burstRetryDelay > 0)
                    continue;
            }

            boolean readyToBurst = state.burstTicks > 0 || state.isExpired() || (state.isInDamagePhase() && host
                .getHealth() <= 1F);
            if (!readyToBurst && state.isInDamagePhase()) {
                if (state.ticksSinceLastDamage >= 20) {
                    state.ticksSinceLastDamage = 0;
                    if (entity instanceof EntityPlayerMP) {
                        EntityPlayerMP serverPlayer = (EntityPlayerMP) entity;
                        serverPlayer.sendStatusMessage(
                            new TextComponentTranslation("msg.ovomorphosis.chest_bursting"),
                            true
                        );
                    }
                    applyInfectionDamage(host, level);
                    spawnBloodParticles(host, level, false);
                }
                readyToBurst = host.getHealth() <= 1F;
            }

            if (readyToBurst) {
                if (windUpBurst(host, level, state))
                    continue;

                if (triggerBurst(host, level)) {
                    state.hasBurst = true;
                    it.remove();
                } else {
                    state.burstRetryDelay = BURST_RETRY_DELAY;
                    state.burstTicks = 0;
                    stopBursting(host);
                }
            }
        }
        if (!INFECTIONS.isEmpty() || hadInfections) {
            OvomorphosisSavedData.get(level).markDirty();
        }
        hadInfections = !INFECTIONS.isEmpty();

        if (
            hadInfections && CommonMod.getConfig().hiveDiagnostics
                && level.getTotalWorldTime() % DIAGNOSTICS_INTERVAL_TICKS == 0
        ) {
            CommonMod.LOGGER.info(
                "Infections: {} tracked, {} chunks held loaded in {}",
                INFECTIONS.size(),
                heldChunks.size(),
                level.provider.getDimension()
            );
        }
    }

    private static void keepHostChunkLoaded(WorldServer level, InfectionState state, Set<ChunkPos> heldChunks) {
        if (state.isPlayer)
            return;

        int lastDimension = state.dimension != null ? state.dimension : 0;
        if (lastDimension != level.provider.getDimension())
            return;

        if (state.lastKnownPos == null || state.lastKnownPos.equals(BlockPos.ORIGIN))
            return;

        ChunkPos chunkPos = new ChunkPos(state.lastKnownPos.getX() >> 4, state.lastKnownPos.getZ() >> 4);

        if (
            state.missingTicks >= MISSING_HOST_TICKS
                || !heldChunks.contains(chunkPos) && heldChunks.size() >= CommonMod.getConfig().maxInfectionChunks
        )
            return;

        state.missingTicks++;
        heldChunks.add(chunkPos);
        for (int x = -HELD_CHUNK_RADIUS; x <= HELD_CHUNK_RADIUS; x++) {
            for (int z = -HELD_CHUNK_RADIUS; z <= HELD_CHUNK_RADIUS; z++) {
                level.getChunkProvider().loadChunk(chunkPos.x + x, chunkPos.z + z);
            }
        }
    }

    private static void applyInfectionDamage(EntityLivingBase host, WorldServer level) {
        host.attackEntityFrom(DamageTypeRegistry.XENOMORPH_INFECTION, 1F);
    }

    private static boolean windUpBurst(EntityLivingBase host, WorldServer level, InfectionState state) {
        if (state.burstTicks >= BurstingHosts.WIND_UP_TICKS)
            return false;

        if (state.burstTicks == 0 || !BurstingHosts.isBursting(host)) {
            state.burstTicks = 0;
            BurstingHosts.setBursting(host, true);
            OvomorphosisNetwork.sendBursting(host, true);
        }

        if (state.burstTicks % SPASM_INTERVAL == 0) {
            spawnBloodParticles(host, level, false);
        }

        state.burstTicks++;
        return true;
    }

    private static void stopBursting(EntityLivingBase host) {
        if (!host.world.isRemote && BurstingHosts.isBursting(host)) {
            BurstingHosts.setBursting(host, false);
            OvomorphosisNetwork.sendBursting(host, false);
        }
    }

    private static boolean triggerBurst(EntityLivingBase host, WorldServer level) {
        if (level.isRemote)
            return false;

        AbstractAlienEntity alien = null;
        if (ModTags.XENOMORPH_HOST.contains(host)) {
            alien = new ChestbursterEntity(level);
        } else if (ModTags.RUNNER_HOST.contains(host)) {
            alien = new RunnerEntity(level);
        }

        List<PotionEffect> effects = host.getActivePotionEffects()
            .stream()
            .map(PotionEffect::new)
            .collect(Collectors.toList());
        String customName = host.getCustomNameTag();
        if (alien != null) {
            prepareMob(host, alien);
        }

        if (host.isEntityAlive()) {
            host.attackEntityFrom(DamageTypeRegistry.CHEST_BURST, Float.MAX_VALUE);
        }
        if (host.isEntityAlive())
            return false;

        level.playSound(null, new BlockPos(host), SoundRegistry.CHEST_BURST, SoundCategory.HOSTILE, 1.0F, 1.0F);
        spawnBloodParticles(host, level, true);

        if (alien != null) {
            level.spawnEntity(alien);
            if (!customName.isEmpty())
                alien.setCustomNameTag(customName);
            for (PotionEffect effect : effects) {
                alien.addPotionEffect(effect);
            }
        }

        if (host instanceof EntityPlayerMP) {
            EntityPlayerMP serverPlayer = (EntityPlayerMP) host;
            AdvancementUtils.triggerAdvancement(serverPlayer, "chest_burst");
        }

        return true;
    }

    public static void spawnMob(EntityLivingBase host, WorldServer level, AbstractAlienEntity alien) {
        stopBursting(host);
        prepareMob(host, alien);
        level.spawnEntity(alien);
        if (host.hasCustomName())
            alien.setCustomNameTag(host.getCustomNameTag());
        for (PotionEffect effect : host.getActivePotionEffects()) {
            alien.addPotionEffect(new PotionEffect(effect));
        }
    }

    private static void prepareMob(EntityLivingBase host, AbstractAlienEntity alien) {
        Vec3d spawnPos = host.getPositionVector().addVector(0, host.height * 0.5, 0);
        alien.setPosition(spawnPos.x, spawnPos.y, spawnPos.z);

        float angle = host.getRNG().nextFloat() * (float) (Math.PI * 2);
        McCompat.setMotion(alien, Mth.cos(angle) * 0.4f, 0.6f, Mth.sin(angle) * 0.4f);
    }

    private static void spawnBloodParticles(EntityLivingBase host, WorldServer level, boolean isBurst) {
        Vec3d pos = host.getPositionVector();
        Random rng = host.getRNG();
        EnumParticleTypes particleType = isBurst ? EnumParticleTypes.DAMAGE_INDICATOR : EnumParticleTypes.DRIP_LAVA;

        int count = isBurst ? 20 : 4;
        double spread = isBurst ? 0.6 : 0.2;
        double heightOffset = host.height * 0.5;

        for (int i = 0; i < count; i++) {
            level.spawnParticle(
                particleType,
                pos.x + (rng.nextDouble() - 0.5) * spread,
                pos.y + heightOffset + (rng.nextDouble() - 0.5) * spread,
                pos.z + (rng.nextDouble() - 0.5) * spread,
                1,
                0,
                0,
                0,
                isBurst ? 0.15 : 0.05
            );
        }
    }

    public static InfectionState.Phase getPhase(EntityLivingBase entity) {
        InfectionState state = INFECTIONS.get(entity.getUniqueID());
        return state != null ? state.getPhase() : null;
    }

    public static int getInfectionRemainingTime(EntityLivingBase entity) {
        InfectionState state = INFECTIONS.get(entity.getUniqueID());
        return state != null ? Math.max(0, state.duration - state.ticks) : 0;
    }
}
