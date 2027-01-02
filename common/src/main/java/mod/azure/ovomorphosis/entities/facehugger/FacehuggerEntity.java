package mod.azure.ovomorphosis.entities.facehugger;

import com.azure.azurecortex.api.blackboard.CommonBlackboardKeys;
import com.azure.azurecortex.goap.EmergencyDetector;
import com.azure.azurecortex.goap.GoalExecutor;
import com.azure.azurecortex.goap.GoalFailureCooldowns;
import com.azure.azurecortex.goap.PlannedGoal;
import com.azure.azurecortex.runtime.CortexRuntime;
import com.azure.azurecortex.sensing.TargetSensor;
import mod.azure.azurelib.compat.morph.AzMorphContext;
import mod.azure.azurelib.hitbox.AzHitboxHolder;
import mod.azure.azurelib.hitbox.AzHitboxSet;
import mod.azure.azurelib.util.MoveAnalysis;
import net.minecraft.core.BlockPos;
import net.minecraft.network.protocol.game.ClientboundSetPassengersPacket;
import net.minecraft.network.syncher.EntityDataAccessor;
import net.minecraft.network.syncher.EntityDataSerializers;
import net.minecraft.network.syncher.SynchedEntityData;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvent;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.ai.attributes.AttributeSupplier;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.animal.Animal;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.storage.ValueInput;
import net.minecraft.world.level.storage.ValueOutput;
import org.jetbrains.annotations.NotNull;
import org.jspecify.annotations.NonNull;
import org.jspecify.annotations.Nullable;

import mod.azure.ovomorphosis.CommonMod;
import mod.azure.ovomorphosis.ai.goap.AiGoalType;
import mod.azure.ovomorphosis.ai.util.FacehuggerHostileTargetSelector;
import mod.azure.ovomorphosis.entities.AbstractAlienEntity;
import mod.azure.ovomorphosis.entities.AlienHitboxes;
import mod.azure.ovomorphosis.registry.SoundRegistry;
import mod.azure.ovomorphosis.util.ClientAnimState;
import mod.azure.ovomorphosis.util.ModTags;

public class FacehuggerEntity extends AbstractAlienEntity implements AzHitboxHolder {

    private static final AzHitboxSet HITBOXES = AlienHitboxes.facehugger();

    private static final EntityDataAccessor<Boolean> IS_WINDING_UP =
        SynchedEntityData.defineId(FacehuggerEntity.class, EntityDataSerializers.BOOLEAN);

    private static final EntityDataAccessor<Boolean> IS_INFERTILE = SynchedEntityData.defineId(
        FacehuggerEntity.class,
        EntityDataSerializers.BOOLEAN
    );

    private static final EntityDataAccessor<Boolean> IS_EMERGING = SynchedEntityData.defineId(
        FacehuggerEntity.class,
        EntityDataSerializers.BOOLEAN
    );

    private static final int EMERGE_TICKS = 10;

    private final CortexRuntime<FacehuggerEntity, AiGoalType> brainRuntime;

    public final FacehuggerAnimationDispatcher animationDispatcher;

    private final FacehuggerHostileTargetSelector<FacehuggerEntity> targetSelector;

    private final FacehuggerGoalPlanner goalPlanner = new FacehuggerGoalPlanner();

    private boolean leapJustFailed = false;

    private int regenCooldown = 0;

    private int emergeTicks = 0;

    public FacehuggerEntity(EntityType<? extends AbstractAlienEntity> entityType, Level level) {
        super(entityType, level);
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
        this.entityData.set(IS_EMERGING, true);
    }

    public boolean isEmerging() {
        return this.entityData.get(IS_EMERGING);
    }

    private boolean tickEmerging() {
        if (!isEmerging()) {
            return false;
        }

        if (--emergeTicks <= 0) {
            this.entityData.set(IS_EMERGING, false);
        }

        return true;
    }

    public boolean isWindingUp() {
        return this.entityData.get(IS_WINDING_UP);
    }

    public void setWindingUp(boolean windingUp) {
        this.entityData.set(IS_WINDING_UP, windingUp);
    }

    @Override
    public boolean canClimbSurfaces() {
        return true;
    }

    @Override
    public AzHitboxSet getHitboxSet() {
        return HITBOXES;
    }

    @Override
    public void tick() {
        super.tick();
        moveAnalysis.update();

        if (!this.level().isClientSide()) {
            tickPassiveRegen();

            if (!tickEmerging()) {
                tickGoalPlanner();
                brainRuntime.tick();
                tickLeapRecovery();
                tickSurfaceNavigation();
            }
        }

        this.handleAttachmentToHost();

        if (isInfertile() && level() instanceof ServerLevel serverLevel) {
            this.kill(serverLevel);
        }
        if (
            this.level().isClientSide() && this.isAttachedToHost() && !this.isInfertile() && !this.isDeadOrDying()
        ) {
            animationDispatcher.clientFaceHug(isHuggingBigAnimal());
        }
        if (this.isAttachedToHost() && this.isDeadOrDying()) {
            this.unRide();
        }
        if (this.isInfertile() || this.isDeadOrDying()) {
            if (this.isWrithing()) {
                animationDispatcher.clientBurningDeath();
            } else {
                animationDispatcher.clientDeath();
            }
        }
    }

    /**
     * Runs the GOAP planner and applies any new goal to the blackboard.
     * <p>
     * Respects the active goal's {@link PlannedGoal#canReplan} commitment window, the planner is only asked to choose
     * again once the minimum commit ticks have elapsed or the goal has expired. Emergency replans (e.g. health drop
     * mid-tick) are handled by the score dominating on the next eligible replan window.
     */
    protected void tickGoalPlanner() {
        var blackboard = brainRuntime.getBlackboard();
        var cooldowns = brainRuntime.getCooldowns();

        var currentTick = (int) this.level().getGameTime();

        @SuppressWarnings("unchecked")
        var activeGoal = (PlannedGoal<FacehuggerEntity, AiGoalType>) blackboard.get(CommonBlackboardKeys.ACTIVE_GOAL);

        var goalType = activeGoal != null ? activeGoal.type() : AiGoalType.NONE;
        var isPassive = goalType == AiGoalType.WANDER || goalType == AiGoalType.NONE;

        var infectSuppressed = GoalFailureCooldowns.getOrCreate(blackboard)
            .isSuppressed(AiGoalType.INFECT_HOST, currentTick);
        var reactiveReplan = isPassive && blackboard.has(CommonBlackboardKeys.TARGET) && !infectSuppressed;

        var preplanUrgency = EmergencyDetector.detectPreplanUrgency(this, EmergencyDetector.defaultProbes());

        if (!reactiveReplan && preplanUrgency == null && cooldowns.isOnCooldown(CommonBlackboardKeys.GOAL_REPLAN))
            return;

        if (!reactiveReplan && !GoalExecutor.shouldReplan(blackboard, currentTick, preplanUrgency, this))
            return;

        cooldowns.set(CommonBlackboardKeys.GOAL_REPLAN, 20);
        var newGoal = goalPlanner.chooseGoal(this, blackboard, cooldowns);
        GoalExecutor.apply(this, blackboard, newGoal);
    }

    private void tickLeapRecovery() {
        var blackboard = brainRuntime.getBlackboard();
        var cooldowns = brainRuntime.getCooldowns();

        @SuppressWarnings("unchecked")
        var activeGoal = (PlannedGoal<FacehuggerEntity, AiGoalType>) blackboard.get(CommonBlackboardKeys.ACTIVE_GOAL);
        if (activeGoal == null) {
            leapJustFailed = false;
            return;
        }

        var goalType = activeGoal.type();
        if (goalType != AiGoalType.INFECT_HOST && goalType != AiGoalType.STALK_HOST) {
            leapJustFailed = false;
            return;
        }

        if (brainRuntime.getCurrentAction() == null && blackboard.has(CommonBlackboardKeys.TARGET)) {
            if (leapJustFailed) {
                leapJustFailed = false;
                cooldowns.set(CommonBlackboardKeys.GOAL_REPLAN, 0);
                var newGoal = goalPlanner.chooseGoal(this, blackboard, cooldowns);
                GoalExecutor.apply(this, blackboard, newGoal);
            } else {
                leapJustFailed = true;
            }
        } else {
            leapJustFailed = false;
        }
    }

    @Override
    public boolean killedEntity(
        @NotNull ServerLevel level,
        @NotNull LivingEntity entity,
        @NonNull DamageSource damageSource
    ) {
        targetSelector.onTargetKilled();
        return super.killedEntity(level, entity, damageSource);
    }

    @Override
    public void defineSynchedData(SynchedEntityData.@NotNull Builder builder) {
        super.defineSynchedData(builder);
        builder.define(IS_INFERTILE, false);
        builder.define(IS_WINDING_UP, false);
        builder.define(IS_EMERGING, false);
    }

    @Override
    public void addAdditionalSaveData(@NotNull ValueOutput nbt) {
        super.addAdditionalSaveData(nbt);
        nbt.putBoolean("isInfertile", isInfertile());
    }

    @Override
    public void readAdditionalSaveData(@NotNull ValueInput nbt) {
        super.readAdditionalSaveData(nbt);
        if (nbt.getString("isInfertile").isPresent())
            setIsInfertile(nbt.getBooleanOr("isInfertile", false));
    }

    @Override
    public @NotNull SoundEvent getDeathSound() {
        return SoundRegistry.FACEHUGGER_DEATH.get();
    }

    @Override
    protected @Nullable SoundEvent getAmbientSound() {
        return null;
    }

    @Override
    protected @NotNull SoundEvent getHurtSound(@NotNull DamageSource damageSourceIn) {
        return SoundRegistry.FACEHUGGER_HURT.get();
    }

    @Override
    protected void playStepSound(@NotNull BlockPos pos, @NotNull BlockState blockIn) {
        this.playSound(SoundRegistry.FACEHUGGER_RUN.get(), 0.15F, 1.0F);
    }

    public void grabTarget(LivingEntity entity) {
        this.startRiding(entity, true, true);
        this.setAggressive(false);
        entity.setSpeed(0.0f);
        entity.addEffect(new MobEffectInstance(MobEffects.BLINDNESS, 1200, 0));
        if (entity instanceof ServerPlayer player && (!player.isCreative() && !player.isSpectator()))
            player.connection.send(new ClientboundSetPassengersPacket(entity));
    }

    public void handleAttachmentToHost() {
        if (isAttachedToHost()) {
            var host = this.getVehicle();
            if (!(host instanceof LivingEntity livingEntity))
                return;
            if (
                host instanceof Player player && (player.isCreative() || player.isSpectator()) && player
                    .level() instanceof ServerLevel serverLevel
            ) {
                this.unRide();
                setIsInfertile(true);
                this.kill(serverLevel);
            }
            livingEntity.addEffect(new MobEffectInstance(MobEffects.WEAKNESS, 1000, 10, false, false));
            if (livingEntity.getHealth() < livingEntity.getMaxHealth())
                livingEntity.heal(6);
            if (getVehicle() instanceof Player player && player.getFoodData().needsFood())
                player.getFoodData().setFoodLevel(20);
        }
    }

    public boolean isAttachedToHost() {
        return this.getVehicle() instanceof LivingEntity && this.getVehicle().isAlive();
    }

    public boolean isHuggingBigAnimal() {
        var host = this.getVehicle();
        return host instanceof Animal
            || host != null && host.getType().builtInRegistryHolder().is(ModTags.BIG_ANIMAL_HOSTS);
    }

    public boolean isInfertile() {
        return entityData.get(IS_INFERTILE);
    }

    public void setIsInfertile(boolean value) {
        entityData.set(IS_INFERTILE, value);
    }

    public static AttributeSupplier.Builder createAttributes() {
        return LivingEntity.createLivingAttributes()
            .add(Attributes.MAX_HEALTH, CommonMod.getConfig().entityConfigs.facehuggerConfigs.facehuggerHealth)
            .add(Attributes.ARMOR, CommonMod.getConfig().entityConfigs.facehuggerConfigs.facehuggerArmor)
            .add(
                Attributes.ARMOR_TOUGHNESS,
                CommonMod.getConfig().entityConfigs.facehuggerConfigs.facehuggerArmorToughness
            )
            .add(
                Attributes.KNOCKBACK_RESISTANCE,
                CommonMod.getConfig().entityConfigs.facehuggerConfigs.facehuggerKnockbackRes
            )
            .add(Attributes.FOLLOW_RANGE, 32.0)
            .add(Attributes.MOVEMENT_SPEED, 0.25)
            .add(Attributes.STEP_HEIGHT, 1.25D);
    }

    public void resetAnimationState() {
        currentClientAnim = null;
    }

    public void playAnimation(ClientAnimState next) {
        if (
            currentClientAnim == next && (next == ClientAnimState.DEATH || next == ClientAnimState.BURNING_DEATH
                || next == ClientAnimState.EMERGING || lastAnimationTick == this.tickCount)
        ) {
            return;
        }

        currentClientAnim = next;
        lastAnimationTick = this.tickCount;

        switch (next) {
            case DEATH -> animationDispatcher.clientDeath();
            case EMERGING -> animationDispatcher.clientEmerge();
            case WALK -> animationDispatcher.clientWalk();
            case RUN -> animationDispatcher.clientRun();
            case IDLE -> animationDispatcher.clientIdle();
            case IN_AIR -> animationDispatcher.clientInAir();
            case SWIMMING -> animationDispatcher.clientSwim();
            case BURNING -> animationDispatcher.clientBurning();
            case BURNING_DEATH -> animationDispatcher.clientBurningDeath();
        }
    }

    public void updateAnimations() {
        if (this.isDeadOrDying() || this.isInfertile()) {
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

        if (!this.onGround() && !this.isInWater() && !this.isClinging()) {
            playAnimation(ClientAnimState.IN_AIR);
            return;
        }

        if (this.isInWater()) {
            playAnimation(ClientAnimState.SWIMMING);
            return;
        }

        if (moveAnalysis.isMoving()) {
            if (this.isAggressive()) {
                playAnimation(ClientAnimState.RUN);
            } else {
                playAnimation(ClientAnimState.WALK);
            }
            return;
        }

        playAnimation(ClientAnimState.IDLE);
    }

    private void tickPassiveRegen() {
        if (this.isAttachedToHost() || this.isInfertile() || this.isDeadOrDying()) {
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

    @Override
    public void onMorphTick(AzMorphContext context) {
        var player = context.player();

        moveAnalysis.update();

        this.playerInWater = player.isInWater();

        this.setAggressive(context.isSprinting());

        updateAnimations();
    }
}
