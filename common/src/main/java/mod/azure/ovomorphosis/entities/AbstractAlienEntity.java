package mod.azure.ovomorphosis.entities;

import com.azure.azurecortex.api.navigation.MovementCapability;
import mod.azure.azurelib.compat.morph.AzMorphable;
import mod.azure.azurelib.util.MoveAnalysis;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.network.syncher.EntityDataAccessor;
import net.minecraft.network.syncher.EntityDataSerializers;
import net.minecraft.network.syncher.SynchedEntityData;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.util.Mth;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.damagesource.DamageTypes;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityDimensions;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.MoverType;
import net.minecraft.world.entity.PathfinderMob;
import net.minecraft.world.entity.Pose;
import net.minecraft.world.entity.ai.control.BodyRotationControl;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.material.FluidState;
import net.minecraft.world.level.storage.ValueInput;
import net.minecraft.world.level.storage.ValueOutput;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.phys.shapes.BooleanOp;
import net.minecraft.world.phys.shapes.Shapes;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.joml.Vector3f;
import org.jspecify.annotations.NonNull;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

import mod.azure.ovomorphosis.CommonMod;
import mod.azure.ovomorphosis.ai.actions.FleeFireAction;
import mod.azure.ovomorphosis.ai.crawl.SurfaceNavigator;
import mod.azure.ovomorphosis.ai.hive.HiveGrudges;
import mod.azure.ovomorphosis.ai.hive.HiveRaid;
import mod.azure.ovomorphosis.ai.hive.VentHistory;
import mod.azure.ovomorphosis.ai.util.HiveAlarm;
import mod.azure.ovomorphosis.ai.util.HiveMemory;
import mod.azure.ovomorphosis.ai.util.TargetingUtils;
import mod.azure.ovomorphosis.data.OvomorphosisSavedData;
import mod.azure.ovomorphosis.entities.ovomorph.OvomorphEntity;
import mod.azure.ovomorphosis.entities.xenomorph.XenomorphEntity;
import mod.azure.ovomorphosis.services.XenoServices;
import mod.azure.ovomorphosis.util.ClientAnimState;
import mod.azure.ovomorphosis.util.MobUtils;
import mod.azure.ovomorphosis.util.ModTags;

public abstract class AbstractAlienEntity extends PathfinderMob implements MovementCapability, AzMorphable {

    public MoveAnalysis moveAnalysis;

    private static final float CRAWL_SIZE = 0.8F;

    private static final double TRAVEL_SPEED_SMOOTHING = 0.4D;

    private static final EntityDataAccessor<Boolean> DATA_CLINGING =
        SynchedEntityData.defineId(AbstractAlienEntity.class, EntityDataSerializers.BOOLEAN);

    private static final EntityDataAccessor<Boolean> DATA_HIDING =
        SynchedEntityData.defineId(AbstractAlienEntity.class, EntityDataSerializers.BOOLEAN);

    private static final EntityDataAccessor<Boolean> DATA_COMPACT =
        SynchedEntityData.defineId(AbstractAlienEntity.class, EntityDataSerializers.BOOLEAN);

    private static final EntityDataAccessor<Direction> DATA_ATTACH_FACE =
        SynchedEntityData.defineId(AbstractAlienEntity.class, EntityDataSerializers.DIRECTION);

    private static final EntityDataAccessor<Float> DATA_CRAWL_FORWARD_X =
        SynchedEntityData.defineId(AbstractAlienEntity.class, EntityDataSerializers.FLOAT);

    private static final EntityDataAccessor<Float> DATA_CRAWL_FORWARD_Y =
        SynchedEntityData.defineId(AbstractAlienEntity.class, EntityDataSerializers.FLOAT);

    private static final EntityDataAccessor<Float> DATA_CRAWL_FORWARD_Z =
        SynchedEntityData.defineId(AbstractAlienEntity.class, EntityDataSerializers.FLOAT);

    private static final EntityDataAccessor<Boolean> DATA_FACING_TARGET =
        SynchedEntityData.defineId(AbstractAlienEntity.class, EntityDataSerializers.BOOLEAN);

    protected static final EntityDataAccessor<Float> FIRE_TOLERANCE_NBT =
        SynchedEntityData.defineId(AbstractAlienEntity.class, EntityDataSerializers.FLOAT);

    private static final EntityDataAccessor<Boolean> DATA_WRITHING =
        SynchedEntityData.defineId(AbstractAlienEntity.class, EntityDataSerializers.BOOLEAN);

    private final SurfaceOrientation surfaceOrientation = new SurfaceOrientation();

    private @Nullable SurfaceNavigator surfaceNavigator;

    private final VentHistory ventHistory = new VentHistory();

    private double travelSpeed;

    protected ClientAnimState currentClientAnim = null;

    protected int lookCooldown = 0;

    protected int lookTicks = 0;

    protected int lastAnimationTick = -1;

    private static final int SUFFOCATION_GRACE_TICKS = 10;

    private static final int NUDGE_RADIUS = 2;

    private int suffocationTicks = 0;

    private static final int GUNFIRE_MEMORY_TICKS = 200;

    private static final double HOME_RANGE_SQR = 24.0D * 24.0D;

    private static final int FACING_TICKS = 10;

    private int facingTicks;

    private long gunfireUntil;

    private @Nullable UUID escapee;

    private long escapeeSafeUntil;

    protected boolean playerInWater;

    public AbstractAlienEntity(EntityType<? extends PathfinderMob> entityType, Level level) {
        super(entityType, level);
    }

    @Override
    public float maxUpStep() {
        if (this.isClinging()) {
            return this.getAttachFace() == Direction.DOWN ? 0.6F : 0.0F;
        }
        return 1.25F;
    }

    @Override
    protected void defineSynchedData(SynchedEntityData.@NotNull Builder builder) {
        super.defineSynchedData(builder);

        builder.define(DATA_CLINGING, false);
        builder.define(DATA_HIDING, false);
        builder.define(DATA_FACING_TARGET, false);
        builder.define(DATA_COMPACT, false);
        builder.define(DATA_ATTACH_FACE, Direction.DOWN);
        builder.define(DATA_CRAWL_FORWARD_X, 0.0F);
        builder.define(DATA_CRAWL_FORWARD_Y, 0.0F);
        builder.define(DATA_CRAWL_FORWARD_Z, 1.0F);
        builder.define(FIRE_TOLERANCE_NBT, 0.0F);
        builder.define(DATA_WRITHING, false);
    }

    @Override
    public void addAdditionalSaveData(@NotNull ValueOutput tag) {
        super.addAdditionalSaveData(tag);
        tag.putFloat("fireToleranceNbt", getFireToleranceNbt());
        tag.putBoolean("Compact", this.isCompact() || this.noPhysics);

        if (this.isClinging()) {
            tag.putInt("AttachFace", this.getAttachFace().get3DDataValue());
        }
    }

    @Override
    protected void readAdditionalSaveData(@NotNull ValueInput tag) {
        super.readAdditionalSaveData(tag);
        this.setFireToleranceNbt(tag.getFloatOr("fireToleranceNbt", getFireToleranceNbt()));

        var attachFace = tag.getIntOr("AttachFace", -1);

        if (attachFace >= 0) {
            this.setClinging(true, Direction.from3DDataValue(attachFace));
        } else {
            this.setCompact(tag.getBooleanOr("Compact", false));
        }
    }

    @Override
    public boolean isHazardBlock(Level level, BlockPos pos, BlockState state) {
        return state.is(ModTags.DANGER_BLOCKS);
    }

    @Override
    public boolean isPassableSolid(Level level, BlockPos pos, BlockState state) {
        return state.is(ModTags.RESIN);
    }

    @Override
    public boolean isHazardFluid(Level level, BlockPos pos, FluidState fluid) {
        return fluid.is(ModTags.DANGER_FLUIDS);
    }

    @Override
    @SuppressWarnings("deprecation")
    public boolean isHazardEntityType(EntityType<?> type) {
        return type.builtInRegistryHolder().is(ModTags.DANGER_ENTITIES);
    }

    @Override
    public @Nullable LivingEntity getControllingPassenger() {
        return null;
    }

    public boolean canClimbSurfaces() {
        return false;
    }

    public boolean canLeapBetweenSurfaces() {
        return false;
    }

    public boolean canJoinPack() {
        return false;
    }

    public @Nullable LivingEntity getHuntTarget() {
        return null;
    }

    public void answerCall(LivingEntity target) {}

    public void hearNoise(Vec3 source) {}

    public void hearGunfire(Vec3 source) {
        gunfireUntil = this.level().getGameTime() + GUNFIRE_MEMORY_TICKS;
        hearNoise(source);
    }

    public boolean hasHeardGunfire() {
        return this.level().getGameTime() < gunfireUntil;
    }

    public boolean isHiding() {
        return entityData.get(DATA_HIDING);
    }

    public void setHiding(boolean hiding) {
        entityData.set(DATA_HIDING, hiding);
    }

    public boolean hasEscaped(LivingEntity target) {
        return target.getUUID().equals(escapee) && this.level().getGameTime() < escapeeSafeUntil;
    }

    protected void rememberEscape(LivingEntity target, int safeTicks) {
        escapee = target.getUUID();
        escapeeSafeUntil = this.level().getGameTime() + safeTicks;
    }

    protected void onHurtBy(@Nullable Entity attacker, float amount) {}

    protected @Nullable HiveMemory getHive() {
        return null;
    }

    public boolean isMemberOf(HiveMemory hive) {
        return getHive() == hive;
    }

    public @Nullable HiveRaid getRaid() {
        var hive = getHive();
        return hive != null && hive.raid().includes(this.getUUID()) ? hive.raid() : null;
    }

    public boolean isMigrating() {
        var hive = getHive();
        return hive != null && hive.migration().isMigrant(this, hive, this.level().getGameTime());
    }

    public List<BlockPos> getKillZones() {
        var hive = getHive();

        return hive == null || !CommonMod.getConfig().aliensLearnDefences
            ? List.of()
            : hive.losses().getKillZones(this.level().getGameTime());
    }

    private void reportDeath(DamageSource source) {
        if (!(this.level() instanceof ServerLevel serverLevel)) {
            return;
        }

        var hive = getHive();
        var killer = source.getEntity();

        if (hive != null) {
            hive.raid().recordDeath(this.getUUID());
        }

        if (!(killer instanceof LivingEntity) || TargetingUtils.isHiveAlly(killer)) {
            return;
        }

        if (this instanceof OvomorphEntity) {
            HiveGrudges.provoke(serverLevel, this.blockPosition(), killer, HiveGrudges.EGG_KILLED);
        }

        if (hive == null) {
            return;
        }

        if (this instanceof XenomorphEntity) {
            hive.migration().recordCasualty(serverLevel.getGameTime());
        }

        var atHome = hive.getDomeCenter()
            .filter(center -> center.distSqr(this.blockPosition()) <= HOME_RANGE_SQR)
            .isPresent();

        if (atHome) {
            HiveGrudges.provoke(serverLevel, this.blockPosition(), killer, HiveGrudges.ALIEN_KILLED);
        }
    }

    private void rememberDeath(DamageSource source) {
        var hive = getHive();

        if (
            hive == null || !(this.level() instanceof ServerLevel serverLevel)
                || !(source.getEntity() instanceof LivingEntity killer) || TargetingUtils.isHiveAlly(killer)
                || hive.getDomeCenter()
                    .filter(center -> center.distSqr(this.blockPosition()) <= HOME_RANGE_SQR)
                    .isPresent()
        ) {
            return;
        }

        hive.losses().record(this.blockPosition(), serverLevel.getGameTime());
        OvomorphosisSavedData.markHiveDirty(serverLevel);
    }

    public boolean canOpenDoors() {
        return false;
    }

    public void onSurfaceLeap(SurfaceNavigator.LeapPhase phase) {}

    public VentHistory getVentHistory() {
        return ventHistory;
    }

    public @Nullable SurfaceNavigator getSurfaceNavigator() {
        if (surfaceNavigator == null && this.canClimbSurfaces() && !this.level().isClientSide()) {
            surfaceNavigator = new SurfaceNavigator(this);
        }

        return surfaceNavigator;
    }

    public SurfaceOrientation getSurfaceOrientation() {
        return surfaceOrientation;
    }

    public boolean isClinging() {
        return entityData.get(DATA_CLINGING);
    }

    public boolean isOffFloor() {
        return this.isClinging() && this.getAttachFace() != Direction.DOWN;
    }

    public boolean isCompact() {
        return entityData.get(DATA_COMPACT);
    }

    public boolean isInAirBetweenSurfaces() {
        return !this.onGround() && !this.isClinging() && !this.isInWater();
    }

    public Direction getAttachFace() {
        return entityData.get(DATA_ATTACH_FACE);
    }

    public Vector3f getCrawlForward() {
        return new Vector3f(
            entityData.get(DATA_CRAWL_FORWARD_X),
            entityData.get(DATA_CRAWL_FORWARD_Y),
            entityData.get(DATA_CRAWL_FORWARD_Z)
        );
    }

    public void setCrawlForward(Vec3 forward) {
        var current = this.getCrawlForward();

        if (current.dot((float) forward.x, (float) forward.y, (float) forward.z) < 0.995F) {
            entityData.set(DATA_CRAWL_FORWARD_X, (float) forward.x);
            entityData.set(DATA_CRAWL_FORWARD_Y, (float) forward.y);
            entityData.set(DATA_CRAWL_FORWARD_Z, (float) forward.z);
        }
    }

    public boolean isFacingTarget() {
        return entityData.get(DATA_FACING_TARGET);
    }

    public void faceTarget(LivingEntity target, float maxTurn) {
        this.getLookControl().setLookAt(target, 30.0F, 30.0F);
        this.facePoint(target.position(), maxTurn);
    }

    public void facePoint(Vec3 point, float maxTurn) {
        var offset = point.subtract(this.position());

        if (offset.horizontalDistanceSqr() > 1.0E-4D) {
            var wanted = (float) (Mth.atan2(offset.z, offset.x) * Mth.RAD_TO_DEG) - 90.0F;
            var yaw = Mth.approachDegrees(this.getYRot(), wanted, maxTurn);
            this.setYRot(yaw);
            this.yBodyRot = yaw;
            this.yHeadRot = yaw;
        }

        if (this.isClinging()) {
            var normal = Vec3.atLowerCornerOf(this.getAttachFace().getUnitVec3i());
            var along = offset.subtract(normal.scale(offset.dot(normal)));

            if (along.lengthSqr() > 0.01D) {
                this.setCrawlForward(along.normalize());
            }
        }

        facingTicks = FACING_TICKS;
        entityData.set(DATA_FACING_TARGET, true);
    }

    private void tickFacing() {
        if (facingTicks > 0 && --facingTicks == 0) {
            entityData.set(DATA_FACING_TARGET, false);
        }
    }

    @Override
    protected @NonNull BodyRotationControl createBodyControl() {
        return new AlienBodyControl(this);
    }

    public void setClinging(boolean clinging, Direction attach) {
        entityData.set(DATA_CLINGING, clinging);
        entityData.set(DATA_ATTACH_FACE, attach);

        if (clinging) {
            this.setCompact(true);
            this.resetFallDistance();
        }
    }

    public void setCompact(boolean compact) {
        if (this.isCompact() != compact) {
            entityData.set(DATA_COMPACT, compact);
            this.refreshDimensions();
        }
    }

    public double getCrawlHalf() {
        return this.getCrawlSize() * 0.5D;
    }

    public EntityDimensions getUprightDimensions() {
        return super.getDefaultDimensions(Pose.STANDING).scale(this.getScale());
    }

    private float getCrawlSize() {
        return Math.min(CRAWL_SIZE, super.getDefaultDimensions(Pose.STANDING).width()) * this.getScale();
    }

    @Override
    protected @NotNull EntityDimensions getDefaultDimensions(@NotNull Pose pose) {
        var upright = super.getDefaultDimensions(pose);

        if (!this.isCompact()) {
            return upright;
        }

        var size = Math.min(CRAWL_SIZE, upright.width());
        return EntityDimensions.scalable(size, size).withEyeHeight(size * 0.6F);
    }

    @Override
    public void onSyncedDataUpdated(@NotNull EntityDataAccessor<?> key) {
        super.onSyncedDataUpdated(key);

        if (DATA_COMPACT.equals(key) && this.level().isClientSide()) {
            this.refreshDimensions();
        }
    }

    @Override
    public void push(double x, double y, double z) {
        if (!this.isOffFloor() && this.getPassengers().isEmpty()) {
            super.push(x, y, z);
        }
    }

    @Override
    public void travel(@NotNull Vec3 movement) {
        if (!this.isClinging()) {
            super.travel(movement);
            return;
        }

        if (this.isLocalInstanceAuthoritative()) {
            this.move(MoverType.SELF, this.getDeltaMovement());
            this.setDeltaMovement(Vec3.ZERO);
            this.resetFallDistance();
        }

        this.calculateEntityAnimation(false);
    }

    public double getTravelSpeed() {
        return travelSpeed;
    }

    public double getMaxCrawlSpeed() {
        return Double.MAX_VALUE;
    }

    private void updateTravelSpeed() {
        var moved = this.position().subtract(this.xOld, this.yOld, this.zOld);
        var distance = this.isClinging() ? moved.length() : moved.horizontalDistance();
        travelSpeed += (distance - travelSpeed) * TRAVEL_SPEED_SMOOTHING;
    }

    protected void tickSurfaceNavigation() {
        var navigator = this.getSurfaceNavigator();

        if (navigator != null) {
            navigator.afterBrainTick();
        }
    }

    @Override
    public void tick() {
        super.tick();
        this.setAirSupply(this.getMaxAirSupply());

        if (this.level().isClientSide()) {
            updateTravelSpeed();
            surfaceOrientation.tick(
                this.isClinging(),
                this.getAttachFace(),
                this.getCrawlForward(),
                this.yBodyRot,
                this.position().distanceTo(new Vec3(this.xOld, this.yOld, this.zOld))
            );
        }

        if (isInWater()) {
            setSwimming(true);
        }

        if (!this.level().isClientSide()) {
            tickFacing();

            if (this.isOnFire() && this.tickCount % 2 == 0) {
                MobUtils.spawnFireParticles(this, (ServerLevel) this.level());
            }
            this.getActiveEffects()
                .stream()
                .map(MobEffectInstance::getEffect)
                .filter(effect -> effect.is(ModTags.REMOVABLE_EFFECTS))
                .toList()
                .forEach(this::removeEffect);

            if (canBreakOutOfSuffocation()) {
                tickSuffocationEscape((ServerLevel) this.level());
            }
        }

        if (moveAnalysis != null)
            moveAnalysis.update();

        if (this.isNoAi()) {
            var yaw = 90.0f;
            this.setYRot(yaw);
            this.yRotO = yaw;
            this.yBodyRot = yaw;
            this.yBodyRotO = yaw;
        }

        if (this.tickCount % 10 == 0) {
            this.refreshDimensions();
        }
    }

    protected boolean canBreakOutOfSuffocation() {
        return false;
    }

    private void tickSuffocationEscape(ServerLevel level) {
        if (this.isNoAi() || this.noPhysics || !this.isAlive() || this.isClinging()) {
            suffocationTicks = 0;
            return;
        }

        var scan = scanSuffocation(level);

        if (!scan.stuck()) {
            suffocationTicks = 0;
            return;
        }

        if (++suffocationTicks < SUFFOCATION_GRACE_TICKS) {
            return;
        }

        suffocationTicks = 0;

        if (!scan.breakable().isEmpty() && XenoServices.COMMON_REGISTRY.canEntityGrief(level, this)) {
            for (var pos : scan.breakable()) {
                level.destroyBlock(pos, true, this);
            }
            return;
        }

        nudgeToFreeSpace(level);
    }

    /**
     * @param stuck     whether the mob's head is inside any suffocating block other than resin or vents
     * @param breakable the subset of those blocks that can be broken (excludes unbreakable blocks)
     */
    private record SuffocationScan(
        boolean stuck,
        List<BlockPos> breakable
    ) {}

    private SuffocationScan scanSuffocation(ServerLevel level) {
        var breakable = new ArrayList<BlockPos>();
        var stuck = false;
        var width = this.getBbWidth() * 0.8F;
        var eyeBox = AABB.ofSize(this.getEyePosition(), width, 1.0E-6, width);
        var eyeShape = Shapes.create(eyeBox);

        for (var mutable : (Iterable<BlockPos>) BlockPos.betweenClosedStream(eyeBox)::iterator) {
            var state = level.getBlockState(mutable);

            if (state.isAir() || !state.isSuffocating(level, mutable))
                continue;

            if (state.is(ModTags.RESIN) || state.is(ModTags.VENT_BLOCKS))
                continue;

            var collision = state.getCollisionShape(level, mutable)
                .move(mutable.getX(), mutable.getY(), mutable.getZ());

            if (!Shapes.joinIsNotEmpty(collision, eyeShape, BooleanOp.AND))
                continue;

            stuck = true;

            if (state.getDestroySpeed(level, mutable) >= 0F) {
                breakable.add(mutable.immutable());
            }
        }

        return new SuffocationScan(stuck, breakable);
    }

    /**
     * Moves the mob to the closest block-centered position within {@link #NUDGE_RADIUS} where its full bounding box is
     * free of collisions. Upward positions win ties so mobs don't get pushed down into caves. Does nothing if there is
     * no open space nearby; the next escape attempt will try again.
     */
    private void nudgeToFreeSpace(ServerLevel level) {
        var origin = this.blockPosition();
        var dimensions = this.getDimensions(this.getPose());
        var current = this.position();

        Vec3 best = null;
        var bestScore = Double.MAX_VALUE;

        for (var dx = -NUDGE_RADIUS; dx <= NUDGE_RADIUS; dx++) {
            for (var dy = -NUDGE_RADIUS; dy <= NUDGE_RADIUS; dy++) {
                for (var dz = -NUDGE_RADIUS; dz <= NUDGE_RADIUS; dz++) {
                    var candidate = new Vec3(
                        origin.getX() + dx + 0.5D,
                        origin.getY() + dy,
                        origin.getZ() + dz + 0.5D
                    );

                    var score = candidate.distanceToSqr(current) - dy * 0.01D;
                    if (score >= bestScore)
                        continue;

                    if (!level.noCollision(this, dimensions.makeBoundingBox(candidate)))
                        continue;

                    best = candidate;
                    bestScore = score;
                }
            }
        }

        if (best == null)
            return;

        this.getNavigation().stop();
        this.setDeltaMovement(Vec3.ZERO);
        this.teleportTo(best.x, best.y, best.z);
    }

    @Override
    public boolean displayFireAnimation() {
        return false;
    }

    @Override
    public boolean causeFallDamage(double fallDistance, float multiplier, @NotNull DamageSource source) {
        if (fallDistance <= 12.0F) {
            return false;
        }
        return super.causeFallDamage(fallDistance, multiplier, source);
    }

    protected int getDeathDuration() {
        return 40;
    }

    @Override
    protected void tickDeath() {
        ++this.deathTime;
        if (this.deathTime >= getDeathDuration() && !this.level().isClientSide() && !this.isRemoved()) {
            this.level().broadcastEntityEvent(this, (byte) 60);
            this.remove(RemovalReason.KILLED);
        }
    }

    @Override
    public void die(@NotNull DamageSource source) {
        rememberDeath(source);
        reportDeath(source);

        MobUtils.spawnAcid(damageSources(), source, this);
        super.die(source);
    }

    @Override
    public boolean hurtServer(@NonNull ServerLevel level, DamageSource source, float amount) {
        if (source.is(DamageTypes.IN_WALL)) {
            return false;
        }

        if (isAlive() && amount > 4F) {
            MobUtils.spawnAcid(damageSources(), source, this);
        }
        var hiding = this.isHiding();
        var hurt = super.hurtServer(level, source, amount);

        if (hurt) {
            onHurtBy(source.getEntity(), amount);
        }

        if (hurt && hiding && source.getEntity() instanceof LivingEntity attacker) {
            hearNoise(attacker.position());
            HiveAlarm.disturbNest(this, attacker.position());
        }

        return hurt;
    }

    @Override
    public boolean removeWhenFarAway(double distanceToClosestPlayer) {
        return false;
    }

    @Override
    public boolean canBeLeashed() {
        return false;
    }

    public float getFireToleranceNbt() {
        return entityData.get(FIRE_TOLERANCE_NBT);
    }

    public void setFireToleranceNbt(float value) {
        entityData.set(FIRE_TOLERANCE_NBT, Math.min(value, FleeFireAction.MAX_TOLERANCE));
    }

    public boolean isWrithing() {
        return entityData.get(DATA_WRITHING);
    }

    public void setWrithing(boolean writhing) {
        entityData.set(DATA_WRITHING, writhing);
    }

    public boolean isFireHardened() {
        return getFireToleranceNbt() >= FleeFireAction.MAX_TOLERANCE;
    }

    @Override
    public boolean isInWater() {
        return this.playerInWater || super.isInWater();
    }
}
