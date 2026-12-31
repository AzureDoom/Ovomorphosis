package mod.azure.ovomorphosis.items;

import com.azure.azurecortex.util.McCompat;
import net.minecraft.client.resources.I18n;
import net.minecraft.client.util.ITooltipFlag;
import net.minecraft.entity.Entity;
import net.minecraft.entity.EntityLivingBase;
import net.minecraft.entity.player.EntityPlayer;
import net.minecraft.init.SoundEvents;
import net.minecraft.inventory.EntityEquipmentSlot;
import net.minecraft.item.EnumAction;
import net.minecraft.item.Item;
import net.minecraft.item.ItemStack;
import net.minecraft.nbt.NBTTagCompound;
import net.minecraft.util.ActionResult;
import net.minecraft.util.EnumActionResult;
import net.minecraft.util.EnumHand;
import net.minecraft.util.SoundCategory;
import net.minecraft.util.math.AxisAlignedBB;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Vec3d;
import net.minecraft.util.text.ITextComponent;
import net.minecraft.util.text.TextComponentString;
import net.minecraft.util.text.TextComponentTranslation;
import net.minecraft.util.text.TextFormatting;
import net.minecraft.world.World;
import net.minecraft.world.WorldServer;
import net.minecraftforge.fml.relauncher.Side;
import net.minecraftforge.fml.relauncher.SideOnly;

import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.UUID;
import javax.annotation.Nullable;

import mod.azure.ovomorphosis.CommonMod;
import mod.azure.ovomorphosis.api.scanner.InfectionScanners;
import mod.azure.ovomorphosis.api.scanner.ScanReading;
import mod.azure.ovomorphosis.infection.InfectionManager;
import mod.azure.ovomorphosis.infection.InfectionState;
import mod.azure.ovomorphosis.util.ItemCompat;
import mod.azure.ovomorphosis.util.ModTags;
import mod.azure.ovomorphosis.util.VecCompat;

public class InfectionScannerItem extends Item {

    private static final int MAX_DAMAGE = 32;

    private static final int MODEL_CLEAR = 0;

    private static final int MODEL_DORMANT = 1;

    private static final int MODEL_SYMPTOMATIC = 2;

    private static final int MODEL_CRITICAL = 3;

    private static final int MODEL_SCANNING = 4;

    private static final int SCAN_TICKS = 60;

    private static final double MAX_TARGET_DISTANCE = 8.0D;

    public InfectionScannerItem() {
        this.setMaxDamage(MAX_DAMAGE);
        this.setMaxStackSize(1);
        ModelStates.addTo(this);
    }

    @Override
    public ActionResult<ItemStack> onItemRightClick(
        World level,
        EntityPlayer player,
        EnumHand hand
    ) {
        ItemStack stack = player.getHeldItem(hand);

        if (player.getCooldownTracker().hasCooldown(this) || isScanning(stack)) {
            return new ActionResult<>(EnumActionResult.FAIL, stack);
        }

        EntityLivingBase target = findLookTarget(player, level);

        if (target != null && ModTags.SCANNER_BLACKLIST.contains(target)) {
            return new ActionResult<>(EnumActionResult.FAIL, stack);
        }

        if (!level.isRemote) {
            UUID targetId = (target == null ? player : target).getUniqueID();
            NBTTagCompound tag = ItemCompat.getOrCreateTag(stack);
            tag.setLong("ScanStart", level.getTotalWorldTime());
            tag.setUniqueId("ScanTarget", targetId);
            clearScanTime(stack);
            setScannerModel(stack, MODEL_SCANNING);

            level.playSound(
                null,
                new BlockPos(player),
                SoundEvents.BLOCK_NOTE_PLING,
                SoundCategory.PLAYERS,
                CommonMod.getConfig().itemConfigs.infectionScannerSoundVolume,
                0.7F
            );
        }

        player.setActiveHand(hand);
        return new ActionResult<>(EnumActionResult.SUCCESS, stack);
    }

    @Override
    public EnumAction getItemUseAction(ItemStack stack) {
        return EnumAction.NONE;
    }

    @Override
    public int getMaxItemUseDuration(ItemStack stack) {
        return SCAN_TICKS;
    }

    @Override
    public void onUsingTick(ItemStack stack, EntityLivingBase entity, int remainingUseDuration) {
        World level = entity.world;

        if (level.isRemote || !isScanning(stack)) {
            return;
        }

        int elapsed = getMaxItemUseDuration(stack) - remainingUseDuration;

        if (elapsed > 0 && elapsed % 5 == 0) {
            level.playSound(
                null,
                new BlockPos(entity),
                SoundEvents.BLOCK_NOTE_PLING,
                SoundCategory.PLAYERS,
                CommonMod.getConfig().itemConfigs.infectionScannerSoundVolume,
                2.0F
            );
        }
    }

    @Override
    public ItemStack onItemUseFinish(
        ItemStack stack,
        World level,
        EntityLivingBase entity
    ) {
        if (!level.isRemote && entity instanceof EntityPlayer && isScanning(stack)) {
            EntityPlayer player = (EntityPlayer) entity;
            finishScan(stack, player, level);
        }

        return stack;
    }

    @Override
    public void onPlayerStoppedUsing(
        ItemStack stack,
        World level,
        EntityLivingBase entity,
        int timeLeft
    ) {
        if (!level.isRemote && isScanning(stack)) {
            cancelScan(stack, entity, level);
        }

        super.onPlayerStoppedUsing(stack, level, entity, timeLeft);
    }

    @Override
    public void onUpdate(
        ItemStack stack,
        World level,
        Entity entity,
        int slotId,
        boolean isSelected
    ) {
        super.onUpdate(stack, level, entity, slotId, isSelected);

        if (level.isRemote) {
            return;
        }

        if (isScanning(stack) && !isActivelyScanning(stack, entity)) {
            cancelScan(stack, entity, level);
        }

        tickDecay(stack, level);
    }

    private static boolean isActivelyScanning(ItemStack stack, Entity entity) {
        return entity instanceof EntityLivingBase
            && ((EntityLivingBase) entity).isHandActive()
            && ((EntityLivingBase) entity).getActiveItemStack() == stack;
    }

    private static void cancelScan(ItemStack stack, Entity entity, World level) {
        NBTTagCompound tag = stack.getTagCompound();
        if (tag != null) {
            tag.removeTag("ScanStart");
            tag.removeTag("ScanTarget");
        }
        setScannerModel(stack, MODEL_CLEAR);
        clearScanTime(stack);

        if (entity instanceof EntityPlayer) {
            EntityPlayer player = (EntityPlayer) entity;
            player.sendStatusMessage(
                ItemCompat.styled(
                    new TextComponentTranslation("item.ovomorphosis.infection_scanner.tooltip.scan_aborted"),
                    TextFormatting.YELLOW
                ),
                true
            );
        }

        level.playSound(
            null,
            new BlockPos(entity),
            SoundEvents.BLOCK_NOTE_BASS,
            SoundCategory.PLAYERS,
            CommonMod.getConfig().itemConfigs.infectionScannerSoundVolume,
            0.8F
        );
    }

    private void finishScan(ItemStack stack, EntityPlayer player, World level) {
        NBTTagCompound tag = ItemCompat.getOrCreateTag(stack);
        UUID targetId = tag.hasUniqueId("ScanTarget") ? tag.getUniqueId("ScanTarget") : null;

        tag.removeTag("ScanStart");
        tag.removeTag("ScanTarget");
        clearTagIfEmpty(stack);

        EntityLivingBase target = resolveScanTarget(targetId, player, level);

        if (target == null) {
            reportTargetLost(stack, Objects.requireNonNull(player), level);
        } else {
            scanEntity(target, player, stack);
        }

        damageScanner(stack, player);
        player.getCooldownTracker().setCooldown(this, 30);
    }

    private static @Nullable EntityLivingBase resolveScanTarget(
        @Nullable UUID targetId,
        EntityPlayer player,
        World level
    ) {
        if (targetId == null || targetId.equals(player.getUniqueID())) {
            return player;
        }

        if (!(level instanceof WorldServer)) {
            return null;
        }

        WorldServer serverLevel = (WorldServer) level;

        if (
            serverLevel.getEntityFromUuid(targetId) instanceof EntityLivingBase
                && ((EntityLivingBase) serverLevel.getEntityFromUuid(targetId)).isEntityAlive()
                && ((EntityLivingBase) serverLevel.getEntityFromUuid(targetId)).getDistanceSq(
                    player
                ) <= MAX_TARGET_DISTANCE * MAX_TARGET_DISTANCE
        ) {
            EntityLivingBase living = (EntityLivingBase) serverLevel.getEntityFromUuid(targetId);
            return living;
        }

        return null;
    }

    private void reportTargetLost(ItemStack stack, EntityPlayer player, World level) {
        setScannerModel(stack, MODEL_CLEAR);
        clearScanTime(stack);

        player.sendStatusMessage(
            ItemCompat.styled(
                new TextComponentTranslation("item.ovomorphosis.infection_scanner.tooltip.target_lost"),
                TextFormatting.YELLOW
            ),
            true
        );

        level.playSound(
            null,
            new BlockPos(player),
            SoundEvents.BLOCK_NOTE_BASS,
            SoundCategory.PLAYERS,
            CommonMod.getConfig().itemConfigs.infectionScannerSoundVolume,
            0.8F
        );
    }

    private static void damageScanner(ItemStack stack, EntityPlayer player) {
        if (!(player.world instanceof WorldServer)) {
            return;
        }

        EntityEquipmentSlot heldSlot = player.getHeldItemMainhand() == stack
            ? EntityEquipmentSlot.MAINHAND
            : player.getHeldItemOffhand() == stack ? EntityEquipmentSlot.OFFHAND : null;

        stack.damageItem(1, player);
    }

    private void tickDecay(ItemStack stack, World level) {
        NBTTagCompound tag = stack.getTagCompound();
        if (tag == null || !tag.hasKey(ModelStates.TAG) || tag.getInteger(ModelStates.TAG) <= MODEL_CLEAR) {
            return;
        }

        if (!tag.hasKey("ScanTime")) {
            return;
        }

        if (level.getTotalWorldTime() - tag.getLong("ScanTime") >= 100L) {
            setScannerModel(stack, MODEL_CLEAR);
            clearScanTime(stack);
        }
    }

    private void scanEntity(EntityLivingBase target, EntityPlayer scanner, ItemStack stack) {
        World level = scanner.world;
        boolean detailed = !CommonMod.getConfig().itemConfigs.disableInfectionScannerTimeOutput;
        ITextComponent who = target == scanner
            ? new TextComponentTranslation("item.ovomorphosis.infection_scanner.tooltip.self")
            : target.getDisplayName();

        ITextComponent message = null;
        int model = MODEL_CLEAR;
        float pitch = 1.5F;

        if (InfectionManager.isInfected(target)) {
            InfectionState.Phase phase = InfectionManager.getPhase(target);
            if (phase != null) {
                TextComponentTranslation phaseKey = new TextComponentTranslation(
                    "item.ovomorphosis.infection_scanner.tooltip.stage." + phase.name().toLowerCase(Locale.ROOT)
                );
                message = detailed
                    ? new TextComponentTranslation(
                        "item.ovomorphosis.infection_scanner.tooltip.infected",
                        who,
                        phaseKey,
                        InfectionManager.getInfectionRemainingTime(target) / 20
                    )
                    : new TextComponentTranslation(
                        "item.ovomorphosis.infection_scanner.tooltip.infected_no_time",
                        who,
                        phaseKey
                    );
                ItemCompat.styled(message, TextFormatting.RED);
                switch (phase) {
                    case DORMANT:
                        model = MODEL_DORMANT;
                        break;
                    case SYMPTOMATIC:
                        model = MODEL_SYMPTOMATIC;
                        break;
                    case CRITICAL:
                        model = MODEL_CRITICAL;
                        break;
                    default:
                        throw new IllegalStateException();
                }
                pitch = 0.5F;
            }
        }

        for (ScanReading reading : InfectionScanners.collect(target, scanner, detailed)) {
            ITextComponent line = ItemCompat.styled(reading.detail().createCopy(), reading.severity().color);
            if (message == null) {
                message = new TextComponentTranslation(
                    "item.ovomorphosis.infection_scanner.tooltip.reading",
                    who,
                    line
                );
            } else {
                message.appendSibling(ItemCompat.styled(new TextComponentString(" | "), TextFormatting.GRAY))
                    .appendSibling(line);
            }
            model = Math.max(model, reading.severity().model);
            pitch = Math.min(pitch, reading.severity().pitch);
        }

        if (message == null) {
            message = ItemCompat.styled(
                new TextComponentTranslation("item.ovomorphosis.infection_scanner.tooltip.clear", who),
                TextFormatting.GREEN
            );
        }

        setScannerModel(stack, model);
        if (model > MODEL_CLEAR) {
            ItemCompat.getOrCreateTag(stack).setLong("ScanTime", level.getTotalWorldTime());
        } else {
            clearScanTime(stack);
        }

        scanner.sendStatusMessage(message, true);
        level.playSound(
            null,
            new BlockPos(scanner),
            SoundEvents.BLOCK_NOTE_PLING,
            SoundCategory.PLAYERS,
            CommonMod.getConfig().itemConfigs.infectionScannerSoundVolume,
            pitch
        );
    }

    public static @Nullable EntityLivingBase findLookTarget(EntityPlayer player, World level) {
        Vec3d eyePos = McCompat.eyePosition(player);
        Vec3d lookVec = player.getLookVec();

        return level.getEntitiesWithinAABB(
            EntityLivingBase.class,
            new AxisAlignedBB(new BlockPos(player)).grow(4),
            e -> e != player && e.isEntityAlive() && player.canEntityBeSeen(e)
        )
            .stream()
            .filter(e -> {
                Vec3d toEntity = McCompat.eyePosition(e).subtract(eyePos).normalize();
                return toEntity.dotProduct(lookVec) > 0.85;
            })
            .min((a, b) -> {
                double dA = McCompat.lengthSqr(VecCompat.cross(McCompat.eyePosition(a).subtract(eyePos), lookVec));
                double dB = McCompat.lengthSqr(VecCompat.cross(McCompat.eyePosition(b).subtract(eyePos), lookVec));
                return Double.compare(dA, dB);
            })
            .orElse(null);
    }

    @SideOnly(Side.CLIENT)
    @Override
    public void addInformation(
        ItemStack stack,
        @Nullable World level,
        List<String> components,
        ITooltipFlag isAdvanced
    ) {
        components.add(
            TextFormatting.GRAY + I18n.format("item.ovomorphosis.infection_scanner.tooltip")
        );
        super.addInformation(stack, level, components, isAdvanced);
    }

    @Override
    public boolean shouldCauseReequipAnimation(ItemStack oldStack, ItemStack newStack, boolean slotChanged) {
        return slotChanged || oldStack.getItem() != newStack.getItem();
    }

    @Override
    public boolean isEnchantable(ItemStack stack) {
        return false;
    }

    private static boolean isScanning(ItemStack stack) {
        NBTTagCompound tag = stack.getTagCompound();
        return tag != null && tag.hasKey("ScanStart");
    }

    public static void setScannerModel(ItemStack stack, int customModelData) {
        if (customModelData <= 0) {
            NBTTagCompound tag = stack.getTagCompound();
            if (tag != null) {
                tag.removeTag(ModelStates.TAG);
                clearTagIfEmpty(stack);
            }
            return;
        }

        ItemCompat.getOrCreateTag(stack).setInteger(ModelStates.TAG, customModelData);
    }

    private static void clearScanTime(ItemStack stack) {
        NBTTagCompound tag = stack.getTagCompound();
        if (tag == null) {
            return;
        }
        tag.removeTag("ScanTime");
        clearTagIfEmpty(stack);
    }

    private static void clearTagIfEmpty(ItemStack stack) {
        NBTTagCompound tag = stack.getTagCompound();
        if (tag != null && tag.hasNoTags()) {
            stack.setTagCompound(null);
        }
    }
}
