package mod.azure.ovomorphosis.entities.runner;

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
import net.minecraft.core.Holder;
import net.minecraft.core.UUIDUtil;
import net.minecraft.network.syncher.EntityDataAccessor;
import net.minecraft.network.syncher.EntityDataSerializers;
import net.minecraft.network.syncher.SynchedEntityData;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.sounds.SoundEvent;
import net.minecraft.world.DifficultyInstance;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.*;
import net.minecraft.world.entity.ai.attributes.AttributeSupplier;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.ServerLevelAccessor;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.gameevent.*;
import net.minecraft.world.level.storage.ValueInput;
import net.minecraft.world.level.storage.ValueOutput;
import net.minecraft.world.phys.Vec3;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.jspecify.annotations.NonNull;

import java.util.UUID;
import java.util.function.BiConsumer;

import mod.azure.ovomorphosis.CommonMod;
import mod.azure.ovomorphosis.ai.core.AiKeys;
import mod.azure.ovomorphosis.ai.crawl.SurfaceNavigator;
import mod.azure.ovomorphosis.ai.goap.*;
import mod.azure.ovomorphosis.ai.util.*;
import mod.azure.ovomorphosis.ai.util.GunfireAlarm;
import mod.azure.ovomorphosis.ai.util.HiveMemory;
import mod.azure.ovomorphosis.data.OvomorphosisSavedData;
import mod.azure.ovomorphosis.entities.AbstractAlienEntity;
import mod.azure.ovomorphosis.entities.AlienHitboxes;
import mod.azure.ovomorphosis.registry.SoundRegistry;
import mod.azure.ovomorphosis.util.ClientAnimState;
import mod.azure.ovomorphosis.util.Growable;
import mod.azure.ovomorphosis.util.ModTags;

public class RunnerEntity extends AbstractAlienEntity implements Growable, AzHitboxHolder {

    private static final double MAX_CRAWL_SPEED = 0.24D;

    private static final AzHitboxSet HITBOXES = AlienHitboxes.runner();

    @Nullable
    private UUID hiveId;

    protected static final EntityDataAccessor<Float> GROWTH = SynchedEntityData.defineId(
        RunnerEntity.class,
        EntityDataSerializers.FLOAT
    );

    private static final double DORMANT_HEARING_RANGE = 12.0D;

    private static final EntityDataAccessor<Boolean> DORMANT = SynchedEntityData.defineId(
        RunnerEntity.class,
        EntityDataSerializers.BOOLEAN
    );

    private final XenomorphHostileTargetSelector<RunnerEntity> targetSelector;

    private final DynamicGameEventListener<GameEventListener> dynamicGameEventListener;

    private final CortexRuntime<RunnerEntity, AiGoalType> brainRuntime;

    private final RunnerGoalPlanner goalPlanner = new RunnerGoalPlanner();

    public final RunnerAnimationDispatcher animationDispatcher;

    @Nullable
    private LivingEntity lastPlannedTarget;

    private boolean damageReplanPending;

    public RunnerEntity(EntityType<? extends PathfinderMob> entityType, Level level) {
        super(entityType, level);
        this.animationDispatcher = new RunnerAnimationDispatcher(this);
        this.moveAnalysis = new MoveAnalysis(this);
        this.targetSelector = new XenomorphHostileTargetSelector<>(
            CommonMod.getConfig().entityConfigs.runnerConfigs.runnerHostileRange
        );

        var positionSource = new EntityPositionSource(this, this.getEyeHeight());
        this.dynamicGameEventListener = new DynamicGameEventListener<>(new GameEventListener() {

            @Override
            public @NotNull PositionSource getListenerSource() {
                return positionSource;
            }

            @Override
            public int getListenerRadius() {
                return 32;
            }

            @Override
            public boolean handleGameEvent(
                @NotNull ServerLevel serverLevel,
                @NotNull Holder<GameEvent> eventHolder,
                GameEvent.@NotNull Context context,
                @NotNull Vec3 pos
            ) {
                return RunnerEntity.this.onGameEvent(eventHolder, context, pos);
            }
        });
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

    public static AttributeSupplier.Builder createAttributes() {
        return LivingEntity.createLivingAttributes()
            .add(Attributes.MAX_HEALTH, CommonMod.getConfig().entityConfigs.runnerConfigs.runnerHealth)
            .add(
                Attributes.ARMOR,
                CommonMod.getConfig().entityConfigs.runnerConfigs.runnerArmor
            )
            .add(Attributes.ARMOR_TOUGHNESS, CommonMod.getConfig().entityConfigs.runnerConfigs.runnerArmorToughness)
            .add(
                Attributes.KNOCKBACK_RESISTANCE,
                CommonMod.getConfig().entityConfigs.runnerConfigs.runnerKnockbackRes
            )
            .add(Attributes.FOLLOW_RANGE, CommonMod.getConfig().entityConfigs.runnerConfigs.runnerHostileRange)
            .add(Attributes.MOVEMENT_SPEED, 0.25)
            .add(Attributes.ATTACK_DAMAGE, CommonMod.getConfig().entityConfigs.runnerConfigs.runnerAttackDamage)
            .add(Attributes.SCALE, 1.0D)
            .add(Attributes.ATTACK_KNOCKBACK, 1.0)
            .add(Attributes.STEP_HEIGHT, 1.25D);
    }

    private boolean onGameEvent(Holder<GameEvent> eventHolder, GameEvent.Context context, Vec3 pos) {
        if (this.isDeadOrDying()) {
            return false;
        }

        var resinBroken = eventHolder.is(GameEvent.BLOCK_DESTROY.key()) && context.sourceEntity() != null
            && context.affectedState() != null && context.affectedState().is(ModTags.RESIN);
        var shot = eventHolder.is(GameEvent.PROJECTILE_SHOOT.key());

        if (!resinBroken && !isSignificantEvent(eventHolder)) {
            return false;
        }

        if (this.isHiding() && !resinBroken && !shot && !eventHolder.is(GameEvent.EXPLODE.key())) {
            return false;
        }

        if (shot && GunfireAlarm.isMuffled(context.sourceEntity(), this)) {
            return false;
        }

        var source = context.sourceEntity();

        if (TargetingUtils.isAmbientWildlife(source)) {
            return false;
        }

        if (isIgnoredSource(source)) {
            return false;
        }

        var investigatePos = source != null ? source.position() : pos;
        if (
            this.isDormant()
                && this.distanceToSqr(investigatePos) > DORMANT_HEARING_RANGE * DORMANT_HEARING_RANGE
        ) {
            return false;
        }

        targetSelector.hearSound(investigatePos);
        return true;
    }

    private static boolean isIgnoredSource(@Nullable Entity source) {
        if (TargetingUtils.isHiveAlly(source)) {
            return true;
        }
        return source instanceof Player player && (player.isCreative() || player.isSpectator());
    }

    @Override
    public boolean hurtServer(@NonNull ServerLevel level, @NotNull DamageSource source, float amount) {
        var result = super.hurtServer(level, source, amount);

        if (
            !result
                || this.level().isClientSide()
                || !(source.getEntity() instanceof LivingEntity attacker)
                || isIgnoredSource(attacker)
        ) {
            return result;
        }

        damageReplanPending = true;

        var blackboard = brainRuntime.getBlackboard();
        if (blackboard.get(CommonBlackboardKeys.TARGET) == null) {
            targetSelector.hearSound(attacker.position());
            blackboard.set(CommonBlackboardKeys.LAST_SEEN_POS, attacker.blockPosition());
            this.getLookControl().setLookAt(attacker, 30.0F, 30.0F);
        }

        return result;
    }

    @Override
    public void updateDynamicGameEventListener(
        @NotNull BiConsumer<DynamicGameEventListener<?>, ServerLevel> listenerConsumer
    ) {
        if (this.level() instanceof ServerLevel serverLevel) {
            listenerConsumer.accept(this.dynamicGameEventListener, serverLevel);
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
    public double getMaxCrawlSpeed() {
        return MAX_CRAWL_SPEED;
    }

    @Override
    public void hearNoise(Vec3 source) {
        targetSelector.hearSound(source);
    }

    @Override
    protected @Nullable HiveMemory getHive() {
        return brainRuntime.getBlackboard().get(AiKeys.HIVE_MEMORY);
    }

    @Override
    public boolean canJoinPack() {
        return this.isAlive() && !this.isNoAi() && this.getPassengers().isEmpty()
            && this.getGrowth() >= this.getMaxGrowth() * 0.5F;
    }

    @Override
    public @Nullable LivingEntity getHuntTarget() {
        return brainRuntime.getBlackboard().get(CommonBlackboardKeys.TARGET);
    }

    @Override
    public void answerCall(LivingEntity target) {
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
            case CROUCH -> animationDispatcher.serverWindUp();
            case FLIGHT -> animationDispatcher.serverInAir();
            case NONE -> animationDispatcher.serverStopAttack();
        }
    }

    @Override
    public void tick() {
        super.tick();
        if (!this.level().isClientSide()) {
            if (this.level() instanceof ServerLevel serverLevel) {
                var hiveMemory = brainRuntime.getBlackboard().get(AiKeys.HIVE_MEMORY);

                if (
                    hiveMemory == null || hiveMemory.isAbandoned()
                        || tickCount % 100 == 0 && isHiveGone(serverLevel)
                ) {
                    ensureHiveAssignment(serverLevel);
                }
            }
            if (!this.isNoAi() && this.getGrowth() >= 600) {
                tickGoalPlanner();
                brainRuntime.tick();
                tickSurfaceNavigation();
            }
            if (this.isAlive()) {
                grow(this, 1);
                updateScaleFromGrowth();
            }
        }
    }

    private void updateScaleFromGrowth() {
        var scaleAttribute = this.getAttribute(Attributes.SCALE);

        if (scaleAttribute == null) {
            return;
        }

        var newScale = this.getGrowthScale();
        var oldScale = scaleAttribute.getBaseValue();

        if (Math.abs(oldScale - newScale) > 0.001D) {
            scaleAttribute.setBaseValue(newScale);
            this.refreshDimensions();
        }
    }

    public float getGrowthScale() {
        return Math.clamp(
            0.5F + ((this.getGrowth() / this.getMaxGrowth()) * 0.5F),
            0.5F,
            1.0F
        );
    }

    @Override
    public @NotNull SoundEvent getDeathSound() {
        return SoundRegistry.XENOMORPH_DEATH.get();
    }

    public boolean isDormant() {
        return entityData.get(DORMANT);
    }

    public void setDormant(boolean dormant) {
        entityData.set(DORMANT, dormant);
    }

    @Override
    protected @Nullable SoundEvent getAmbientSound() {
        if (this.isDormant() || this.isHiding()) {
            return null;
        }
        return SoundRegistry.XENOMORPH_IDLE.get();
    }

    @Override
    protected @NotNull SoundEvent getHurtSound(@NotNull DamageSource damageSourceIn) {
        return SoundRegistry.XENOMORPH_HURT.get();
    }

    @Override
    protected void playStepSound(@NotNull BlockPos pos, @NotNull BlockState blockIn) {}

    @Override
    public @Nullable SpawnGroupData finalizeSpawn(
        @NotNull ServerLevelAccessor level,
        @NotNull DifficultyInstance difficulty,
        @NotNull EntitySpawnReason spawnType,
        @Nullable SpawnGroupData spawnGroupData
    ) {
        if (spawnType == EntitySpawnReason.SPAWN_ITEM_USE || spawnType == EntitySpawnReason.COMMAND)
            setGrowth(1200);

        if (level instanceof ServerLevel serverLevel) {
            ensureHiveAssignment(serverLevel);
        }

        return super.finalizeSpawn(level, difficulty, spawnType, spawnGroupData);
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
        return 1200;
    }

    @Override
    public LivingEntity growInto() {
        return null;
    }

    @Override
    public boolean doHurtTarget(@NonNull ServerLevel serverLevel, @NotNull Entity target) {
        this.heal(1.0833F);
        return super.doHurtTarget(serverLevel, target);
    }

    @Override
    protected void defineSynchedData(SynchedEntityData.@NotNull Builder builder) {
        super.defineSynchedData(builder);
        builder.define(GROWTH, 0.0F);
        builder.define(DORMANT, false);
    }

    @Override
    public void addAdditionalSaveData(@NotNull ValueOutput tag) {
        super.addAdditionalSaveData(tag);
        tag.putFloat("growth", getGrowth());
        if (hiveId != null) {
            tag.store("HiveId", UUIDUtil.CODEC, hiveId);
        }
    }

    @Override
    public void readAdditionalSaveData(@NotNull ValueInput tag) {
        super.readAdditionalSaveData(tag);
        this.setGrowth(tag.getFloatOr("growth", 0));
        this.setNoGravity(false);

        if (tag.read("HiveId", UUIDUtil.CODEC).isPresent()) {
            this.hiveId = tag.read("HiveId", UUIDUtil.CODEC).get();
        } else {
            this.hiveId = null;
        }

        if (this.level() instanceof ServerLevel serverLevel) {
            ensureHiveAssignment(serverLevel);
        }
    }

    @Override
    protected boolean canBreakOutOfSuffocation() {
        return true;
    }

    @Override
    protected boolean canRide(@NotNull Entity vehicle) {
        return false;
    }

    private boolean isHiveGone(ServerLevel level) {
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

    private void ensureHiveAssignment(ServerLevel level) {
        if (hiveId != null) {
            var existing =
                OvomorphosisSavedData.findHiveById(
                    level,
                    hiveId
                );

            if (existing != null) {
                bindToHive(existing);
                return;
            }
        }

        var hive =
            OvomorphosisSavedData.getOrCreateHive(
                level,
                blockPosition(),
                this
            );

        bindToHive(hive);
    }

    private static boolean isSignificantEvent(Holder<GameEvent> event) {
        return event.unwrapKey()
            .map(
                key -> key == GameEvent.STEP.key()
                    || key == GameEvent.HIT_GROUND.key()
                    || key == GameEvent.SWIM.key()
                    || key == GameEvent.SPLASH.key()
                    || key == GameEvent.ELYTRA_GLIDE.key()
                    || key == GameEvent.FLAP.key()
                    || key == GameEvent.ENTITY_INTERACT.key()
                    || key == GameEvent.ENTITY_DAMAGE.key()
                    || key == GameEvent.ENTITY_DIE.key()
                    || key == GameEvent.ENTITY_ACTION.key()
                    || key == GameEvent.BLOCK_CHANGE.key()
                    || key == GameEvent.BLOCK_DESTROY.key()
                    || key == GameEvent.BLOCK_PLACE.key()
                    || key == GameEvent.PROJECTILE_SHOOT.key()
                    || key == GameEvent.PROJECTILE_LAND.key()
                    || key == GameEvent.EXPLODE.key()
                    || key == GameEvent.EAT.key()
                    || key == GameEvent.DRINK.key()
            )
            .orElse(false);
    }

    private void tickGoalPlanner() {
        var blackboard = brainRuntime.getBlackboard();
        var cooldowns = brainRuntime.getCooldowns();

        int currentTick = (int) this.level().getGameTime();

        @SuppressWarnings("unchecked")
        var activeGoal = (PlannedGoal<RunnerEntity, AiGoalType>) blackboard.get(CommonBlackboardKeys.ACTIVE_GOAL);

        var goalType = activeGoal != null ? activeGoal.type() : AiGoalType.NONE;
        var isPassive = switch (goalType) {
            case WANDER, NONE, EXPAND_HIVE, KILL_LIGHTS,
                SEEK_DARKNESS, INVESTIGATE, AMBUSH_FROM_DARKNESS, RAID, MIGRATE -> true;
            default -> false;
        };

        var target = blackboard.get(CommonBlackboardKeys.TARGET);
        var huntSuppressed = GoalFailureCooldowns.getOrCreate(blackboard)
            .isSuppressed(AiGoalType.HUNT_TARGET, currentTick);

        var newTarget = target != null && target != lastPlannedTarget;
        var reactiveReplan = (isPassive && newTarget && !huntSuppressed) || damageReplanPending;

        var preplanUrgency = EmergencyDetector.detectPreplanUrgency(this, EmergencyDetector.defaultProbes());

        if (!reactiveReplan && preplanUrgency == null && cooldowns.isOnCooldown(CommonBlackboardKeys.GOAL_REPLAN))
            return;

        if (!reactiveReplan && !GoalExecutor.shouldReplan(blackboard, currentTick, preplanUrgency, this))
            return;

        damageReplanPending = false;
        lastPlannedTarget = target;
        cooldowns.set(CommonBlackboardKeys.GOAL_REPLAN, 20);
        var newGoal = goalPlanner.chooseGoal(this, blackboard, cooldowns);

        GoalExecutor.apply(this, blackboard, newGoal);
    }

    private void playAnimation(ClientAnimState next) {
        if (currentClientAnim == next) {
            return;
        }

        currentClientAnim = next;

        switch (next) {
            case DEATH -> animationDispatcher.clientDeath();
            case WALK -> animationDispatcher.clientWalk();
            case RUN -> animationDispatcher.clientRun();
            case IDLE -> animationDispatcher.clientIdle();
            case CRAWLING -> animationDispatcher.clientCrawling();
            case CRAWL_HOLD -> animationDispatcher.clientCrawlHold();
            case SLEEP -> animationDispatcher.clientSleep();
            case SWIMMING -> animationDispatcher.clientSwim();
            case HIDING -> animationDispatcher.clientHide();
            case BURNING -> animationDispatcher.clientBurning();
            case BURNING_DEATH -> animationDispatcher.clientBurningDeath();
        }
    }

    public void updateAnimations() {
        if (this.isDeadOrDying() || this.getHealth() <= 0) {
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
            } else if (this.isAggressive() && !this.isSwinging()) {
                playAnimation(ClientAnimState.RUN);
            } else {
                playAnimation(ClientAnimState.WALK);
            }

            return;
        }

        playAnimation(this.isCompact() ? ClientAnimState.CRAWL_HOLD : ClientAnimState.IDLE);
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
