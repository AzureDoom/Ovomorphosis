package mod.azure.ovomorphosis.entities.chestburster;

import com.azure.azurecortex.api.blackboard.CommonBlackboardKeys;
import com.azure.azurecortex.goap.EmergencyDetector;
import com.azure.azurecortex.goap.GoalExecutor;
import com.azure.azurecortex.goap.PlannedGoal;
import com.azure.azurecortex.runtime.CortexRuntime;
import com.azure.azurecortex.sensing.TargetSensor;
import mod.azure.azurelib.common.compat.morph.AzMorphContext;
import mod.azure.azurelib.common.hitbox.AzHitboxHolder;
import mod.azure.azurelib.common.hitbox.AzHitboxSet;
import mod.azure.azurelib.common.hitbox.AzHitboxes;
import mod.azure.azurelib.common.util.MoveAnalysis;
import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.syncher.EntityDataAccessor;
import net.minecraft.network.syncher.EntityDataSerializers;
import net.minecraft.network.syncher.SynchedEntityData;
import net.minecraft.sounds.SoundEvent;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.PathfinderMob;
import net.minecraft.world.entity.ai.attributes.AttributeSupplier;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.AABB;
import org.jetbrains.annotations.NotNull;

import mod.azure.ovomorphosis.CommonMod;
import mod.azure.ovomorphosis.ai.actions.chestburster.EatFoodAction;
import mod.azure.ovomorphosis.ai.goap.AiGoalType;
import mod.azure.ovomorphosis.ai.util.TargetingUtils;
import mod.azure.ovomorphosis.blocks.ShedHuskBlock;
import mod.azure.ovomorphosis.entities.AbstractAlienEntity;
import mod.azure.ovomorphosis.entities.AlienHitboxes;
import mod.azure.ovomorphosis.entities.xenomorph.XenomorphEntity;
import mod.azure.ovomorphosis.registry.EntityRegistry;
import mod.azure.ovomorphosis.registry.SoundRegistry;
import mod.azure.ovomorphosis.util.ClientAnimState;
import mod.azure.ovomorphosis.util.Growable;

public class ChestbursterEntity extends AbstractAlienEntity implements Growable, AzHitboxHolder {

    private static final AzHitboxSet HITBOXES = AlienHitboxes.chestburster();

    protected static final EntityDataAccessor<Float> GROWTH = SynchedEntityData.defineId(
        ChestbursterEntity.class,
        EntityDataSerializers.FLOAT
    );

    private static final double RUN_SPEED = 0.14D;

    private final CortexRuntime<ChestbursterEntity, AiGoalType> brainRuntime;

    public final ChestbursterAnimationDispatcher animationDispatcher;

    private final ChestbursterGoalPlanner goalPlanner;

    private final EatFoodAction<AiGoalType> eatAction = new EatFoodAction<>(
        16.0,
        0.5,
        0.22,
        15,
        85,
        65,
        mob -> mob.animationDispatcher.serverEating(),
        mob -> mob.animationDispatcher.serverStopEating()
    );

    public ChestbursterEntity(EntityType<? extends PathfinderMob> entityType, Level level) {
        super(entityType, level);
        this.animationDispatcher = new ChestbursterAnimationDispatcher(this);
        this.moveAnalysis = new MoveAnalysis(this);
        this.goalPlanner = new ChestbursterGoalPlanner(eatAction);
        this.brainRuntime = new CortexRuntime<>(
            this,
            new TargetSensor<>(
                TargetSensor.nearestMatching(32.0D, TargetingUtils.validTarget(this)),
                10,
                TargetSensor.lineOfSight()
            ),
            ChestbursterTree.create(eatAction)
        );
    }

    public static AttributeSupplier.Builder createAttributes() {
        return LivingEntity.createLivingAttributes()
            .add(Attributes.MAX_HEALTH, CommonMod.getConfig().entityConfigs.chestbursterConfigs.chestbursterHealth)
            .add(
                Attributes.ARMOR,
                CommonMod.getConfig().entityConfigs.chestbursterConfigs.chestbursterArmor
            )
            .add(
                Attributes.ARMOR_TOUGHNESS,
                CommonMod.getConfig().entityConfigs.chestbursterConfigs.chestbursterArmorToughness
            )
            .add(
                Attributes.KNOCKBACK_RESISTANCE,
                CommonMod.getConfig().entityConfigs.chestbursterConfigs.chestbursterKnockbackRes
            )
            .add(Attributes.FOLLOW_RANGE, 32)
            .add(Attributes.MOVEMENT_SPEED, 0.25)
            .add(Attributes.STEP_HEIGHT, 1.25D);
    }

    @Override
    public void tick() {
        super.tick();
        moveAnalysis.update();
        if (!this.level().isClientSide()) {
            tickGoalPlanner();
            brainRuntime.tick();
            if (this.isAlive()) {
                var before = this.getGrowth();
                grow(this, 1);

                if (before < this.getMaxGrowth() * 0.5F && this.getGrowth() >= this.getMaxGrowth() * 0.5F) {
                    ShedHuskBlock.shed(this.level(), this.blockPosition());
                }
            }
        }
    }

    private void tickGoalPlanner() {
        var blackboard = brainRuntime.getBlackboard();
        var cooldowns = brainRuntime.getCooldowns();

        var currentTick = (int) this.level().getGameTime();

        @SuppressWarnings("unchecked")
        var activeGoal = (PlannedGoal<ChestbursterEntity, AiGoalType>) blackboard.get(CommonBlackboardKeys.ACTIVE_GOAL);

        var goalType = activeGoal != null ? activeGoal.type() : AiGoalType.NONE;
        var isPassive = goalType == AiGoalType.GROW_SAFE
            || goalType == AiGoalType.WANDER
            || goalType == AiGoalType.NONE;

        var reactiveReplan = (isPassive && blackboard.has(CommonBlackboardKeys.TARGET))
            || (goalType == AiGoalType.GROW_SAFE && eatAction.canStart(this, blackboard));

        var preplanUrgency = EmergencyDetector.detectPreplanUrgency(this, EmergencyDetector.defaultProbes());

        if (!reactiveReplan && preplanUrgency == null && cooldowns.isOnCooldown(CommonBlackboardKeys.GOAL_REPLAN))
            return;

        if (!reactiveReplan && !GoalExecutor.shouldReplan(blackboard, currentTick, preplanUrgency, this))
            return;

        cooldowns.set(CommonBlackboardKeys.GOAL_REPLAN, 20);
        var newGoal = goalPlanner.chooseGoal(this, blackboard, cooldowns);
        GoalExecutor.apply(this, blackboard, newGoal);
    }

    @Override
    public @NotNull SoundEvent getDeathSound() {
        return SoundEvents.EMPTY;
    }

    @Override
    protected SoundEvent getAmbientSound() {
        return SoundRegistry.CHESTBUSTER_IDLE.get();
    }

    @Override
    protected @NotNull SoundEvent getHurtSound(@NotNull DamageSource damageSourceIn) {
        return SoundRegistry.CHESTBUSTER_PAIN.get();
    }

    @Override
    protected void playStepSound(@NotNull BlockPos pos, @NotNull BlockState blockIn) {
        this.playSound(SoundRegistry.CHESTBUSTER_FOOTSTEP.get(), 0.15F, 1.0F);
    }

    @Override
    public float getGrowth() {
        return entityData.get(GROWTH);
    }

    @Override
    public void setGrowth(float growth) {
        entityData.set(GROWTH, growth);
    }

    @Override
    public float getMaxGrowth() {
        return 1400;
    }

    @Override
    public void growUp(Entity entity) {
        ShedHuskBlock.shed(this.level(), this.blockPosition());
        Growable.super.growUp(entity);
    }

    @Override
    public LivingEntity growInto() {
        return new XenomorphEntity(EntityRegistry.XENOMORPH.get(), level());
    }

    @Override
    protected void defineSynchedData(SynchedEntityData.@NotNull Builder builder) {
        super.defineSynchedData(builder);
        builder.define(GROWTH, 0.0F);
    }

    @Override
    public void addAdditionalSaveData(@NotNull CompoundTag tag) {
        super.addAdditionalSaveData(tag);
        tag.putFloat("growth", getGrowth());
    }

    @Override
    public void readAdditionalSaveData(@NotNull CompoundTag tag) {
        super.readAdditionalSaveData(tag);
        this.setGrowth(tag.getFloat("growth"));
    }

    private void playAnimation(ClientAnimState next) {
        if (
            currentClientAnim == next && (next == ClientAnimState.DEATH || lastAnimationTick == this.tickCount)
        ) {
            return;
        }

        currentClientAnim = next;
        lastAnimationTick = this.tickCount;

        switch (next) {
            case DEATH -> animationDispatcher.clientDeath();
            case WALK -> animationDispatcher.clientWalk();
            case RUN -> animationDispatcher.clientRun();
            case IDLE -> animationDispatcher.clientIdle();
        }
    }

    private boolean isMovingFast() {
        var deltaX = this.getX() - this.xo;
        var deltaZ = this.getZ() - this.zo;
        return this.isAggressive() || deltaX * deltaX + deltaZ * deltaZ > RUN_SPEED * RUN_SPEED;
    }

    public void updateAnimations() {
        var isMovingOnGround = moveAnalysis.isMovingHorizontally() && onGround();

        if (this.isDeadOrDying() || this.getHealth() <= 0) {
            playAnimation(ClientAnimState.DEATH);
            return;
        }

        if (this.isInWater()) {
            playAnimation(ClientAnimState.RUN);
            return;
        }

        if (isMovingOnGround) {
            playAnimation(this.isMovingFast() ? ClientAnimState.RUN : ClientAnimState.WALK);
            return;
        }

        playAnimation(ClientAnimState.IDLE);
    }

    @Override
    public void onMorphTick(AzMorphContext context) {
        var player = context.player();

        moveAnalysis.update();

        this.wasTouchingWater = player.isInWater();

        this.setAggressive(context.isSprinting());

        updateAnimations();
    }

    @Override
    public AzHitboxSet getHitboxSet() {
        return HITBOXES;
    }

    @Override
    public @NotNull AABB getBoundingBoxForCulling() {
        return AzHitboxes.getCullingBox(this, super.getBoundingBoxForCulling());
    }
}
