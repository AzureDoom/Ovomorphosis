package mod.azure.ovomorphosis.entities.xenomorph;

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
import net.minecraft.sounds.SoundEvents;
import net.minecraft.util.Mth;
import net.minecraft.util.Prediction;
import net.minecraft.world.ContainerHelper;
import net.minecraft.world.DifficultyInstance;
import net.minecraft.world.SimpleContainer;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.*;
import net.minecraft.world.entity.ai.attributes.AttributeSupplier;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.ServerLevelAccessor;
import net.minecraft.world.level.block.Block;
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
import mod.azure.ovomorphosis.entities.CargoCarrier;
import mod.azure.ovomorphosis.entities.struggle.Struggle;
import mod.azure.ovomorphosis.registry.SoundRegistry;
import mod.azure.ovomorphosis.util.ClientAnimState;
import mod.azure.ovomorphosis.util.Growable;
import mod.azure.ovomorphosis.util.ModTags;

public class XenomorphEntity extends AbstractAlienEntity implements Growable, AzHitboxHolder, CargoCarrier {

    private static final double MAX_CRAWL_SPEED = 0.24D;

    private static final AzHitboxSet HITBOXES = AlienHitboxes.drone();

    private final SimpleContainer cargo = new SimpleContainer(27);

    @Nullable
    private UUID hiveId;

    protected static final EntityDataAccessor<Float> GROWTH = SynchedEntityData.defineId(
        XenomorphEntity.class,
        EntityDataSerializers.FLOAT
    );

    protected static final EntityDataAccessor<Boolean> IS_EXECUTION = SynchedEntityData.defineId(
        XenomorphEntity.class,
        EntityDataSerializers.BOOLEAN
    );

    private static final EntityDataAccessor<Float> STRUGGLE_PROGRESS = SynchedEntityData.defineId(
        XenomorphEntity.class,
        EntityDataSerializers.FLOAT
    );

    private static final float NOT_STRUGGLING = -1.0F;

    private static final int STAGGER_TICKS = 60;

    private static final int ESCAPEE_SAFE_TICKS = 300;

    private @Nullable Struggle struggle;

    private int staggerTicks;

    private final XenomorphHostileTargetSelector<XenomorphEntity> targetSelector;

    private final DynamicGameEventListener<GameEventListener> dynamicGameEventListener;

    private final CortexRuntime<XenomorphEntity, AiGoalType> brainRuntime;

    private final XenomorphGoalPlanner goalPlanner = new XenomorphGoalPlanner();

    public final XenomorphAnimationDispatcher animationDispatcher;

    public XenomorphEntity(EntityType<? extends PathfinderMob> entityType, Level level) {
        super(entityType, level);
        this.animationDispatcher = new XenomorphAnimationDispatcher(this);
        this.moveAnalysis = new MoveAnalysis(this);
        this.targetSelector = new XenomorphHostileTargetSelector<>(
            CommonMod.getConfig().entityConfigs.xenomorphConfigs.xenoHostileRange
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
                return XenomorphEntity.this.onGameEvent(eventHolder, context, pos);
            }
        });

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

    public static AttributeSupplier.Builder createAttributes() {
        return LivingEntity.createLivingAttributes()
            .add(Attributes.MAX_HEALTH, CommonMod.getConfig().entityConfigs.xenomorphConfigs.xenoHealth)
            .add(
                Attributes.ARMOR,
                CommonMod.getConfig().entityConfigs.xenomorphConfigs.xenoArmor
            )
            .add(Attributes.ARMOR_TOUGHNESS, CommonMod.getConfig().entityConfigs.xenomorphConfigs.xenoArmorToughness)
            .add(
                Attributes.KNOCKBACK_RESISTANCE,
                CommonMod.getConfig().entityConfigs.xenomorphConfigs.xenoKnockbackRes
            )
            .add(Attributes.FOLLOW_RANGE, CommonMod.getConfig().entityConfigs.xenomorphConfigs.xenoHostileRange)
            .add(Attributes.MOVEMENT_SPEED, 0.25)
            .add(Attributes.ATTACK_DAMAGE, CommonMod.getConfig().entityConfigs.xenomorphConfigs.xenoAttackDamage)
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

        if (TargetingUtils.isHiveAlly(source)) {
            return false;
        }

        if (source instanceof Player player && (player.isCreative() || player.isSpectator())) {
            return false;
        }

        var investigatePos = source != null ? source.position() : pos;
        targetSelector.hearSound(investigatePos);
        return true;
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
                    || key == GameEvent.PROJECTILE_SHOOT.key()
                    || key == GameEvent.PROJECTILE_LAND.key()
                    || key == GameEvent.EXPLODE.key()
                    || key == GameEvent.EAT.key()
                    || key == GameEvent.DRINK.key()
            )
            .orElse(false);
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

                if (hiveMemory != null && this.isAlive() && !this.isNoAi()) {
                    hiveMemory.raid().update(serverLevel, hiveMemory);
                }
            }
            tickStruggle();

            if (staggerTicks > 0) {
                staggerTicks--;
                tickSurfaceNavigation();
            } else if (!this.isNoAi()) {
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

    private void tickStruggle() {
        if (!CommonMod.getConfig().playersCanStruggle || !(this.getFirstPassenger() instanceof Player player)) {
            struggle = null;
            entityData.set(STRUGGLE_PROGRESS, NOT_STRUGGLING);
            return;
        }

        if (struggle == null || struggle.getVictim() != player) {
            struggle = new Struggle(this, player);
        }

        if (struggle.tick()) {
            struggle = null;
            entityData.set(STRUGGLE_PROGRESS, NOT_STRUGGLING);
            loseGrip(player);
            return;
        }

        entityData.set(STRUGGLE_PROGRESS, struggle.getProgress());
    }

    private void loseGrip(Player player) {
        rememberEscape(player, ESCAPEE_SAFE_TICKS);
        staggerTicks = STAGGER_TICKS;
        player.stopRiding();
        player.teleportTo(this.getX(), this.getY(), this.getZ());
        player.setNoGravity(false);
        player.removeEffect(MobEffects.SLOWNESS);
        player.removeEffect(MobEffects.WEAKNESS);
        this.setIsExecuting(false);
        animationDispatcher.serverStopAttack();
        this.playSound(SoundRegistry.XENOMORPH_HURT.get(), 1.0F, 0.8F);
    }

    @Override
    protected void onHurtBy(@Nullable Entity attacker, float amount) {
        if (struggle != null) {
            struggle.onMobHurt(attacker, amount);
        }
    }

    public float getStruggleProgress() {
        return entityData.get(STRUGGLE_PROGRESS);
    }

    private void tickGoalPlanner() {
        var blackboard = brainRuntime.getBlackboard();
        var cooldowns = brainRuntime.getCooldowns();

        var currentTick = (int) this.level().getGameTime();

        @SuppressWarnings("unchecked")
        var activeGoal = (PlannedGoal<XenomorphEntity, AiGoalType>) blackboard.get(CommonBlackboardKeys.ACTIVE_GOAL);

        var goalType = activeGoal != null ? activeGoal.type() : AiGoalType.NONE;
        var isPassive = goalType == AiGoalType.WANDER
            || goalType == AiGoalType.NONE
            || goalType == AiGoalType.EXPAND_HIVE
            || goalType == AiGoalType.KILL_LIGHTS
            || goalType == AiGoalType.RAID
            || goalType == AiGoalType.MIGRATE;

        var huntSuppressed = GoalFailureCooldowns.getOrCreate(blackboard)
            .isSuppressed(AiGoalType.HUNT_TARGET, currentTick);
        var reactiveReplan = isPassive && blackboard.has(CommonBlackboardKeys.TARGET) && !huntSuppressed;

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
        return SoundRegistry.XENOMORPH_DEATH.get();
    }

    @Override
    protected @Nullable SoundEvent getAmbientSound() {
        if (this.isHiding()) {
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
    protected void defineSynchedData(SynchedEntityData.@NotNull Builder builder) {
        super.defineSynchedData(builder);
        builder.define(GROWTH, 0.0F);
        builder.define(IS_EXECUTION, false);
        builder.define(STRUGGLE_PROGRESS, NOT_STRUGGLING);
    }

    @Override
    public void addAdditionalSaveData(@NotNull ValueOutput tag) {
        super.addAdditionalSaveData(tag);
        tag.putFloat("growth", getGrowth());
        tag.putBoolean("isExecuting", this.isExecuting());
        ContainerHelper.saveAllItems(tag.child("Cargo"), cargo.getItems());
        if (hiveId != null) {
            tag.store("HiveId", UUIDUtil.CODEC, hiveId);
        }
    }

    @Override
    public void readAdditionalSaveData(@NotNull ValueInput tag) {
        super.readAdditionalSaveData(tag);
        this.setGrowth(tag.getFloatOr("growth", 0));
        this.setIsExecuting(tag.getBooleanOr("isExecuting", false));
        this.setNoGravity(false);
        cargo.clearContent();
        tag.child("Cargo").ifPresent(items -> ContainerHelper.loadAllItems(items, cargo.getItems()));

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
    protected boolean canRide(@NotNull Entity vehicle) {
        return false;
    }

    @Override
    public void positionRider(@NotNull Entity entity, @NotNull MoveFunction moveFunction) {
        if (!(entity instanceof LivingEntity mob)) {
            return;
        }

        if (this.tickCount % 20 == 0) {
            mob.addEffect(new MobEffectInstance(MobEffects.SLOWNESS, 40, 100, true, true));
            mob.addEffect(new MobEffectInstance(MobEffects.WEAKNESS, 40, 1, true, true));
        }

        var radians = this.yBodyRot * ((float) Math.PI / 180.0F);
        var sin = Mth.sin(radians);
        var cos = Mth.cos(radians);

        var executing = this.isExecuting();
        var smallMob = mob.getBbHeight() < 1.4F;

        if (this.isClinging()) {
            positionCarriedVictim(mob);
            return;
        }

        var xzOffset = -0.95F;

        var yOffset = executing
            ? smallMob ? 1.145F : 0.745F
            : smallMob ? 0.445F : 0.145F;

        mob.setPos(
            this.getX() + (xzOffset * sin),
            this.getY() + yOffset,
            this.getZ() - (xzOffset * cos)
        );

        mob.yBodyRot = this.yBodyRot;
        mob.setSpeed(0);
    }

    private void positionCarriedVictim(LivingEntity victim) {
        var normal = Vec3.atLowerCornerOf(this.getAttachFace().getUnitVec3i()).scale(-1.0D);
        var forward = new Vec3(this.getCrawlForward());
        var center = this.position()
            .add(0.0D, this.getCrawlHalf(), 0.0D)
            .add(forward.scale(0.95D))
            .add(normal.scale(0.2D));

        victim.setPos(center.x, center.y - victim.getBbHeight() * 0.5D, center.z);
        victim.yBodyRot = this.yBodyRot;
        victim.setSpeed(0);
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
        var blackboard = brainRuntime.getBlackboard();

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
            case CROUCH -> animationDispatcher.serverWindUp();
            case FLIGHT -> animationDispatcher.serverInAir();
            case NONE -> animationDispatcher.serverStopAttack();
        }
    }

    @Override
    public boolean doHurtTarget(@NonNull ServerLevel serverLevel, @NotNull Entity target) {
        if (
            CommonMod.getConfig().entityConfigs.xenomorphConfigs.enableXenomorphItemSlap &&
                target instanceof LivingEntity livingEntity
                && !this.level().isClientSide()
                && this.getRandom().nextInt(100) < 5
        ) {
            disarmTarget(livingEntity);
        }

        this.heal(1.0833F);
        return super.doHurtTarget(serverLevel, target);
    }

    @Override
    public SimpleContainer getCargo() {
        return cargo;
    }

    @Override
    protected void dropEquipment(@NotNull ServerLevel level) {
        super.dropEquipment(level);

        for (var stack : cargo.removeAllItems()) {
            Block.popResource(level, blockPosition(), stack);
        }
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

    private void disarmTarget(LivingEntity livingEntity) {
        if (livingEntity instanceof Player player) {
            var selectedItem = player.getInventory().getSelectedItem();

            if (!selectedItem.isEmpty()) {
                player.drop(selectedItem, false, Prediction.PREDICTED);
                player.getInventory().setItem(player.getInventory().getSelectedSlot(), ItemStack.EMPTY);
            }
        } else if (livingEntity instanceof Mob mob) {
            var mainHandItem = mob.getMainHandItem();

            if (!mainHandItem.isEmpty()) {
                this.drop(mob, mainHandItem);
                mob.setItemSlot(EquipmentSlot.MAINHAND, ItemStack.EMPTY);
            }
        }

        livingEntity.playSound(SoundEvents.ITEM_FRAME_REMOVE_ITEM, 1.0F, 1.0F);
    }

    public void drop(LivingEntity target, ItemStack itemStack) {
        if (itemStack.isEmpty()) {
            return;
        }

        var level = target.level();

        var spawnX = target.getX();
        var spawnY = target.getEyeY() - 0.3D;
        var spawnZ = target.getZ();

        var droppedItem = new ItemEntity(level, spawnX, spawnY, spawnZ, itemStack);
        droppedItem.setPickUpDelay(40);

        var pitchRadians = this.getXRot() * ((float) Math.PI / 180F);
        var yawRadians = this.getYRot() * ((float) Math.PI / 180F);

        var pitchSin = Mth.sin(pitchRadians);
        var pitchCos = Mth.cos(pitchRadians);
        var yawSin = Mth.sin(yawRadians);
        var yawCos = Mth.cos(yawRadians);

        var randomAngle = this.random.nextFloat() * ((float) Math.PI * 2F);
        var randomSpread = 0.02F * this.random.nextFloat();

        var velocityX = (-yawSin * pitchCos * 0.3F) + Math.cos(randomAngle) * randomSpread;
        var velocityY = (-pitchSin * 0.3F) + 0.01F;
        var velocityZ = (yawCos * pitchCos * 0.3F) + Math.sin(randomAngle) * randomSpread;

        droppedItem.setDeltaMovement(velocityX, velocityY, velocityZ);

        level.addFreshEntity(droppedItem);
    }

    @Override
    protected int getDeathDuration() {
        return 120;
    }

    @Override
    public boolean isWrithing() {
        return this.isAlive() && this.isOnFire() && this.isFireHardened();
    }

    public void joinHive(HiveMemory hive) {
        bindToHive(hive);
    }

    public boolean isExecuting() {
        return entityData.get(IS_EXECUTION);
    }

    public void setIsExecuting(boolean isExecuting) {
        entityData.set(IS_EXECUTION, isExecuting);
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
            case LOOK -> animationDispatcher.clientIdle2();
            case CRAWLING -> animationDispatcher.clientCrawling();
            case CRAWL_HOLD -> animationDispatcher.clientCrawlHold();
            case CARRYING -> animationDispatcher.serverCarry();
            case SWIMMING -> animationDispatcher.clientSwim();
            case HIDING -> animationDispatcher.clientHide();
            case BURNING -> animationDispatcher.clientBurning();
            case BURNING_DEATH -> animationDispatcher.clientBurningDeath();
        }
    }

    public void updateAnimations() {
        var newEntityTick = this.tickCount != lastAnimationTick;

        if (newEntityTick) {
            lastAnimationTick = this.tickCount;
        }

        if (this.isDeadOrDying() || this.getHealth() <= 0) {
            var diedBurning = currentClientAnim == ClientAnimState.BURNING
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
            } else if (this.isAggressive() && !this.isSwinging()) {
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

        if (this.getRandom().nextDouble() < 0.15) {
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

    @Override
    public void onMorphTick(AzMorphContext context) {
        var player = context.player();

        moveAnalysis.update();

        this.playerInWater = player.isInWater();

        this.setAggressive(context.isSprinting());

        updateAnimations();
    }
}
