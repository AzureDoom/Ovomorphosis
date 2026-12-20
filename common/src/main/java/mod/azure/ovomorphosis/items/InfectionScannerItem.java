package mod.azure.ovomorphosis.items;

import net.minecraft.ChatFormatting;
import net.minecraft.core.component.DataComponents;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.MutableComponent;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResultHolder;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.TooltipFlag;
import net.minecraft.world.item.UseAnim;
import net.minecraft.world.item.component.CustomData;
import net.minecraft.world.item.component.CustomModelData;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.AABB;
import org.jetbrains.annotations.NotNull;

import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.UUID;

import mod.azure.ovomorphosis.CommonMod;
import mod.azure.ovomorphosis.api.scanner.InfectionScanners;
import mod.azure.ovomorphosis.compat.AVPCompat;
import mod.azure.ovomorphosis.compat.GigeresqueCompat;
import mod.azure.ovomorphosis.infection.InfectionManager;
import mod.azure.ovomorphosis.services.XenoServices;
import mod.azure.ovomorphosis.util.ModTags;

public class InfectionScannerItem extends Item {

    private static final int MAX_DAMAGE = 32;

    public static final int MODEL_CLEAR = 0;

    public static final int MODEL_DORMANT = 1;

    public static final int MODEL_SYMPTOMATIC = 2;

    public static final int MODEL_CRITICAL = 3;

    public static final int MODEL_SCANNING = 4;

    private static final int SCAN_TICKS = 60;

    private static final double MAX_TARGET_DISTANCE = 8.0D;

    public InfectionScannerItem() {
        super(new Item.Properties().durability(MAX_DAMAGE).stacksTo(1));
    }

    @Override
    public @NotNull InteractionResultHolder<ItemStack> use(
        @NotNull Level level,
        @NotNull Player player,
        @NotNull InteractionHand hand
    ) {
        var stack = player.getItemInHand(hand);

        if (player.getCooldowns().isOnCooldown(this) || isScanning(stack)) {
            return InteractionResultHolder.fail(stack);
        }

        var target = findLookTarget(player, level);

        if (target != null && target.getType().is(ModTags.SCANNER_BLACKLIST)) {
            return InteractionResultHolder.fail(stack);
        }

        if (!level.isClientSide()) {
            var targetId = Objects.requireNonNullElse(target, player).getUUID();
            beginScan(stack, targetId, level.getGameTime());
            clearScanTime(stack);
            setScannerModel(stack, MODEL_SCANNING);

            level.playSound(
                null,
                player.blockPosition(),
                SoundEvents.NOTE_BLOCK_PLING.value(),
                SoundSource.PLAYERS,
                CommonMod.getConfig().itemConfigs.infectionScannerSoundVolume,
                0.7F
            );
        }

        player.startUsingItem(hand);
        return InteractionResultHolder.consume(stack);
    }

    @Override
    public @NotNull UseAnim getUseAnimation(@NotNull ItemStack stack) {
        return UseAnim.NONE;
    }

    @Override
    public int getUseDuration(@NotNull ItemStack stack, @NotNull LivingEntity entity) {
        return SCAN_TICKS;
    }

    @Override
    public void onUseTick(
        @NotNull Level level,
        @NotNull LivingEntity entity,
        @NotNull ItemStack stack,
        int remainingUseDuration
    ) {
        if (level.isClientSide() || !isScanning(stack)) {
            return;
        }

        var elapsed = getUseDuration(stack, entity) - remainingUseDuration;

        if (elapsed > 0 && elapsed % 5 == 0) {
            level.playSound(
                null,
                entity.blockPosition(),
                SoundEvents.NOTE_BLOCK_PLING.value(),
                SoundSource.PLAYERS,
                CommonMod.getConfig().itemConfigs.infectionScannerSoundVolume,
                2.0F
            );
        }
    }

    @Override
    public @NotNull ItemStack finishUsingItem(
        @NotNull ItemStack stack,
        @NotNull Level level,
        @NotNull LivingEntity entity
    ) {
        if (!level.isClientSide() && entity instanceof Player player && isScanning(stack)) {
            finishScan(stack, player, level);
        }

        return stack;
    }

    @Override
    public void releaseUsing(
        @NotNull ItemStack stack,
        @NotNull Level level,
        @NotNull LivingEntity entity,
        int timeLeft
    ) {
        if (!level.isClientSide() && isScanning(stack)) {
            cancelScan(stack, entity, level);
        }

        super.releaseUsing(stack, level, entity, timeLeft);
    }

    @Override
    public void inventoryTick(
        @NotNull ItemStack stack,
        @NotNull Level level,
        @NotNull Entity entity,
        int slotId,
        boolean isSelected
    ) {
        super.inventoryTick(stack, level, entity, slotId, isSelected);

        if (level.isClientSide()) {
            return;
        }

        if (isScanning(stack) && !isActivelyScanning(stack, entity)) {
            cancelScan(stack, entity, level);
        }

        tickDecay(stack, level);
    }

    private static boolean isActivelyScanning(ItemStack stack, Entity entity) {
        return entity instanceof LivingEntity living
            && living.isUsingItem()
            && living.getUseItem() == stack;
    }

    private static void cancelScan(ItemStack stack, Entity entity, Level level) {
        clearScanState(stack);
        setScannerModel(stack, MODEL_CLEAR);
        clearScanTime(stack);

        if (entity instanceof Player player) {
            player.displayClientMessage(
                Component.translatable("item.ovomorphosis.infection_scanner.tooltip.scan_aborted")
                    .withStyle(ChatFormatting.YELLOW),
                true
            );
        }

        level.playSound(
            null,
            entity.blockPosition(),
            SoundEvents.NOTE_BLOCK_BASS.value(),
            SoundSource.PLAYERS,
            CommonMod.getConfig().itemConfigs.infectionScannerSoundVolume,
            0.8F
        );
    }

    /**
     * Resolves the target that was locked in when the scan started, runs the actual infection check, and applies
     * durability/cooldown now that the reading is complete.
     */
    private void finishScan(ItemStack stack, Player player, Level level) {
        var targetId = getScanTarget(stack);
        clearScanState(stack);

        var target = resolveScanTarget(targetId, player, level);

        if (target == null) {
            reportTargetLost(stack, player, level);
        } else {
            scanEntity(target, player, stack);
        }

        damageScanner(stack, player);
        player.getCooldowns().addCooldown(this, 30);
    }

    /**
     * Resolves the target locked in when the scan started.
     *
     * @return the player for a self-scan, the target if it is still alive, in this level and within
     *         {@link #MAX_TARGET_DISTANCE}, or {@code null} if the target was lost during the scan
     */
    private static LivingEntity resolveScanTarget(UUID targetId, Player player, Level level) {
        if (targetId == null || targetId.equals(player.getUUID())) {
            return player;
        }

        if (!(level instanceof ServerLevel serverLevel)) {
            return null;
        }

        if (
            serverLevel.getEntity(targetId) instanceof LivingEntity living
                && living.isAlive()
                && living.distanceToSqr(player) <= MAX_TARGET_DISTANCE * MAX_TARGET_DISTANCE
        ) {
            return living;
        }

        return null;
    }

    private void reportTargetLost(ItemStack stack, Player player, Level level) {
        setScannerModel(stack, MODEL_CLEAR);
        clearScanTime(stack);

        player.displayClientMessage(
            Component.translatable("item.ovomorphosis.infection_scanner.tooltip.target_lost")
                .withStyle(ChatFormatting.YELLOW),
            true
        );

        level.playSound(
            null,
            player.blockPosition(),
            SoundEvents.NOTE_BLOCK_BASS.value(),
            SoundSource.PLAYERS,
            CommonMod.getConfig().itemConfigs.infectionScannerSoundVolume,
            0.8F
        );
    }

    /**
     * Applies one point of durability. The break event is attributed to whichever hand actually holds it, and if it's
     * in neither hand, only the break sound is played.
     */
    private static void damageScanner(ItemStack stack, Player player) {
        if (!(player.level() instanceof ServerLevel serverLevel)) {
            return;
        }

        var heldSlot = player.getMainHandItem() == stack
            ? EquipmentSlot.MAINHAND
            : player.getOffhandItem() == stack ? EquipmentSlot.OFFHAND : null;

        stack.hurtAndBreak(
            1,
            serverLevel,
            player instanceof ServerPlayer serverPlayer ? serverPlayer : null,
            item -> {
                if (heldSlot != null) {
                    player.onEquippedItemBroken(item, heldSlot);
                } else {
                    serverLevel.playSound(
                        null,
                        player.blockPosition(),
                        SoundEvents.ITEM_BREAK,
                        player.getSoundSource(),
                        0.8F,
                        0.8F + serverLevel.getRandom().nextFloat() * 0.4F
                    );
                }
            }
        );
    }

    /**
     * Ticks the decay timer for a completed reading. Once the reading has been displayed for DECAY_TICKS, the model
     * resets to neutral (MODEL_CLEAR / no CustomModelData).
     */
    private void tickDecay(ItemStack stack, Level level) {
        var cmd = stack.get(DataComponents.CUSTOM_MODEL_DATA);
        if (cmd == null || cmd.value() <= MODEL_CLEAR) {
            return;
        }

        var scanTime = getScanTime(stack);
        if (scanTime <= 0) {
            return;
        }

        if (level.getGameTime() - scanTime >= 100L) {
            setScannerModel(stack, MODEL_CLEAR);
            clearScanTime(stack);
        }
    }

    private void scanEntity(LivingEntity target, Player scanner, ItemStack stack) {
        var level = scanner.level();

        if (XenoServices.COMMON_REGISTRY.isModLoaded("gigeresque")) {
            if (GigeresqueCompat.tryScanGigInfection(target, scanner, stack)) {
                return;
            }
        }

        if (XenoServices.COMMON_REGISTRY.isModLoaded("avp_alien")) {
            if (AVPCompat.tryScanAVPInfection(target, scanner, stack)) {
                return;
            }
        }

        var detailed = !CommonMod.getConfig().itemConfigs.disableInfectionScannerTimeOutput;
        var who = target == scanner
            ? Component.translatable("item.ovomorphosis.infection_scanner.tooltip.self")
            : target.getDisplayName();

        MutableComponent message = null;
        var model = MODEL_CLEAR;
        var pitch = 1.5F;

        if (InfectionManager.isInfected(target)) {
            var phase = InfectionManager.getPhase(target);
            if (phase != null) {
                var phaseKey = Component.translatable(
                    "item.ovomorphosis.infection_scanner.tooltip.stage." + phase.name().toLowerCase(Locale.ROOT)
                );
                message = detailed
                    ? Component.translatable(
                        "item.ovomorphosis.infection_scanner.tooltip.infected",
                        who,
                        phaseKey,
                        InfectionManager.getInfectionRemainingTime(target) / 20
                    )
                    : Component.translatable(
                        "item.ovomorphosis.infection_scanner.tooltip.infected_no_time",
                        who,
                        phaseKey
                    );
                message.withStyle(ChatFormatting.RED);
                model = switch (phase) {
                    case DORMANT -> MODEL_DORMANT;
                    case SYMPTOMATIC -> MODEL_SYMPTOMATIC;
                    case CRITICAL -> MODEL_CRITICAL;
                };
                pitch = 0.5F;
            }
        }

        for (var reading : InfectionScanners.collect(target, scanner, detailed)) {
            var line = reading.detail().copy().withStyle(reading.severity().color);
            if (message == null) {
                message = Component.translatable("item.ovomorphosis.infection_scanner.tooltip.reading", who, line);
            } else {
                message.append(Component.literal(" | ").withStyle(ChatFormatting.GRAY)).append(line);
            }
            model = Math.max(model, reading.severity().model);
            pitch = Math.min(pitch, reading.severity().pitch);
        }

        if (message == null) {
            message = Component.translatable("item.ovomorphosis.infection_scanner.tooltip.clear", who)
                .withStyle(ChatFormatting.GREEN);
        }

        setScannerModel(stack, model);
        if (model > MODEL_CLEAR) {
            setScanTime(stack, level.getGameTime());
        } else {
            clearScanTime(stack);
        }

        scanner.displayClientMessage(message, true);
        level.playSound(
            null,
            scanner.blockPosition(),
            SoundEvents.NOTE_BLOCK_PLING.value(),
            SoundSource.PLAYERS,
            CommonMod.getConfig().itemConfigs.infectionScannerSoundVolume,
            pitch
        );
    }

    /**
     * Finds the living entity closest to the player's line of sight within range, ignoring anything behind walls.
     * Returns null if none found (triggers self-scan).
     */
    public static LivingEntity findLookTarget(Player player, Level level) {
        var eyePos = player.getEyePosition();
        var lookVec = player.getLookAngle();

        return level.getEntitiesOfClass(
            LivingEntity.class,
            new AABB(player.blockPosition()).inflate(4),
            e -> e != player && e.isAlive() && player.hasLineOfSight(e)
        )
            .stream()
            .filter(e -> {
                var toEntity = e.getEyePosition().subtract(eyePos).normalize();
                return toEntity.dot(lookVec) > 0.85;
            })
            .min((a, b) -> {
                var dA = a.getEyePosition().subtract(eyePos).cross(lookVec).lengthSqr();
                var dB = b.getEyePosition().subtract(eyePos).cross(lookVec).lengthSqr();
                return Double.compare(dA, dB);
            })
            .orElse(null);
    }

    @Override
    public void appendHoverText(
        @NotNull ItemStack stack,
        @NotNull TooltipContext context,
        @NotNull List<Component> components,
        @NotNull TooltipFlag flag
    ) {
        components.add(
            Component.translatable("item.ovomorphosis.infection_scanner.tooltip")
                .withStyle(ChatFormatting.GRAY)
        );
    }

    @Override
    public boolean isEnchantable(@NotNull ItemStack stack) {
        return false;
    }

    public static void setScannerModel(ItemStack stack, int customModelData) {
        if (customModelData <= 0) {
            stack.remove(DataComponents.CUSTOM_MODEL_DATA);
            return;
        }

        stack.set(DataComponents.CUSTOM_MODEL_DATA, new CustomModelData(customModelData));
    }

    public static void setScanTime(ItemStack stack, long time) {
        stack.update(DataComponents.CUSTOM_DATA, CustomData.EMPTY, data -> {
            var tag = data.copyTag();
            tag.putLong("ScanTime", time);
            return CustomData.of(tag);
        });
    }

    public static long getScanTime(ItemStack stack) {
        var data = stack.get(DataComponents.CUSTOM_DATA);
        if (data == null) {
            return 0L;
        }
        return data.copyTag().getLong("ScanTime");
    }

    public static void clearScanTime(ItemStack stack) {
        var data = stack.get(DataComponents.CUSTOM_DATA);
        if (data == null) {
            return;
        }
        var tag = data.copyTag();
        if (tag.contains("ScanTime")) {
            tag.remove("ScanTime");
            stack.set(DataComponents.CUSTOM_DATA, tag.isEmpty() ? null : CustomData.of(tag));
        }
    }

    private static boolean isScanning(ItemStack stack) {
        var data = stack.get(DataComponents.CUSTOM_DATA);
        return data != null && data.copyTag().contains("ScanStart");
    }

    private static void beginScan(ItemStack stack, UUID targetId, long gameTime) {
        stack.update(DataComponents.CUSTOM_DATA, CustomData.EMPTY, data -> {
            var tag = data.copyTag();
            tag.putLong("ScanStart", gameTime);
            tag.putUUID("ScanTarget", targetId);
            return CustomData.of(tag);
        });
    }

    private static long getScanStart(ItemStack stack) {
        var data = stack.get(DataComponents.CUSTOM_DATA);
        if (data == null) {
            return 0L;
        }
        return data.copyTag().getLong("ScanStart");
    }

    private static UUID getScanTarget(ItemStack stack) {
        var data = stack.get(DataComponents.CUSTOM_DATA);
        if (data == null) {
            return null;
        }
        var tag = data.copyTag();
        return tag.hasUUID("ScanTarget") ? tag.getUUID("ScanTarget") : null;
    }

    private static void clearScanState(ItemStack stack) {
        var data = stack.get(DataComponents.CUSTOM_DATA);
        if (data == null) {
            return;
        }
        var tag = data.copyTag();
        if (tag.contains("ScanStart")) {
            tag.remove("ScanStart");
        }
        if (tag.contains("ScanTarget")) {
            tag.remove("ScanTarget");
        }
        stack.set(DataComponents.CUSTOM_DATA, tag.isEmpty() ? null : CustomData.of(tag));
    }
}
