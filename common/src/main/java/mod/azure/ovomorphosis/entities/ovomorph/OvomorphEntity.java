package mod.azure.ovomorphosis.entities.ovomorph;

import com.azure.azurecortex.runtime.CortexRuntime;
import com.azure.azurecortex.sensing.TargetSensor;
import mod.azure.azurelib.compat.morph.AzMorphContext;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.network.syncher.EntityDataAccessor;
import net.minecraft.network.syncher.EntityDataSerializers;
import net.minecraft.network.syncher.SynchedEntityData;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.sounds.SoundEvent;
import net.minecraft.util.Mth;
import net.minecraft.util.RandomSource;
import net.minecraft.world.Difficulty;
import net.minecraft.world.DifficultyInstance;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.*;
import net.minecraft.world.entity.ai.attributes.AttributeSupplier;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.ServerLevelAccessor;
import net.minecraft.world.level.storage.ValueInput;
import net.minecraft.world.level.storage.ValueOutput;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import org.jetbrains.annotations.NotNull;
import org.jspecify.annotations.NonNull;
import org.jspecify.annotations.Nullable;

import mod.azure.ovomorphosis.CommonMod;
import mod.azure.ovomorphosis.ai.goap.AiGoalType;
import mod.azure.ovomorphosis.ai.util.OvomorphHostTargetSelector;
import mod.azure.ovomorphosis.ai.util.TargetingUtils;
import mod.azure.ovomorphosis.entities.AbstractAlienEntity;
import mod.azure.ovomorphosis.registry.BlockRegistry;
import mod.azure.ovomorphosis.util.ClientAnimState;
import mod.azure.ovomorphosis.util.OvomorphStructureChecks;

public class OvomorphEntity extends AbstractAlienEntity {

    private static final EntityDataAccessor<Boolean> HAS_FACEHUGGER = SynchedEntityData.defineId(
        OvomorphEntity.class,
        EntityDataSerializers.BOOLEAN
    );

    private static final EntityDataAccessor<Integer> EGG_STATE = SynchedEntityData.defineId(
        OvomorphEntity.class,
        EntityDataSerializers.INT
    );

    private static final EntityDataAccessor<Integer> CLIMB_SIDE = SynchedEntityData.defineId(
        OvomorphEntity.class,
        EntityDataSerializers.INT
    );

    private static final EntityDataAccessor<Boolean> FACEHUGGER_EMERGED = SynchedEntityData.defineId(
        OvomorphEntity.class,
        EntityDataSerializers.BOOLEAN
    );

    private static final EntityDataAccessor<Boolean> FACEHUGGER_OUT = SynchedEntityData.defineId(
        OvomorphEntity.class,
        EntityDataSerializers.BOOLEAN
    );

    private static final int NO_CLIMB_SIDE = -1;

    private static final Direction FRONT = Direction.WEST;

    private static final double HOST_SEARCH_RANGE = 8.0D;

    private static final double FALL_ACCELERATION = 0.08D;

    private static final double MAX_FALL_SPEED = 2.0D;

    private static final double FLUID_FALL_SPEED = 0.1D;

    private int deathTickCounter;

    private int animatedClimbSide = NO_CLIMB_SIDE;

    private boolean curledUp;

    private final CortexRuntime<OvomorphEntity, AiGoalType> brainRuntime;

    public final OvomorphAnimationDispatcher animationDispatcher;

    public OvomorphEntity(EntityType<? extends AbstractAlienEntity> entityType, Level level) {
        super(entityType, level);
        this.brainRuntime = new CortexRuntime<>(
            this,
            new TargetSensor<>(new OvomorphHostTargetSelector<>(), 10, TargetSensor.lineOfSight()),
            OvomorphTree.create()
        );
        this.animationDispatcher = new OvomorphAnimationDispatcher(this);
    }

    public void setEggState(int value) {
        if (
            value == EggStates.HATCHING.ordinal() && getEggState() != value && hasFacehugger()
                && !this.level().isClientSide()
        ) {
            entityData.set(CLIMB_SIDE, findClimbSide());
        }

        entityData.set(EGG_STATE, value);
    }

    public int getClimbSide() {
        return entityData.get(CLIMB_SIDE);
    }

    public @Nullable Direction getClimbDirection() {
        return getClimbSide() == NO_CLIMB_SIDE ? null : sideDirection(getClimbSide());
    }

    private static Direction sideDirection(int side) {
        var direction = FRONT;

        for (var i = 0; i < side; i++) {
            direction = direction.getClockWise();
        }

        return direction;
    }

    private int findClimbSide() {
        if (getOpenSpaceAbove() < 1) {
            return NO_CLIMB_SIDE;
        }

        var host = nearestHost();
        var best = NO_CLIMB_SIDE;
        var bestScore = Double.NEGATIVE_INFINITY;

        for (var side = 0; side < 4; side++) {
            var direction = sideDirection(side);

            if (!isClimbable(direction)) {
                continue;
            }

            var score = host == null
                ? this.getRandom().nextDouble()
                : (host.getX() - this.getX()) * direction.getStepX()
                    + (host.getZ() - this.getZ()) * direction.getStepZ();

            if (score > bestScore) {
                bestScore = score;
                best = side;
            }
        }

        return best;
    }

    private @Nullable LivingEntity nearestHost() {
        LivingEntity nearest = null;

        for (
            var candidate : this.level()
                .getEntitiesOfClass(
                    LivingEntity.class,
                    this.getBoundingBox().inflate(HOST_SEARCH_RANGE),
                    entity -> TargetingUtils.faceHuggerTest(this, entity)
                )
        ) {
            if (nearest == null || this.distanceToSqr(candidate) < this.distanceToSqr(nearest)) {
                nearest = candidate;
            }
        }

        return nearest;
    }

    public boolean isClimbable(Direction direction) {
        var x = this.getX() + direction.getStepX();
        var z = this.getZ() + direction.getStepZ();
        var space = new AABB(x - 0.45D, this.getY() + 0.05D, z - 0.45D, x + 0.45D, this.getY() + 1.5D, z + 0.45D);
        var ground = new AABB(x - 0.2D, this.getY() - 0.3D, z - 0.2D, x + 0.2D, this.getY() - 0.05D, z + 0.2D);
        return this.level().noCollision(this, space) && !this.level().noCollision(this, ground);
    }

    public int getEggState() {
        return entityData.get(EGG_STATE);
    }

    public boolean hasFacehugger() {
        return entityData.get(HAS_FACEHUGGER);
    }

    public void setHasFacehugger(boolean value) {
        entityData.set(HAS_FACEHUGGER, value);
    }

    public void setFacehuggerEmerged(boolean value) {
        entityData.set(FACEHUGGER_EMERGED, value);
    }

    public void setFacehuggerOut(boolean value) {
        entityData.set(FACEHUGGER_OUT, value);
    }

    private boolean isHatchingStopped() {
        return isDeadOrDying() && !entityData.get(FACEHUGGER_OUT);
    }

    public boolean isFacehuggerVisible() {
        return hasFacehugger()
            && !entityData.get(FACEHUGGER_EMERGED)
            && (getEggState() == EggStates.HATCHING.ordinal() || isDeadOrDying());
    }

    public boolean isReadyToHatch() {
        return isAlive() && hasFacehugger() && getEggState() == EggStates.IDLE.ordinal();
    }

    public void beginHatching() {
        if (isReadyToHatch()) {
            setEggState(EggStates.HATCHING.ordinal());
        }
    }

    @Override
    public void defineSynchedData(SynchedEntityData.@NotNull Builder builder) {
        super.defineSynchedData(builder);
        builder.define(HAS_FACEHUGGER, true);
        builder.define(EGG_STATE, 0);
        builder.define(CLIMB_SIDE, NO_CLIMB_SIDE);
        builder.define(FACEHUGGER_EMERGED, false);
        builder.define(FACEHUGGER_OUT, false);
    }

    @Override
    public void addAdditionalSaveData(@NotNull ValueOutput nbt) {
        super.addAdditionalSaveData(nbt);
        nbt.putBoolean("hasFacehugger", hasFacehugger());
        nbt.putInt("eggState", getEggState());
        nbt.putInt("climbSide", getClimbSide());
    }

    @Override
    public void readAdditionalSaveData(@NotNull ValueInput nbt) {
        super.readAdditionalSaveData(nbt);
        setHasFacehugger(nbt.getBooleanOr("hasFacehugger", true));
        entityData.set(CLIMB_SIDE, nbt.getInt("climbSide").orElse(NO_CLIMB_SIDE));
        entityData.set(EGG_STATE, nbt.getInt("eggState").orElse(0));
    }

    public static AttributeSupplier.Builder createAttributes() {
        return LivingEntity.createLivingAttributes()
            .add(Attributes.MAX_HEALTH, CommonMod.getConfig().entityConfigs.ovomorphConfigs.ovomorphHealth)
            .add(
                Attributes.ARMOR,
                CommonMod.getConfig().entityConfigs.ovomorphConfigs.ovomorphArmor
            )
            .add(Attributes.ARMOR_TOUGHNESS, CommonMod.getConfig().entityConfigs.ovomorphConfigs.ovomorphArmorToughness)
            .add(
                Attributes.KNOCKBACK_RESISTANCE,
                1.0
            )
            .add(Attributes.FOLLOW_RANGE, 0.0)
            .add(Attributes.MOVEMENT_SPEED, 0.0);
    }

    @Override
    public @Nullable SoundEvent getDeathSound() {
        return null;
    }

    @Override
    protected void playSwimSound(float volume) {}

    @Override
    protected void doWaterSplashEffect() {}

    @Override
    public void doPush(@NotNull Entity entity) {
        if (entity instanceof OvomorphEntity) {
            return;
        }

        if (
            !level().isClientSide() &&
                hasFacehugger() &&
                entity instanceof LivingEntity living &&
                TargetingUtils.faceHuggerTest(this, living)
        ) {
            this.setEggState(EggStates.HATCHING.ordinal());
        }
    }

    @Override
    public boolean isPushable() {
        return false;
    }

    @Override
    public boolean canBeCollidedWith(@Nullable Entity other) {
        return this.isAlive();
    }

    @Override
    public boolean isPushedByFluid() {
        return false;
    }

    @Override
    public boolean shouldPassengersInheritMalus() {
        return false;
    }

    @Override
    public @Nullable SpawnGroupData finalizeSpawn(
        @NotNull ServerLevelAccessor level,
        @NotNull DifficultyInstance difficulty,
        @NotNull EntitySpawnReason spawnType,
        @Nullable SpawnGroupData spawnGroupData
    ) {
        float yaw = this.getRandom().nextInt(4) * 90.0f;
        this.setYRot(yaw);
        this.yRotO = yaw;
        this.yBodyRot = yaw;
        this.yBodyRotO = yaw;
        super.setYHeadRot(yaw);
        return super.finalizeSpawn(level, difficulty, spawnType, spawnGroupData);
    }

    @Override
    public void setYBodyRot(float yaw) {}

    @Override
    public void setYHeadRot(float yaw) {}

    @Override
    public void knockback(double power, double xd, double zd, @NonNull DamageSource source, float damage) {}

    @Override
    public void knockback(
        double power,
        double xd,
        double zd,
        @NonNull DamageSource source,
        float damage,
        boolean comesFromEffect
    ) {}

    @Override
    public void travel(@NotNull Vec3 movement) {
        if (this.isLocalInstanceAuthoritative()) {
            var maxFallSpeed = this.isInWater() || this.isInLava() ? FLUID_FALL_SPEED : MAX_FALL_SPEED;
            var fallSpeed = this.isNoGravity()
                ? 0.0D
                : Math.max(Math.min(this.getDeltaMovement().y, 0.0D) - FALL_ACCELERATION, -maxFallSpeed);

            this.move(MoverType.SELF, new Vec3(0.0D, fallSpeed, 0.0D));
            this.setDeltaMovement(0.0D, this.onGround() ? 0.0D : fallSpeed, 0.0D);
            this.resetFallDistance();
        }

        this.calculateEntityAnimation(false);
    }

    @Override
    public void tick() {
        super.tick();
        if (!this.level().isClientSide()) {
            if (this.getEggState() == EggStates.HATCHED.ordinal()) {
                deathTickCounter++;
            }
            if (deathTickCounter >= 600) {
                this.level()
                    .setBlockAndUpdate(this.blockPosition(), BlockRegistry.RESIN_WEB_CROSS.get().defaultBlockState());
                this.remove(RemovalReason.DISCARDED);
            }

            if (!isHatchingStopped()) {
                brainRuntime.tick();
            }
        }
        if (tickCount == 1) {
            snapTo(Mth.floor(getX()) + 0.5, getY(), Mth.floor(getZ()) + 0.5, getYRot(), getXRot());
        }
        this.setDeltaMovement(0.0D, this.getDeltaMovement().y, 0.0D);
        this.needsSync = false;

        var yaw = 90.0f;
        this.setYRot(yaw);
        this.yRotO = yaw;
        this.yBodyRot = yaw;
        this.yBodyRotO = yaw;
    }

    @Override
    public boolean hurtServer(@NonNull ServerLevel level, DamageSource source, float amount) {
        if (hasFacehugger() && amount > 0) {
            this.setEggState(EggStates.HATCHING.ordinal());
        }
        return super.hurtServer(level, source, amount);
    }

    /**
     * Returns true if all cardinal directions + upper diagonals are solid, meaning the egg is in a fully enclosed space
     * and should not hatch.
     */
    public boolean isEnclosed() {
        var level = this.level();
        var pos = this.blockPosition();

        for (var dir : Direction.values()) {
            if (!level.getBlockState(pos.relative(dir)).isSolidRender()) {
                return false;
            }
        }

        var above = pos.above();
        for (var dx : new int[] { -1, 1 }) {
            for (var dz : new int[] { -1, 1 }) {
                var diag = above.offset(dx, 0, dz);
                if (!level.getBlockState(diag).isSolidRender()) {
                    return false;
                }
            }
        }

        return true;
    }

    /**
     * Returns how many consecutive air (or non-solid) blocks exist directly above this egg, up to a cap of 3.
     */
    public int getOpenSpaceAbove() {
        var level = this.level();
        var pos = this.blockPosition();
        var count = 0;
        for (var i = 1; i <= 3; i++) {
            var check = pos.above(i);
            if (level.getBlockState(check).isSolidRender())
                break;
            count++;
        }
        return count;
    }

    private void playAnimation(ClientAnimState next) {
        var climbSide = getClimbSide();

        if (currentClientAnim == next && (next != ClientAnimState.HATCHING || animatedClimbSide == climbSide)) {
            return;
        }

        currentClientAnim = next;
        animatedClimbSide = climbSide;

        switch (next) {
            case IDLE -> animationDispatcher.clientIdle();
            case HATCHING -> animationDispatcher.clientHatching(climbSide);
            case HATCHED -> animationDispatcher.clientHatched(climbSide != NO_CLIMB_SIDE);
        }
    }

    public void updateAnimations() {
        if (currentClientAnim == ClientAnimState.HATCHING && this.isDeadOrDying() && hasFacehugger()) {
            if (isHatchingStopped() && !curledUp) {
                curledUp = true;
                animationDispatcher.clientCurlUp();
            }
            return;
        }

        if (this.isDeadOrDying() || this.getHealth() <= 0 || this.getEggState() == EggStates.HATCHED.ordinal()) {
            playAnimation(ClientAnimState.HATCHED);
            return;
        }

        if (this.getEggState() == EggStates.HATCHING.ordinal()) {
            playAnimation(ClientAnimState.HATCHING);
            return;
        }

        playAnimation(ClientAnimState.IDLE);
    }

    @SuppressWarnings("unused")
    public static boolean canOvomorphSpawn(
        EntityType<OvomorphEntity> type,
        ServerLevelAccessor level,
        EntitySpawnReason reason,
        BlockPos pos,
        RandomSource random
    ) {
        if (level.getDifficulty() == Difficulty.PEACEFUL) {
            return false;
        }

        if (level.getMaxLocalRawBrightness(pos) > 7) {
            return false;
        }

        if (!level.getBlockState(pos.below()).isFaceSturdy(level, pos.below(), Direction.UP)) {
            return false;
        }

        if (!level.getEntitiesOfClass(OvomorphEntity.class, new AABB(pos).inflate(10)).isEmpty()) {
            return false;
        }

        return OvomorphStructureChecks.isInTargetStructure(level, pos);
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
