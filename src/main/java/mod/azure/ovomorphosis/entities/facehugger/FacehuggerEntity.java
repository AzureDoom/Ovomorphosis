package mod.azure.ovomorphosis.entities.facehugger;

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
import net.minecraft.block.Block;
import net.minecraft.entity.Entity;
import net.minecraft.entity.EntityLivingBase;
import net.minecraft.entity.SharedMonsterAttributes;
import net.minecraft.entity.passive.EntityAnimal;
import net.minecraft.entity.player.EntityPlayer;
import net.minecraft.entity.player.EntityPlayerMP;
import net.minecraft.init.MobEffects;
import net.minecraft.nbt.NBTTagCompound;
import net.minecraft.network.datasync.DataParameter;
import net.minecraft.network.datasync.DataSerializers;
import net.minecraft.network.datasync.EntityDataManager;
import net.minecraft.network.play.server.SPacketSetPassengers;
import net.minecraft.potion.PotionEffect;
import net.minecraft.util.DamageSource;
import net.minecraft.util.SoundEvent;
import net.minecraft.util.math.AxisAlignedBB;
import net.minecraft.util.math.BlockPos;
import net.minecraft.world.World;
import net.minecraftforge.fml.relauncher.Side;
import net.minecraftforge.fml.relauncher.SideOnly;

import mod.azure.ovomorphosis.CommonMod;
import mod.azure.ovomorphosis.ai.goap.AiGoalType;
import mod.azure.ovomorphosis.ai.util.FacehuggerHostileTargetSelector;
import mod.azure.ovomorphosis.client.facehugger.EntityHeadData;
import mod.azure.ovomorphosis.config.OvomorphosisConfig;
import mod.azure.ovomorphosis.entities.AbstractAlienEntity;
import mod.azure.ovomorphosis.entities.AlienHitboxes;
import mod.azure.ovomorphosis.registry.SoundRegistry;
import mod.azure.ovomorphosis.util.ClientAnimState;
import mod.azure.ovomorphosis.util.EntityCompat;
import mod.azure.ovomorphosis.util.ModTags;

public class FacehuggerEntity extends AbstractAlienEntity implements AzHitboxHolder {

    private static final AzHitboxSet HITBOXES = AlienHitboxes.facehugger();

    private static final DataParameter<Boolean> IS_WINDING_UP =
        EntityDataManager.createKey(FacehuggerEntity.class, DataSerializers.BOOLEAN);

    private static final DataParameter<Boolean> IS_INFERTILE = EntityDataManager.createKey(
        FacehuggerEntity.class,
        DataSerializers.BOOLEAN
    );

    private static final DataParameter<Boolean> IS_EMERGING = EntityDataManager.createKey(
        FacehuggerEntity.class,
        DataSerializers.BOOLEAN
    );

    private static final int EMERGE_TICKS = 10;

    private final CortexRuntime<FacehuggerEntity, AiGoalType> brainRuntime;

    public final FacehuggerAnimationDispatcher animationDispatcher;

    private final FacehuggerHostileTargetSelector<FacehuggerEntity> targetSelector;

    private final FacehuggerGoalPlanner goalPlanner = new FacehuggerGoalPlanner();

    private boolean leapJustFailed = false;

    private int regenCooldown = 0;

    private int emergeTicks = 0;

    public FacehuggerEntity(World level) {
        super(level, 0.95F, 0.3F);
        this.animationDispatcher = new FacehuggerAnimationDispatcher(this);
        this.moveAnalysis = new MoveAnalysis(this);
        this.targetSelector = new FacehuggerHostileTargetSelector<>(32);

        this.brainRuntime = new CortexRuntime<>(
            this,
            new TargetSensor<>(targetSelector, 2, TargetSensor.lineOfSight()),
            FacehuggerTree.create()
        );
    }

    public void beginEmerging() {
        emergeTicks = EMERGE_TICKS;
        this.dataManager.set(IS_EMERGING, true);
    }

    public boolean isEmerging() {
        return this.dataManager.get(IS_EMERGING);
    }

    private boolean tickEmerging() {
        if (!isEmerging()) {
            return false;
        }

        if (--emergeTicks <= 0) {
            this.dataManager.set(IS_EMERGING, false);
        }

        return true;
    }

    public boolean isWindingUp() {
        return this.dataManager.get(IS_WINDING_UP);
    }

    public void setWindingUp(boolean windingUp) {
        this.dataManager.set(IS_WINDING_UP, windingUp);
    }

    @Override
    public boolean canClimbSurfaces() {
        return true;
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
    public void onUpdate() {
        super.onUpdate();
        moveAnalysis.update();

        if (!this.world.isRemote) {
            tickPassiveRegen();

            if (!tickEmerging()) {
                tickGoalPlanner();
                brainRuntime.tick();
                tickLeapRecovery();
                tickSurfaceNavigation();
            }
        }

        this.handleAttachmentToHost();

        if (isInfertile()) {
            this.onKillCommand();
        }
        if (
            this.world.isRemote && this.isAttachedToHost() && !this.isInfertile() && !EntityCompat.isDying(this)
        ) {
            animationDispatcher.clientFaceHug(isHuggingBigAnimal());
        }
        if (this.isAttachedToHost() && EntityCompat.isDying(this)) {
            EntityCompat.dismount(this);
        }
        if (this.isInfertile() || EntityCompat.isDying(this)) {
            if (this.isWrithing()) {
                animationDispatcher.clientBurningDeath();
            } else {
                animationDispatcher.clientDeath();
            }
        }
    }

    protected void tickGoalPlanner() {
        Blackboard blackboard = brainRuntime.getBlackboard();
        CooldownTracker cooldowns = brainRuntime.getCooldowns();

        int currentTick = (int) this.world.getTotalWorldTime();

        @SuppressWarnings("unchecked")
        PlannedGoal<FacehuggerEntity, AiGoalType> activeGoal = (PlannedGoal<FacehuggerEntity, AiGoalType>) blackboard
            .get(CommonBlackboardKeys.ACTIVE_GOAL);

        AiGoalType goalType = activeGoal != null ? activeGoal.type() : AiGoalType.NONE;
        boolean isPassive = goalType == AiGoalType.WANDER || goalType == AiGoalType.NONE;

        boolean infectSuppressed = GoalFailureCooldowns.getOrCreate(blackboard)
            .isSuppressed(AiGoalType.INFECT_HOST, currentTick);
        boolean reactiveReplan = isPassive && blackboard.has(CommonBlackboardKeys.TARGET) && !infectSuppressed;

        GoalUrgency preplanUrgency = EmergencyDetector.detectPreplanUrgency(this, EmergencyDetector.defaultProbes());

        if (!reactiveReplan && preplanUrgency == null && cooldowns.isOnCooldown(CommonBlackboardKeys.GOAL_REPLAN))
            return;

        if (!reactiveReplan && !GoalExecutor.shouldReplan(blackboard, currentTick, preplanUrgency, this))
            return;

        cooldowns.set(CommonBlackboardKeys.GOAL_REPLAN, 20);
        PlannedGoal<FacehuggerEntity, AiGoalType> newGoal = goalPlanner.chooseGoal(this, blackboard, cooldowns);
        GoalExecutor.apply(this, blackboard, newGoal);
    }

    private void tickLeapRecovery() {
        Blackboard blackboard = brainRuntime.getBlackboard();
        CooldownTracker cooldowns = brainRuntime.getCooldowns();

        @SuppressWarnings("unchecked")
        PlannedGoal<FacehuggerEntity, AiGoalType> activeGoal = (PlannedGoal<FacehuggerEntity, AiGoalType>) blackboard
            .get(CommonBlackboardKeys.ACTIVE_GOAL);
        if (activeGoal == null) {
            leapJustFailed = false;
            return;
        }

        AiGoalType goalType = activeGoal.type();
        if (goalType != AiGoalType.INFECT_HOST && goalType != AiGoalType.STALK_HOST) {
            leapJustFailed = false;
            return;
        }

        if (brainRuntime.getCurrentAction() == null && blackboard.has(CommonBlackboardKeys.TARGET)) {
            if (leapJustFailed) {
                leapJustFailed = false;
                cooldowns.set(CommonBlackboardKeys.GOAL_REPLAN, 0);
                PlannedGoal<FacehuggerEntity, AiGoalType> newGoal = goalPlanner.chooseGoal(this, blackboard, cooldowns);
                GoalExecutor.apply(this, blackboard, newGoal);
            } else {
                leapJustFailed = true;
            }
        } else {
            leapJustFailed = false;
        }
    }

    @Override
    public void onKillEntity(EntityLivingBase entity) {
        super.onKillEntity(entity);
        targetSelector.onTargetKilled();
    }

    @Override
    protected void applyEntityAttributes() {
        super.applyEntityAttributes();
        OvomorphosisConfig.EntityConfigs.FacehuggerConfigs config = CommonMod
            .getConfig().entityConfigs.facehuggerConfigs;
        this.getEntityAttribute(SharedMonsterAttributes.MAX_HEALTH).setBaseValue(config.facehuggerHealth);
        this.getEntityAttribute(SharedMonsterAttributes.ARMOR).setBaseValue(config.facehuggerArmor);
        this.getEntityAttribute(SharedMonsterAttributes.ARMOR_TOUGHNESS).setBaseValue(config.facehuggerArmorToughness);
        this.getEntityAttribute(SharedMonsterAttributes.KNOCKBACK_RESISTANCE)
            .setBaseValue(config.facehuggerKnockbackRes);
        this.getEntityAttribute(SharedMonsterAttributes.FOLLOW_RANGE).setBaseValue(32.0D);
        this.getEntityAttribute(SharedMonsterAttributes.MOVEMENT_SPEED).setBaseValue(0.25D);
    }

    @Override
    protected void entityInit() {
        super.entityInit();

        this.dataManager.register(IS_INFERTILE, false);
        this.dataManager.register(IS_WINDING_UP, false);
        this.dataManager.register(IS_EMERGING, false);
    }

    @Override
    public void writeEntityToNBT(NBTTagCompound nbt) {
        super.writeEntityToNBT(nbt);
        nbt.setBoolean("isInfertile", isInfertile());
    }

    @Override
    public void readEntityFromNBT(NBTTagCompound nbt) {
        super.readEntityFromNBT(nbt);
        if (nbt.hasKey("isInfertile"))
            setIsInfertile(nbt.getBoolean("isInfertile"));
    }

    @Override
    public SoundEvent getDeathSound() {
        return SoundRegistry.FACEHUGGER_DEATH;
    }

    @Override
    protected SoundEvent getAmbientSound() {
        return null;
    }

    @Override
    protected SoundEvent getHurtSound(DamageSource damageSourceIn) {
        return SoundRegistry.FACEHUGGER_HURT;
    }

    @Override
    protected void playStepSound(BlockPos pos, Block blockIn) {
        this.playSound(SoundRegistry.FACEHUGGER_RUN, 0.15F, 1.0F);
    }

    public void grabTarget(EntityLivingBase entity) {
        this.startRiding(entity, true);
        EntityCompat.setAggressive(this, false);
        entity.setAIMoveSpeed(0.0f);
        entity.addPotionEffect(new PotionEffect(MobEffects.BLINDNESS, 1200, 0));
        if (
            entity instanceof EntityPlayerMP && (!((EntityPlayerMP) entity).isCreative() && !((EntityPlayerMP) entity)
                .isSpectator())
        )
            ((EntityPlayerMP) entity).connection.sendPacket(new SPacketSetPassengers(entity));
    }

    public void handleAttachmentToHost() {
        if (isAttachedToHost()) {
            Entity host = this.getRidingEntity();
            if (!(host instanceof EntityLivingBase))
                return;

            EntityLivingBase livingEntity = (EntityLivingBase) host;
            if (
                host instanceof EntityPlayer && (((EntityPlayer) host).isCreative() || ((EntityPlayer) host)
                    .isSpectator())
            ) {
                EntityCompat.dismount(this);
                setIsInfertile(true);
                this.onKillCommand();
            }
            livingEntity.addPotionEffect(new PotionEffect(MobEffects.WEAKNESS, 1000, 10, false, false));
            if (livingEntity.getHealth() < livingEntity.getMaxHealth())
                livingEntity.heal(6);
            if (
                this.getRidingEntity() instanceof EntityPlayer && ((EntityPlayer) this.getRidingEntity()).getFoodStats()
                    .needFood()
            )
                ((EntityPlayer) this.getRidingEntity()).getFoodStats().setFoodLevel(20);
        }
    }

    @Override
    public void updateRidden() {
        super.updateRidden();

        if (!(this.getRidingEntity() instanceof EntityLivingBase)) {
            return;
        }

        EntityLivingBase host = (EntityLivingBase) this.getRidingEntity();

        EntityHeadData data = EntityHeadData.get(host);

        if (data == null) {
            return;
        }

        double yaw = Math.toRadians(host.renderYawOffset);
        double pivotX = data.pivot().x;
        double pivotZ = -data.pivot().z;

        this.setPosition(
            host.posX + pivotX * Math.cos(yaw) - pivotZ * Math.sin(yaw),
            host.posY + data.pivot().y,
            host.posZ + pivotX * Math.sin(yaw) + pivotZ * Math.cos(yaw)
        );
    }

    public boolean isAttachedToHost() {
        return this.getRidingEntity() instanceof EntityLivingBase && this.getRidingEntity().isEntityAlive();
    }

    public boolean isHuggingBigAnimal() {
        Entity host = this.getRidingEntity();
        return host instanceof EntityAnimal
            || host != null && ModTags.BIG_ANIMAL_HOSTS.contains(host);
    }

    public boolean isInfertile() {
        return dataManager.get(IS_INFERTILE);
    }

    public void setIsInfertile(boolean value) {
        dataManager.set(IS_INFERTILE, value);
    }

    public void resetAnimationState() {
        currentClientAnim = null;
    }

    public void playAnimation(ClientAnimState next) {
        if (
            currentClientAnim == next && (next == ClientAnimState.DEATH || next == ClientAnimState.BURNING_DEATH
                || next == ClientAnimState.EMERGING || lastAnimationTick == this.ticksExisted)
        ) {
            return;
        }

        currentClientAnim = next;
        lastAnimationTick = this.ticksExisted;

        switch (next) {
            case DEATH:
                animationDispatcher.clientDeath();
                break;
            case EMERGING:
                animationDispatcher.clientEmerge();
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
            case IN_AIR:
                animationDispatcher.clientInAir();
                break;
            case SWIMMING:
                animationDispatcher.clientSwim();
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
        if (EntityCompat.isDying(this) || this.isInfertile()) {
            playAnimation(this.isWrithing() ? ClientAnimState.BURNING_DEATH : ClientAnimState.DEATH);
            return;
        }

        if (this.isAttachedToHost()) {
            return;
        }

        if (this.isEmerging()) {
            playAnimation(ClientAnimState.EMERGING);
            return;
        }

        if (this.isWrithing() && !this.isClinging()) {
            playAnimation(ClientAnimState.BURNING);
            return;
        }

        if (!this.onGround && !this.isInWater() && !this.isClinging()) {
            playAnimation(ClientAnimState.IN_AIR);
            return;
        }

        if (this.isInWater()) {
            playAnimation(ClientAnimState.SWIMMING);
            return;
        }

        if (moveAnalysis.isMoving()) {
            if (EntityCompat.isAggressive(this)) {
                playAnimation(ClientAnimState.RUN);
            } else {
                playAnimation(ClientAnimState.WALK);
            }
            return;
        }

        playAnimation(ClientAnimState.IDLE);
    }

    private void tickPassiveRegen() {
        if (this.isAttachedToHost() || this.isInfertile() || EntityCompat.isDying(this)) {
            regenCooldown = 0;
            return;
        }

        if (this.getHealth() >= this.getMaxHealth()) {
            regenCooldown = 0;
            return;
        }

        if (regenCooldown > 0) {
            regenCooldown--;
            return;
        }

        regenCooldown = 40;
        this.heal(1.0f);
    }

}
