package mod.azure.ovomorphosis.entities.runner;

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
import mod.azure.azurelib.hitbox.AzHitboxHolder;
import mod.azure.azurelib.hitbox.AzHitboxSet;
import mod.azure.azurelib.hitbox.AzHitboxes;
import mod.azure.azurelib.util.MoveAnalysis;
import mod.azure.azurelib.util.math.Mth;
import net.minecraft.block.Block;
import net.minecraft.entity.Entity;
import net.minecraft.entity.EntityLivingBase;
import net.minecraft.entity.IEntityLivingData;
import net.minecraft.entity.SharedMonsterAttributes;
import net.minecraft.entity.player.EntityPlayer;
import net.minecraft.nbt.NBTTagCompound;
import net.minecraft.network.datasync.DataParameter;
import net.minecraft.network.datasync.DataSerializers;
import net.minecraft.network.datasync.EntityDataManager;
import net.minecraft.util.DamageSource;
import net.minecraft.util.SoundEvent;
import net.minecraft.util.math.AxisAlignedBB;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Vec3d;
import net.minecraft.world.DifficultyInstance;
import net.minecraft.world.World;
import net.minecraft.world.WorldServer;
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
import mod.azure.ovomorphosis.registry.SoundRegistry;
import mod.azure.ovomorphosis.util.ClientAnimState;
import mod.azure.ovomorphosis.util.EntityCompat;
import mod.azure.ovomorphosis.util.Growable;

public class RunnerEntity extends AbstractAlienEntity implements Growable, AzHitboxHolder {

    private static final double MAX_CRAWL_SPEED = 0.24D;

    private static final AzHitboxSet HITBOXES = AlienHitboxes.runner();

    @Nullable
    private UUID hiveId;

    protected static final DataParameter<Float> GROWTH = EntityDataManager.createKey(
        RunnerEntity.class,
        DataSerializers.FLOAT
    );

    private static final double DORMANT_HEARING_RANGE = 12.0D;

    private static final DataParameter<Boolean> DORMANT = EntityDataManager.createKey(
        RunnerEntity.class,
        DataSerializers.BOOLEAN
    );

    private final XenomorphHostileTargetSelector<RunnerEntity> targetSelector;

    private final CortexRuntime<RunnerEntity, AiGoalType> brainRuntime;

    private final RunnerGoalPlanner goalPlanner = new RunnerGoalPlanner();

    public final RunnerAnimationDispatcher animationDispatcher;

    private float lastGrowthScale = 1.0F;

    @Nullable
    private EntityLivingBase lastPlannedTarget;

    private boolean damageReplanPending;

    public RunnerEntity(World level) {
        super(level, 0.9F, 1.75F);
        this.animationDispatcher = new RunnerAnimationDispatcher(this);
        this.moveAnalysis = new MoveAnalysis(this);
        this.targetSelector = new XenomorphHostileTargetSelector<>(
            CommonMod.getConfig().entityConfigs.runnerConfigs.runnerHostileRange
        );

        this.brainRuntime = new CortexRuntime<>(
            this,
            new TargetSensor<>(targetSelector, 4, TargetSensor.lineOfSight()),
            RunnerTree.create()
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

        if (
            this.isDormant()
                && this.getPositionVector().squareDistanceTo(investigatePos) > DORMANT_HEARING_RANGE
                    * DORMANT_HEARING_RANGE
        ) {
            return;
        }

        targetSelector.hearSound(investigatePos);
    }

    private static boolean isIgnoredSource(@Nullable Entity source) {
        if (TargetingUtils.isHiveAlly(source)) {
            return true;
        }
        return source instanceof EntityPlayer && (((EntityPlayer) source).isCreative() || ((EntityPlayer) source)
            .isSpectator());
    }

    @Override
    public boolean attackEntityFrom(DamageSource source, float amount) {
        boolean result = super.attackEntityFrom(source, amount);

        if (
            !result
                || this.world.isRemote
                || !(source.getTrueSource() instanceof EntityLivingBase)
                || isIgnoredSource(((EntityLivingBase) source.getTrueSource()))
        ) {
            return result;
        }

        EntityLivingBase attacker = (EntityLivingBase) source.getTrueSource();

        damageReplanPending = true;

        Blackboard blackboard = brainRuntime.getBlackboard();
        if (blackboard.get(CommonBlackboardKeys.TARGET) == null) {
            targetSelector.hearSound(attacker.getPositionVector());
            blackboard.set(CommonBlackboardKeys.LAST_SEEN_POS, new BlockPos(attacker));
            this.getLookHelper().setLookPositionWithEntity(attacker, 30.0F, 30.0F);
        }

        return result;
    }

    @Override
    public void onKillEntity(EntityLivingBase entity) {
        super.onKillEntity(entity);
        targetSelector.onTargetKilled();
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
        if (getHuntTarget() == null && TargetingUtils.validTarget(this).test(target)) {
            brainRuntime.getBlackboard().set(CommonBlackboardKeys.TARGET, target);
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
            }
            if (!this.isAIDisabled() && this.getGrowth() >= 600) {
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

    @Override
    public SoundEvent getDeathSound() {
        return SoundRegistry.XENOMORPH_DEATH;
    }

    public boolean isDormant() {
        return dataManager.get(DORMANT);
    }

    public void setDormant(boolean dormant) {
        dataManager.set(DORMANT, dormant);
    }

    @Override
    protected @Nullable SoundEvent getAmbientSound() {
        if (this.isDormant() || this.isHiding()) {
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
    public boolean attackEntityAsMob(Entity target) {
        this.heal(1.0833F);
        return target.attackEntityFrom(
            DamageSource.causeMobDamage(this),
            (float) this.getEntityAttribute(SharedMonsterAttributes.ATTACK_DAMAGE).getAttributeValue()
        );
    }

    @Override
    protected void applyEntityAttributes() {
        super.applyEntityAttributes();
        OvomorphosisConfig.EntityConfigs.RunnerConfigs config = CommonMod.getConfig().entityConfigs.runnerConfigs;
        this.getEntityAttribute(SharedMonsterAttributes.MAX_HEALTH).setBaseValue(config.runnerHealth);
        this.getEntityAttribute(SharedMonsterAttributes.ARMOR).setBaseValue(config.runnerArmor);
        this.getEntityAttribute(SharedMonsterAttributes.ARMOR_TOUGHNESS).setBaseValue(config.runnerArmorToughness);
        this.getEntityAttribute(SharedMonsterAttributes.KNOCKBACK_RESISTANCE).setBaseValue(config.runnerKnockbackRes);
        this.getEntityAttribute(SharedMonsterAttributes.FOLLOW_RANGE).setBaseValue(config.runnerHostileRange);
        this.getEntityAttribute(SharedMonsterAttributes.MOVEMENT_SPEED).setBaseValue(0.25D);
        this.getAttributeMap()
            .registerAttribute(SharedMonsterAttributes.ATTACK_DAMAGE)
            .setBaseValue(config.runnerAttackDamage);
    }

    @Override
    protected void entityInit() {
        super.entityInit();
        this.dataManager.register(GROWTH, 0.0F);
        this.dataManager.register(DORMANT, false);
    }

    @Override
    public void writeEntityToNBT(NBTTagCompound tag) {
        super.writeEntityToNBT(tag);
        tag.setFloat("growth", getGrowth());
        if (hiveId != null) {
            tag.setUniqueId("HiveId", hiveId);
        }
    }

    @Override
    public void readEntityFromNBT(NBTTagCompound tag) {
        super.readEntityFromNBT(tag);
        this.setGrowth(tag.getFloat("growth"));
        this.setNoGravity(false);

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
    protected boolean canBreakOutOfSuffocation() {
        return true;
    }

    @Override
    protected boolean canBeRidden(Entity vehicle) {
        return false;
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

    private void tickGoalPlanner() {
        Blackboard blackboard = brainRuntime.getBlackboard();
        CooldownTracker cooldowns = brainRuntime.getCooldowns();

        int currentTick = (int) this.world.getTotalWorldTime();

        @SuppressWarnings("unchecked")
        PlannedGoal<RunnerEntity, AiGoalType> activeGoal = (PlannedGoal<RunnerEntity, AiGoalType>) blackboard.get(
            CommonBlackboardKeys.ACTIVE_GOAL
        );

        AiGoalType goalType = activeGoal != null ? activeGoal.type() : AiGoalType.NONE;
        boolean isPassive;
        switch (goalType) {
            case WANDER:
            case NONE:
            case EXPAND_HIVE:
            case KILL_LIGHTS:
            case SEEK_DARKNESS:
            case INVESTIGATE:
            case AMBUSH_FROM_DARKNESS:
            case RAID:
            case MIGRATE:
                isPassive = true;
                break;
            default:
                isPassive = false;
                break;
        }

        EntityLivingBase target = blackboard.get(CommonBlackboardKeys.TARGET);
        boolean huntSuppressed = GoalFailureCooldowns.getOrCreate(blackboard)
            .isSuppressed(AiGoalType.HUNT_TARGET, currentTick);

        boolean newTarget = target != null && target != lastPlannedTarget;
        boolean reactiveReplan = (isPassive && newTarget && !huntSuppressed) || damageReplanPending;

        GoalUrgency preplanUrgency = EmergencyDetector.detectPreplanUrgency(this, EmergencyDetector.defaultProbes());

        if (!reactiveReplan && preplanUrgency == null && cooldowns.isOnCooldown(CommonBlackboardKeys.GOAL_REPLAN))
            return;

        if (!reactiveReplan && !GoalExecutor.shouldReplan(blackboard, currentTick, preplanUrgency, this))
            return;

        damageReplanPending = false;
        lastPlannedTarget = target;
        cooldowns.set(CommonBlackboardKeys.GOAL_REPLAN, 20);
        PlannedGoal<RunnerEntity, AiGoalType> newGoal = goalPlanner.chooseGoal(this, blackboard, cooldowns);

        GoalExecutor.apply(this, blackboard, newGoal);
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
            case CRAWLING:
                animationDispatcher.clientCrawling();
                break;
            case CRAWL_HOLD:
                animationDispatcher.clientCrawlHold();
                break;
            case SLEEP:
                animationDispatcher.clientSleep();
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
        if (EntityCompat.isDying(this) || this.getHealth() <= 0) {
            playAnimation(this.isWrithing() ? ClientAnimState.BURNING_DEATH : ClientAnimState.DEATH);
            return;
        }

        if (this.getGrowth() < 600) {
            animationDispatcher.clientChrysalispose();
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

        if (this.isDormant()) {
            playAnimation(ClientAnimState.SLEEP);
            return;
        }

        if (moveAnalysis.isMoving()) {
            if (this.isCompact()) {
                playAnimation(ClientAnimState.CRAWLING);
            } else if (EntityCompat.isAggressive(this) && !this.isSwingInProgress) {
                playAnimation(ClientAnimState.RUN);
            } else {
                playAnimation(ClientAnimState.WALK);
            }

            return;
        }

        playAnimation(this.isCompact() ? ClientAnimState.CRAWL_HOLD : ClientAnimState.IDLE);
    }

}
