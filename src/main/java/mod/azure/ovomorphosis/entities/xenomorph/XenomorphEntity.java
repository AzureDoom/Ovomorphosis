package mod.azure.ovomorphosis.entities.xenomorph;

import com.azure.azurecortex.api.blackboard.Blackboard;
import com.azure.azurecortex.api.blackboard.CommonBlackboardKeys;
import com.azure.azurecortex.api.goal.GoalUrgency;
import com.azure.azurecortex.goap.EmergencyDetector;
import com.azure.azurecortex.goap.GoalExecutor;
import com.azure.azurecortex.goap.GoalFailureCooldowns;
import com.azure.azurecortex.goap.PlannedGoal;
import com.azure.azurecortex.runtime.CooldownTracker;
import com.azure.azurecortex.runtime.CortexRuntime;
import com.azure.azurecortex.sensing.TargetSensor;
import com.azure.azurecortex.util.McCompat;
import mod.azure.azurelib.hitbox.AzHitboxHolder;
import mod.azure.azurelib.hitbox.AzHitboxSet;
import mod.azure.azurelib.hitbox.AzHitboxes;
import mod.azure.azurelib.util.MoveAnalysis;
import mod.azure.azurelib.util.math.Mth;
import net.minecraft.block.Block;
import net.minecraft.entity.Entity;
import net.minecraft.entity.EntityLiving;
import net.minecraft.entity.EntityLivingBase;
import net.minecraft.entity.IEntityLivingData;
import net.minecraft.entity.SharedMonsterAttributes;
import net.minecraft.entity.item.EntityItem;
import net.minecraft.entity.player.EntityPlayer;
import net.minecraft.init.MobEffects;
import net.minecraft.init.SoundEvents;
import net.minecraft.inventory.EntityEquipmentSlot;
import net.minecraft.inventory.InventoryBasic;
import net.minecraft.item.ItemStack;
import net.minecraft.nbt.NBTTagCompound;
import net.minecraft.network.datasync.DataParameter;
import net.minecraft.network.datasync.DataSerializers;
import net.minecraft.network.datasync.EntityDataManager;
import net.minecraft.potion.PotionEffect;
import net.minecraft.util.DamageSource;
import net.minecraft.util.SoundEvent;
import net.minecraft.util.math.AxisAlignedBB;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Vec3d;
import net.minecraft.world.DifficultyInstance;
import net.minecraft.world.World;
import net.minecraft.world.WorldServer;
import net.minecraftforge.common.util.Constants;
import net.minecraftforge.fml.relauncher.Side;
import net.minecraftforge.fml.relauncher.SideOnly;

import java.util.UUID;
import javax.annotation.Nullable;

import mod.azure.ovomorphosis.CommonMod;
import mod.azure.ovomorphosis.ai.core.AiKeys;
import mod.azure.ovomorphosis.ai.crawl.SurfaceNavigator;
import mod.azure.ovomorphosis.ai.goap.*;
import mod.azure.ovomorphosis.ai.goap.AiGoalType;
import mod.azure.ovomorphosis.ai.util.*;
import mod.azure.ovomorphosis.ai.util.GunfireAlarm;
import mod.azure.ovomorphosis.ai.util.HiveMemory;
import mod.azure.ovomorphosis.ai.util.NoiseKind;
import mod.azure.ovomorphosis.config.OvomorphosisConfig;
import mod.azure.ovomorphosis.data.OvomorphosisSavedData;
import mod.azure.ovomorphosis.entities.AbstractAlienEntity;
import mod.azure.ovomorphosis.entities.AlienHitboxes;
import mod.azure.ovomorphosis.entities.CargoCarrier;
import mod.azure.ovomorphosis.entities.struggle.Struggle;
import mod.azure.ovomorphosis.registry.SoundRegistry;
import mod.azure.ovomorphosis.util.ClientAnimState;
import mod.azure.ovomorphosis.util.EntityCompat;
import mod.azure.ovomorphosis.util.Growable;
import mod.azure.ovomorphosis.util.InventoryCompat;
import mod.azure.ovomorphosis.util.VecCompat;

public class XenomorphEntity extends AbstractAlienEntity implements Growable, AzHitboxHolder, CargoCarrier {

    private static final double MAX_CRAWL_SPEED = 0.24D;

    private static final AzHitboxSet HITBOXES = AlienHitboxes.drone();

    private final InventoryBasic cargo = new InventoryBasic("ovomorphosis.cargo", false, 27);

    @Nullable
    private UUID hiveId;

    protected static final DataParameter<Float> GROWTH = EntityDataManager.createKey(
        XenomorphEntity.class,
        DataSerializers.FLOAT
    );

    protected static final DataParameter<Boolean> IS_EXECUTION = EntityDataManager.createKey(
        XenomorphEntity.class,
        DataSerializers.BOOLEAN
    );

    private static final DataParameter<Float> STRUGGLE_PROGRESS = EntityDataManager.createKey(
        XenomorphEntity.class,
        DataSerializers.FLOAT
    );

    private static final float NOT_STRUGGLING = -1.0F;

    private static final int STAGGER_TICKS = 60;

    private static final int ESCAPEE_SAFE_TICKS = 300;

    private @Nullable Struggle struggle;

    private int staggerTicks;

    private final XenomorphHostileTargetSelector<XenomorphEntity> targetSelector;

    private final CortexRuntime<XenomorphEntity, AiGoalType> brainRuntime;

    private final XenomorphGoalPlanner goalPlanner = new XenomorphGoalPlanner();

    public final XenomorphAnimationDispatcher animationDispatcher;

    private float lastGrowthScale = 1.0F;

    public XenomorphEntity(World level) {
        super(level, 0.9F, 2.9F);
        this.animationDispatcher = new XenomorphAnimationDispatcher(this);
        this.moveAnalysis = new MoveAnalysis(this);
        this.targetSelector = new XenomorphHostileTargetSelector<>(
            CommonMod.getConfig().entityConfigs.xenomorphConfigs.xenoHostileRange
        );

        this.brainRuntime = new CortexRuntime<>(
            this,
            new TargetSensor<>(targetSelector, 4, TargetSensor.lineOfSight()),
            XenomorphTree.create()
        );
    }

    @Override
    public AzHitboxSet getHitboxSet() {
        return HITBOXES;
    }

    @SideOnly(Side.CLIENT)
    @Override
    public AxisAlignedBB getRenderBoundingBox() {
        return AzHitboxes.getCullingBox(this, super.getRenderBoundingBox());
    }

    @Override
    public void hearSound(NoiseKind kind, @Nullable Entity source, Vec3d position) {
        if (EntityCompat.isDying(this) || this.isHiding() && !kind.wakesHiding()) {
            return;
        }

        if (kind == NoiseKind.SHOT && GunfireAlarm.isMuffled(source, this)) {
            return;
        }

        if (TargetingUtils.isAmbientWildlife(source) || TargetingUtils.isHiveAlly(source)) {
            return;
        }

        if (
            source instanceof EntityPlayer && (((EntityPlayer) source).isCreative() || ((EntityPlayer) source)
                .isSpectator())
        ) {
            return;
        }

        Vec3d investigatePos = source != null ? source.getPositionVector() : position;

        targetSelector.hearSound(investigatePos);
    }

    @Override
    public void onKillEntity(EntityLivingBase entity) {
        super.onKillEntity(entity);
        targetSelector.onTargetKilled();
    }

    @Override
    public void onUpdate() {
        super.onUpdate();
        if (!this.world.isRemote) {
            if (this.world instanceof WorldServer) {
                WorldServer serverLevel = (WorldServer) this.world;
                HiveMemory hiveMemory = brainRuntime.getBlackboard().get(AiKeys.HIVE_MEMORY);

                if (
                    hiveMemory == null || hiveMemory.isAbandoned()
                        || this.ticksExisted % 100 == 0 && isHiveGone(serverLevel)
                ) {
                    ensureHiveAssignment(serverLevel);
                }

                if (hiveMemory != null && this.isEntityAlive() && !this.isAIDisabled()) {
                    hiveMemory.raid().update(serverLevel, hiveMemory);
                }
            }
            tickStruggle();

            if (staggerTicks > 0) {
                staggerTicks--;
                tickSurfaceNavigation();
            } else if (!this.isAIDisabled()) {
                tickGoalPlanner();
                brainRuntime.tick();
                tickSurfaceNavigation();
            }
            if (this.isEntityAlive()) {
                grow(this, 1);
            }
        }
    }

    public void updateScaleFromGrowth() {
        float newScale = this.getGrowthScale();

        if (Math.abs(this.lastGrowthScale - newScale) > 0.001F) {
            this.lastGrowthScale = newScale;
            this.refreshDimensions();
        }
    }

    public float getGrowthScale() {
        return Mth.clamp(
            0.5F + ((this.getGrowth() / this.getMaxGrowth()) * 0.5F),
            0.5F,
            1.0F
        );
    }

    private void tickStruggle() {
        if (
            !CommonMod.getConfig().playersCanStruggle || !(EntityCompat.getFirstPassenger(this) instanceof EntityPlayer)
        ) {
            struggle = null;
            dataManager.set(STRUGGLE_PROGRESS, NOT_STRUGGLING);
            return;
        }

        EntityPlayer player = (EntityPlayer) EntityCompat.getFirstPassenger(this);

        if (struggle == null || struggle.getVictim() != player) {
            struggle = new Struggle(this, player);
        }

        if (struggle.tick()) {
            struggle = null;
            dataManager.set(STRUGGLE_PROGRESS, NOT_STRUGGLING);
            loseGrip(player);
            return;
        }

        dataManager.set(STRUGGLE_PROGRESS, struggle.getProgress());
    }

    private void loseGrip(EntityPlayer player) {
        rememberEscape(player, ESCAPEE_SAFE_TICKS);
        staggerTicks = STAGGER_TICKS;
        EntityCompat.dismount(player);
        player.setPositionAndUpdate(this.posX, this.posY, this.posZ);
        player.setNoGravity(false);
        player.removePotionEffect(MobEffects.SLOWNESS);
        player.removePotionEffect(MobEffects.WEAKNESS);
        this.setIsExecuting(false);
        animationDispatcher.serverStopAttack();
        this.playSound(SoundRegistry.XENOMORPH_HURT, 1.0F, 0.8F);
    }

    @Override
    protected void onHurtBy(@Nullable Entity attacker, float amount) {
        if (struggle != null) {
            struggle.onMobHurt(attacker, amount);
        }
    }

    public float getStruggleProgress() {
        return dataManager.get(STRUGGLE_PROGRESS);
    }

    private void tickGoalPlanner() {
        Blackboard blackboard = brainRuntime.getBlackboard();
        CooldownTracker cooldowns = brainRuntime.getCooldowns();

        int currentTick = (int) this.world.getTotalWorldTime();

        @SuppressWarnings("unchecked")
        PlannedGoal<XenomorphEntity, AiGoalType> activeGoal = (PlannedGoal<XenomorphEntity, AiGoalType>) blackboard.get(
            CommonBlackboardKeys.ACTIVE_GOAL
        );

        AiGoalType goalType = activeGoal != null ? activeGoal.type() : AiGoalType.NONE;
        boolean isPassive = goalType == AiGoalType.WANDER
            || goalType == AiGoalType.NONE
            || goalType == AiGoalType.EXPAND_HIVE
            || goalType == AiGoalType.KILL_LIGHTS
            || goalType == AiGoalType.RAID
            || goalType == AiGoalType.MIGRATE;

        boolean huntSuppressed = GoalFailureCooldowns.getOrCreate(blackboard)
            .isSuppressed(AiGoalType.HUNT_TARGET, currentTick);
        boolean reactiveReplan = isPassive && blackboard.has(CommonBlackboardKeys.TARGET) && !huntSuppressed;

        GoalUrgency preplanUrgency = EmergencyDetector.detectPreplanUrgency(this, EmergencyDetector.defaultProbes());

        if (!reactiveReplan && preplanUrgency == null && cooldowns.isOnCooldown(CommonBlackboardKeys.GOAL_REPLAN))
            return;

        if (!reactiveReplan && !GoalExecutor.shouldReplan(blackboard, currentTick, preplanUrgency, this))
            return;

        cooldowns.set(CommonBlackboardKeys.GOAL_REPLAN, 20);
        PlannedGoal<XenomorphEntity, AiGoalType> newGoal = goalPlanner.chooseGoal(this, blackboard, cooldowns);

        GoalExecutor.apply(this, blackboard, newGoal);
    }

    @Override
    public SoundEvent getDeathSound() {
        return SoundRegistry.XENOMORPH_DEATH;
    }

    @Override
    protected @Nullable SoundEvent getAmbientSound() {
        if (this.isHiding()) {
            return null;
        }
        return SoundRegistry.XENOMORPH_IDLE;
    }

    @Override
    protected SoundEvent getHurtSound(DamageSource damageSourceIn) {
        return SoundRegistry.XENOMORPH_HURT;
    }

    @Override
    protected void playStepSound(BlockPos pos, Block blockIn) {}

    @Override
    public void onSpawnedFromEgg() {
        setGrowth(1200);
    }

    @Override
    public @Nullable IEntityLivingData onInitialSpawn(
        DifficultyInstance difficulty,
        @Nullable IEntityLivingData livingData
    ) {
        if (this.world instanceof WorldServer) {
            WorldServer serverLevel = (WorldServer) this.world;
            ensureHiveAssignment(serverLevel);
        }

        return super.onInitialSpawn(difficulty, livingData);
    }

    @Override
    public float getGrowth() {
        return dataManager.get(GROWTH);
    }

    @Override
    public void setGrowth(float growth) {
        dataManager.set(GROWTH, growth);
        this.updateScaleFromGrowth();
    }

    @Override
    public float getMaxGrowth() {
        return 1200;
    }

    @Override
    public EntityLivingBase growInto() {
        return null;
    }

    @Override
    protected void applyEntityAttributes() {
        super.applyEntityAttributes();
        OvomorphosisConfig.EntityConfigs.XenomorphConfigs config = CommonMod.getConfig().entityConfigs.xenomorphConfigs;
        this.getEntityAttribute(SharedMonsterAttributes.MAX_HEALTH).setBaseValue(config.xenoHealth);
        this.getEntityAttribute(SharedMonsterAttributes.ARMOR).setBaseValue(config.xenoArmor);
        this.getEntityAttribute(SharedMonsterAttributes.ARMOR_TOUGHNESS).setBaseValue(config.xenoArmorToughness);
        this.getEntityAttribute(SharedMonsterAttributes.KNOCKBACK_RESISTANCE).setBaseValue(config.xenoKnockbackRes);
        this.getEntityAttribute(SharedMonsterAttributes.FOLLOW_RANGE).setBaseValue(config.xenoHostileRange);
        this.getEntityAttribute(SharedMonsterAttributes.MOVEMENT_SPEED).setBaseValue(0.25D);
        this.getAttributeMap()
            .registerAttribute(SharedMonsterAttributes.ATTACK_DAMAGE)
            .setBaseValue(config.xenoAttackDamage);
    }

    @Override
    protected void entityInit() {
        super.entityInit();
        this.dataManager.register(GROWTH, 0.0F);
        this.dataManager.register(IS_EXECUTION, false);
        this.dataManager.register(STRUGGLE_PROGRESS, NOT_STRUGGLING);
    }

    @Override
    public void writeEntityToNBT(NBTTagCompound tag) {
        super.writeEntityToNBT(tag);
        tag.setFloat("growth", getGrowth());
        tag.setBoolean("isExecuting", this.isExecuting());
        tag.setTag("Cargo", InventoryCompat.save(cargo));

        if (hiveId != null) {
            tag.setUniqueId("HiveId", hiveId);
        }
    }

    @Override
    public void readEntityFromNBT(NBTTagCompound tag) {
        super.readEntityFromNBT(tag);
        this.setGrowth(tag.getFloat("growth"));
        this.setIsExecuting(tag.getBoolean("isExecuting"));
        this.setNoGravity(false);
        InventoryCompat.load(cargo, tag.getTagList("Cargo", Constants.NBT.TAG_COMPOUND));

        if (tag.hasUniqueId("HiveId")) {
            this.hiveId = tag.getUniqueId("HiveId");
        } else {
            this.hiveId = null;
        }

        if (this.world instanceof WorldServer) {
            WorldServer serverLevel = (WorldServer) this.world;
            ensureHiveAssignment(serverLevel);
        }
    }

    @Override
    protected boolean canBeRidden(Entity vehicle) {
        return false;
    }

    @Override
    public void updatePassenger(Entity entity) {
        if (!this.isPassenger(entity)) {
            return;
        }

        if (!(entity instanceof EntityLivingBase)) {
            return;
        }

        EntityLivingBase mob = (EntityLivingBase) entity;

        if (this.ticksExisted % 20 == 0) {
            mob.addPotionEffect(new PotionEffect(MobEffects.SLOWNESS, 40, 100, true, true));
            mob.addPotionEffect(new PotionEffect(MobEffects.WEAKNESS, 40, 1, true, true));
        }

        float radians = this.renderYawOffset * ((float) Math.PI / 180.0F);
        float sin = Mth.sin(radians);
        float cos = Mth.cos(radians);

        boolean executing = this.isExecuting();
        boolean smallMob = mob.height < 1.4F;

        if (this.isClinging()) {
            positionCarriedVictim(mob);
            return;
        }

        float xzOffset = -0.95F;

        float yOffset = executing
            ? smallMob ? 1.145F : 0.745F
            : smallMob ? 0.445F : 0.145F;

        mob.setPosition(this.posX + (xzOffset * sin), this.posY + yOffset, this.posZ - (xzOffset * cos));

        mob.renderYawOffset = this.renderYawOffset;
        mob.setAIMoveSpeed(0);
    }

    private void positionCarriedVictim(EntityLivingBase victim) {
        Vec3d normal = VecCompat.normal(this.getAttachFace()).scale(-1.0D);
        Vec3d forward = VecCompat.toVec3d(this.getCrawlForward());
        Vec3d center = this.getPositionVector()
            .addVector(0.0D, this.getCrawlHalf(), 0.0D)
            .add(forward.scale(0.95D))
            .add(normal.scale(0.2D));

        victim.setPosition(center.x, center.y - victim.height * 0.5D, center.z);
        victim.renderYawOffset = this.renderYawOffset;
        victim.setAIMoveSpeed(0);
    }

    @Override
    public float getBodyScale() {
        return EntityCompat.getScale(this) * this.getGrowthScale();
    }

    @Override
    public double getMaxCrawlSpeed() {
        return MAX_CRAWL_SPEED;
    }

    @Override
    public void hearNoise(Vec3d source) {
        targetSelector.hearSound(source);
    }

    @Override
    protected @Nullable HiveMemory getHive() {
        return brainRuntime.getBlackboard().get(AiKeys.HIVE_MEMORY);
    }

    @Override
    public boolean canJoinPack() {
        return this.isEntityAlive() && !this.isAIDisabled() && this.getPassengers().isEmpty()
            && this.getGrowth() >= this.getMaxGrowth() * 0.5F;
    }

    @Override
    public @Nullable EntityLivingBase getHuntTarget() {
        return brainRuntime.getBlackboard().get(CommonBlackboardKeys.TARGET);
    }

    @Override
    public void answerCall(EntityLivingBase target) {
        Blackboard blackboard = brainRuntime.getBlackboard();

        if (
            getHuntTarget() == null && TargetingUtils.validTarget(this).test(target)
                && XenomorphHostileTargetSelector.isWorthHunting(this, blackboard, target)
        ) {
            blackboard.set(CommonBlackboardKeys.TARGET, target);
        }
    }

    @Override
    public boolean canOpenDoors() {
        return CommonMod.getConfig().aliensOpenDoors;
    }

    @Override
    public boolean canClimbSurfaces() {
        return true;
    }

    @Override
    public boolean canLeapBetweenSurfaces() {
        return getPassengers().isEmpty();
    }

    @Override
    public void onSurfaceLeap(SurfaceNavigator.LeapPhase phase) {
        switch (phase) {
            case CROUCH:
                animationDispatcher.serverWindUp();
                break;
            case FLIGHT:
                animationDispatcher.serverInAir();
                break;
            case NONE:
                animationDispatcher.serverStopAttack();
                break;
        }
    }

    @Override
    public boolean attackEntityAsMob(Entity target) {
        if (
            CommonMod.getConfig().entityConfigs.xenomorphConfigs.enableXenomorphItemSlap &&
                target instanceof EntityLivingBase
                && !this.world.isRemote
                && this.getRNG().nextInt(100) < 5
        ) {
            EntityLivingBase livingEntity = (EntityLivingBase) target;
            disarmTarget(livingEntity);
        }

        this.heal(1.0833F);
        return target.attackEntityFrom(
            DamageSource.causeMobDamage(this),
            (float) this.getEntityAttribute(SharedMonsterAttributes.ATTACK_DAMAGE).getAttributeValue()
        );
    }

    @Override
    public InventoryBasic getCargo() {
        return cargo;
    }

    @Override
    public void dropEquipment(boolean wasRecentlyHit, int lootingModifier) {
        super.dropEquipment(wasRecentlyHit, lootingModifier);

        for (ItemStack stack : InventoryCompat.removeAll(cargo)) {
            Block.spawnAsEntity(this.world, new BlockPos(this), stack);
        }
    }

    private boolean isHiveGone(WorldServer level) {
        return hiveId == null || OvomorphosisSavedData.findHiveById(level, hiveId) == null;
    }

    private void bindToHive(HiveMemory hive) {
        this.hiveId = hive.getHiveId();

        brainRuntime.getBlackboard()
            .set(
                AiKeys.HIVE_MEMORY,
                hive
            );
    }

    private void ensureHiveAssignment(WorldServer level) {
        if (hiveId != null) {
            HiveMemory existing =
                OvomorphosisSavedData.findHiveById(
                    level,
                    hiveId
                );

            if (existing != null) {
                bindToHive(existing);
                return;
            }
        }

        HiveMemory hive =
            OvomorphosisSavedData.getOrCreateHive(
                level,
                new BlockPos(this),
                this
            );

        bindToHive(hive);
    }

    private void disarmTarget(EntityLivingBase livingEntity) {
        if (livingEntity instanceof EntityPlayer) {
            EntityPlayer player = (EntityPlayer) livingEntity;
            ItemStack selectedItem = player.inventory.getCurrentItem();

            if (!selectedItem.isEmpty()) {
                player.dropItem(selectedItem, false);
                player.inventory.setInventorySlotContents(player.inventory.currentItem, ItemStack.EMPTY);
            }
        } else if (livingEntity instanceof EntityLiving) {
            EntityLiving mob = (EntityLiving) livingEntity;
            ItemStack mainHandItem = mob.getHeldItemMainhand();

            if (!mainHandItem.isEmpty()) {
                this.drop(mob, mainHandItem);
                mob.setItemStackToSlot(EntityEquipmentSlot.MAINHAND, ItemStack.EMPTY);
            }
        }

        livingEntity.playSound(SoundEvents.ENTITY_ITEMFRAME_REMOVE_ITEM, 1.0F, 1.0F);
    }

    public void drop(EntityLivingBase target, ItemStack itemStack) {
        if (itemStack.isEmpty()) {
            return;
        }

        World level = target.world;

        double spawnX = target.posX;
        double spawnY = (target.posY + target.getEyeHeight()) - 0.3D;
        double spawnZ = target.posZ;

        EntityItem droppedItem = new EntityItem(level, spawnX, spawnY, spawnZ, itemStack);
        droppedItem.setPickupDelay(40);

        float pitchRadians = this.rotationPitch * ((float) Math.PI / 180F);
        float yawRadians = this.rotationYaw * ((float) Math.PI / 180F);

        float pitchSin = Mth.sin(pitchRadians);
        float pitchCos = Mth.cos(pitchRadians);
        float yawSin = Mth.sin(yawRadians);
        float yawCos = Mth.cos(yawRadians);

        float randomAngle = this.rand.nextFloat() * ((float) Math.PI * 2F);
        float randomSpread = 0.02F * this.rand.nextFloat();

        double velocityX = (-yawSin * pitchCos * 0.3F) + Math.cos(randomAngle) * randomSpread;
        float velocityY = (-pitchSin * 0.3F) + 0.01F;
        double velocityZ = (yawCos * pitchCos * 0.3F) + Math.sin(randomAngle) * randomSpread;

        McCompat.setMotion(droppedItem, velocityX, velocityY, velocityZ);

        level.spawnEntity(droppedItem);
    }

    @Override
    protected int getDeathDuration() {
        return 120;
    }

    @Override
    public boolean isWrithing() {
        return this.isEntityAlive() && this.isBurning() && this.isFireHardened();
    }

    public void joinHive(HiveMemory hive) {
        bindToHive(hive);
    }

    public boolean isExecuting() {
        return dataManager.get(IS_EXECUTION);
    }

    public void setIsExecuting(boolean isExecuting) {
        dataManager.set(IS_EXECUTION, isExecuting);
    }

    private void playAnimation(ClientAnimState next) {
        if (currentClientAnim == next) {
            return;
        }

        currentClientAnim = next;

        switch (next) {
            case DEATH:
                animationDispatcher.clientDeath();
                break;
            case WALK:
                animationDispatcher.clientWalk();
                break;
            case RUN:
                animationDispatcher.clientRun();
                break;
            case IDLE:
                animationDispatcher.clientIdle();
                break;
            case LOOK:
                animationDispatcher.clientIdle2();
                break;
            case CRAWLING:
                animationDispatcher.clientCrawling();
                break;
            case CRAWL_HOLD:
                animationDispatcher.clientCrawlHold();
                break;
            case CARRYING:
                animationDispatcher.serverCarry();
                break;
            case SWIMMING:
                animationDispatcher.clientSwim();
                break;
            case HIDING:
                animationDispatcher.clientHide();
                break;
            case BURNING:
                animationDispatcher.clientBurning();
                break;
            case BURNING_DEATH:
                animationDispatcher.clientBurningDeath();
                break;
        }
    }

    public void updateAnimations() {
        boolean newEntityTick = this.ticksExisted != lastAnimationTick;

        if (newEntityTick) {
            lastAnimationTick = this.ticksExisted;
        }

        if (EntityCompat.isDying(this) || this.getHealth() <= 0) {
            boolean diedBurning = currentClientAnim == ClientAnimState.BURNING
                || currentClientAnim == ClientAnimState.BURNING_DEATH;
            playAnimation(diedBurning ? ClientAnimState.BURNING_DEATH : ClientAnimState.DEATH);
            return;
        }

        if (this.isInWater()) {
            playAnimation(ClientAnimState.SWIMMING);
            return;
        }

        if (this.isWrithing() && !this.isClinging()) {
            playAnimation(ClientAnimState.BURNING);
            return;
        }

        if (this.isHiding()) {
            playAnimation(ClientAnimState.HIDING);
            return;
        }

        if (moveAnalysis.isMoving()) {
            if (newEntityTick) {
                lookTicks = 0;
            }

            if (this.isCompact()) {
                playAnimation(ClientAnimState.CRAWLING);
            } else if (EntityCompat.isAggressive(this) && !this.isSwingInProgress) {
                playAnimation(ClientAnimState.RUN);
            } else {
                playAnimation(ClientAnimState.WALK);
            }

            return;
        }

        if (this.isCompact()) {
            playAnimation(ClientAnimState.CRAWL_HOLD);
            return;
        }

        if (lookTicks > 0) {
            if (newEntityTick) {
                lookTicks--;
            }

            playAnimation(ClientAnimState.LOOK);
            return;
        }

        if (lookCooldown > 0) {
            if (newEntityTick) {
                lookCooldown--;
            }

            playAnimation(ClientAnimState.IDLE);
            return;
        }

        if (this.getRNG().nextDouble() < 0.15) {
            lookTicks = 80;
            lookCooldown = 120;
            playAnimation(ClientAnimState.LOOK);
            return;
        }

        lookCooldown = 120;
        playAnimation(ClientAnimState.IDLE);
    }

    @Override
    protected boolean canBreakOutOfSuffocation() {
        return true;
    }

}
