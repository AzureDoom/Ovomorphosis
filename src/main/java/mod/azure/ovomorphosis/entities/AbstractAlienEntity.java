package mod.azure.ovomorphosis.entities;

import com.azure.azurecortex.api.navigation.MovementCapability;
import com.azure.azurecortex.util.McCompat;
import com.google.common.collect.ImmutableList;
import micdoodle8.mods.galacticraft.api.entity.IEntityBreathable;
import mod.azure.azurelib.util.MoveAnalysis;
import mod.azure.azurelib.util.math.Mth;
import mod.azure.azurelib.util.math.Vector3f;
import net.minecraft.block.state.IBlockState;
import net.minecraft.entity.Entity;
import net.minecraft.entity.EntityBodyHelper;
import net.minecraft.entity.EntityCreature;
import net.minecraft.entity.EntityLivingBase;
import net.minecraft.entity.EnumCreatureType;
import net.minecraft.entity.MoverType;
import net.minecraft.entity.player.EntityPlayer;
import net.minecraft.nbt.NBTTagCompound;
import net.minecraft.network.datasync.DataParameter;
import net.minecraft.network.datasync.DataSerializers;
import net.minecraft.network.datasync.EntityDataManager;
import net.minecraft.potion.PotionEffect;
import net.minecraft.util.DamageSource;
import net.minecraft.util.EnumFacing;
import net.minecraft.util.EnumParticleTypes;
import net.minecraft.util.math.AxisAlignedBB;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Rotations;
import net.minecraft.util.math.Vec3d;
import net.minecraft.world.EnumDifficulty;
import net.minecraft.world.World;
import net.minecraft.world.WorldServer;
import net.minecraftforge.fml.common.Optional;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import javax.annotation.Nullable;

import mod.azure.ovomorphosis.CommonMod;
import mod.azure.ovomorphosis.ai.actions.FleeFireAction;
import mod.azure.ovomorphosis.ai.crawl.SurfaceNavigator;
import mod.azure.ovomorphosis.ai.hive.HiveGrudges;
import mod.azure.ovomorphosis.ai.hive.HiveRaid;
import mod.azure.ovomorphosis.ai.hive.VentHistory;
import mod.azure.ovomorphosis.ai.util.HiveAlarm;
import mod.azure.ovomorphosis.ai.util.HiveMemory;
import mod.azure.ovomorphosis.ai.util.NoiseKind;
import mod.azure.ovomorphosis.ai.util.TargetingUtils;
import mod.azure.ovomorphosis.compat.block.ProtectedBlocks;
import mod.azure.ovomorphosis.data.OvomorphosisSavedData;
import mod.azure.ovomorphosis.entities.ovomorph.OvomorphEntity;
import mod.azure.ovomorphosis.entities.xenomorph.XenomorphEntity;
import mod.azure.ovomorphosis.util.AngleCompat;
import mod.azure.ovomorphosis.util.BlockCompat;
import mod.azure.ovomorphosis.util.ClientAnimState;
import mod.azure.ovomorphosis.util.CollisionShape;
import mod.azure.ovomorphosis.util.EntityCompat;
import mod.azure.ovomorphosis.util.EntityIds;
import mod.azure.ovomorphosis.util.GriefingRules;
import mod.azure.ovomorphosis.util.MobUtils;
import mod.azure.ovomorphosis.util.ModTags;
import mod.azure.ovomorphosis.util.VecCompat;

@Optional.Interface(
    iface = "micdoodle8.mods.galacticraft.api.entity.IEntityBreathable",
    modid = "galacticraftcore",
    striprefs = true
)
public abstract class AbstractAlienEntity extends EntityCreature implements MovementCapability, IEntityBreathable {

    public MoveAnalysis moveAnalysis;

    private static final float CRAWL_SIZE = 0.8F;

    private static final double TRAVEL_SPEED_SMOOTHING = 0.4D;

    private static final DataParameter<Boolean> DATA_CLINGING =
        EntityDataManager.createKey(AbstractAlienEntity.class, DataSerializers.BOOLEAN);

    private static final DataParameter<Boolean> DATA_HIDING =
        EntityDataManager.createKey(AbstractAlienEntity.class, DataSerializers.BOOLEAN);

    private static final DataParameter<Boolean> DATA_COMPACT =
        EntityDataManager.createKey(AbstractAlienEntity.class, DataSerializers.BOOLEAN);

    private static final DataParameter<EnumFacing> DATA_ATTACH_FACE =
        EntityDataManager.createKey(AbstractAlienEntity.class, DataSerializers.FACING);

    private static final DataParameter<Rotations> DATA_CRAWL_FORWARD =
        EntityDataManager.createKey(AbstractAlienEntity.class, DataSerializers.ROTATIONS);

    private static final DataParameter<Boolean> DATA_FACING_TARGET =
        EntityDataManager.createKey(AbstractAlienEntity.class, DataSerializers.BOOLEAN);

    private static final DataParameter<Boolean> DATA_AGGRESSIVE =
        EntityDataManager.createKey(AbstractAlienEntity.class, DataSerializers.BOOLEAN);

    protected static final DataParameter<Float> FIRE_TOLERANCE_NBT =
        EntityDataManager.createKey(AbstractAlienEntity.class, DataSerializers.FLOAT);

    private static final DataParameter<Boolean> DATA_WRITHING =
        EntityDataManager.createKey(AbstractAlienEntity.class, DataSerializers.BOOLEAN);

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

    private final float uprightWidth;

    private final float uprightHeight;

    public AbstractAlienEntity(World level, float width, float height) {
        super(level);
        this.uprightWidth = width;
        this.uprightHeight = height;
        this.experienceValue = 0;
        this.refreshDimensions();
        this.updateStepHeight();
    }

    private void updateStepHeight() {
        if (this.isClinging()) {
            this.stepHeight = this.getAttachFace() == EnumFacing.DOWN ? 0.6F : 0.0F;
        } else {
            this.stepHeight = 1.25F;
        }
    }

    @Override
    public boolean isCreatureType(EnumCreatureType type, boolean forSpawnCount) {
        return type == EnumCreatureType.MONSTER;
    }

    public void onSpawnedFromEgg() {}

    @Override
    public boolean getCanSpawnHere() {
        return this.world.getDifficulty() != EnumDifficulty.PEACEFUL && super.getCanSpawnHere();
    }

    @Override
    @Optional.Method(modid = "galacticraftcore")
    public boolean canBreath() {
        return true;
    }

    @Override
    public boolean shouldDismountInWater(Entity rider) {
        return false;
    }

    public void setAggressive(boolean aggressive) {
        dataManager.set(DATA_AGGRESSIVE, aggressive);
    }

    public boolean isAggressive() {
        return dataManager.get(DATA_AGGRESSIVE);
    }

    @Override
    protected void entityInit() {
        super.entityInit();

        this.dataManager.register(DATA_CLINGING, false);
        this.dataManager.register(DATA_HIDING, false);
        this.dataManager.register(DATA_FACING_TARGET, false);
        this.dataManager.register(DATA_COMPACT, false);
        this.dataManager.register(DATA_AGGRESSIVE, false);
        this.dataManager.register(DATA_ATTACH_FACE, EnumFacing.DOWN);
        this.dataManager.register(DATA_CRAWL_FORWARD, new Rotations(0.0F, 0.0F, 1.0F));
        this.dataManager.register(FIRE_TOLERANCE_NBT, 0.0F);
        this.dataManager.register(DATA_WRITHING, false);
    }

    @Override
    public void writeEntityToNBT(NBTTagCompound tag) {
        super.writeEntityToNBT(tag);
        tag.setFloat("fireToleranceNbt", getFireToleranceNbt());
        tag.setBoolean("Compact", this.isCompact() || this.noClip);

        if (this.isClinging()) {
            tag.setInteger("AttachFace", this.getAttachFace().getIndex());
        }
    }

    @Override
    public void readEntityFromNBT(NBTTagCompound tag) {
        super.readEntityFromNBT(tag);
        this.setFireToleranceNbt(tag.getFloat("fireToleranceNbt"));

        if (tag.hasKey("AttachFace")) {
            this.setClinging(true, EnumFacing.getFront(tag.getInteger("AttachFace")));
        } else {
            this.setCompact(tag.getBoolean("Compact"));
        }
    }

    @Override
    public boolean isHazardBlock(World level, BlockPos pos, IBlockState state) {
        return ModTags.DANGER_BLOCKS.contains(state);
    }

    @Override
    public boolean isPassableSolid(World level, BlockPos pos, IBlockState state) {
        return ModTags.RESIN.contains(state);
    }

    @Override
    public boolean isHazardFluid(World level, BlockPos pos, IBlockState fluid) {
        return ModTags.DANGER_FLUIDS.contains(fluid);
    }

    @Override
    public boolean isHazardEntityType(Class<? extends Entity> type) {
        return ModTags.DANGER_ENTITIES.contains(EntityIds.of(type));
    }

    public void hearSound(NoiseKind kind, @Nullable Entity source, Vec3d position) {}

    @Override
    public @Nullable Entity getControllingPassenger() {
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

    public @Nullable EntityLivingBase getHuntTarget() {
        return null;
    }

    public void answerCall(EntityLivingBase target) {}

    public void hearNoise(Vec3d source) {}

    public void hearGunfire(Vec3d source) {
        gunfireUntil = this.world.getTotalWorldTime() + GUNFIRE_MEMORY_TICKS;
        hearNoise(source);
    }

    public boolean hasHeardGunfire() {
        return this.world.getTotalWorldTime() < gunfireUntil;
    }

    public boolean isHiding() {
        return dataManager.get(DATA_HIDING);
    }

    public void setHiding(boolean hiding) {
        dataManager.set(DATA_HIDING, hiding);
    }

    public boolean hasEscaped(EntityLivingBase target) {
        return target.getUniqueID().equals(escapee) && this.world.getTotalWorldTime() < escapeeSafeUntil;
    }

    protected void rememberEscape(EntityLivingBase target, int safeTicks) {
        escapee = target.getUniqueID();
        escapeeSafeUntil = this.world.getTotalWorldTime() + safeTicks;
    }

    protected void onHurtBy(@Nullable Entity attacker, float amount) {}

    protected @Nullable HiveMemory getHive() {
        return null;
    }

    public boolean isMemberOf(HiveMemory hive) {
        return getHive() == hive;
    }

    public @Nullable HiveRaid getRaid() {
        HiveMemory hive = getHive();
        return hive != null && hive.raid().includes(this.getUniqueID()) ? hive.raid() : null;
    }

    public boolean isMigrating() {
        HiveMemory hive = getHive();
        return hive != null && hive.migration().isMigrant(this, hive, this.world.getTotalWorldTime());
    }

    public List<BlockPos> getKillZones() {
        HiveMemory hive = getHive();

        return hive == null || !CommonMod.getConfig().aliensLearnDefences
            ? ImmutableList.of()
            : hive.losses().getKillZones(this.world.getTotalWorldTime());
    }

    private void reportDeath(DamageSource source) {
        if (!(this.world instanceof WorldServer)) {
            return;
        }

        WorldServer serverLevel = (WorldServer) this.world;
        HiveMemory hive = getHive();
        Entity killer = source.getTrueSource();

        if (hive != null) {
            hive.raid().recordDeath(this.getUniqueID());
        }

        if (!(killer instanceof EntityLivingBase) || TargetingUtils.isHiveAlly(killer)) {
            return;
        }

        if (this instanceof OvomorphEntity) {
            HiveGrudges.provoke(serverLevel, new BlockPos(this), killer, HiveGrudges.EGG_KILLED);
        }

        if (hive == null) {
            return;
        }

        if (this instanceof XenomorphEntity) {
            hive.migration().recordCasualty(serverLevel.getTotalWorldTime());
        }

        boolean atHome = hive.getDomeCenter()
            .filter(center -> center.distanceSq(new BlockPos(this)) <= HOME_RANGE_SQR)
            .isPresent();

        if (atHome) {
            HiveGrudges.provoke(serverLevel, new BlockPos(this), killer, HiveGrudges.ALIEN_KILLED);
        }
    }

    private void rememberDeath(DamageSource source) {
        HiveMemory hive = getHive();

        if (
            hive == null || !(this.world instanceof WorldServer)
                || !(source.getTrueSource() instanceof EntityLivingBase) || TargetingUtils.isHiveAlly(
                    ((EntityLivingBase) source.getTrueSource())
                )
                || hive.getDomeCenter()
                    .filter(center -> center.distanceSq(new BlockPos(this)) <= HOME_RANGE_SQR)
                    .isPresent()
        ) {
            return;
        }

        WorldServer serverLevel = (WorldServer) this.world;

        hive.losses().record(new BlockPos(this), serverLevel.getTotalWorldTime());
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
        if (surfaceNavigator == null && this.canClimbSurfaces() && !this.world.isRemote) {
            surfaceNavigator = new SurfaceNavigator(this);
        }

        return surfaceNavigator;
    }

    public SurfaceOrientation getSurfaceOrientation() {
        return surfaceOrientation;
    }

    public boolean isClinging() {
        return dataManager.get(DATA_CLINGING);
    }

    public boolean isOffFloor() {
        return this.isClinging() && this.getAttachFace() != EnumFacing.DOWN;
    }

    public boolean isCompact() {
        return dataManager.get(DATA_COMPACT);
    }

    public boolean isInAirBetweenSurfaces() {
        return !this.onGround && !this.isClinging() && !this.isInWater();
    }

    public EnumFacing getAttachFace() {
        return dataManager.get(DATA_ATTACH_FACE);
    }

    public Vector3f getCrawlForward() {
        Rotations forward = dataManager.get(DATA_CRAWL_FORWARD);
        return new Vector3f(forward.getX(), forward.getY(), forward.getZ());
    }

    public void setCrawlForward(Vec3d forward) {
        Rotations current = dataManager.get(DATA_CRAWL_FORWARD);

        if (current.getX() * forward.x + current.getY() * forward.y + current.getZ() * forward.z < 0.995D) {
            dataManager.set(
                DATA_CRAWL_FORWARD,
                new Rotations((float) forward.x, (float) forward.y, (float) forward.z)
            );
        }
    }

    public boolean isFacingTarget() {
        return dataManager.get(DATA_FACING_TARGET);
    }

    public void faceTarget(EntityLivingBase target, float maxTurn) {
        this.getLookHelper().setLookPositionWithEntity(target, 30.0F, 30.0F);
        this.facePoint(target.getPositionVector(), maxTurn);
    }

    public void facePoint(Vec3d point, float maxTurn) {
        Vec3d offset = point.subtract(this.getPositionVector());

        if (McCompat.horizontalLengthSqr(offset) > 1.0E-4D) {
            float wanted = (float) (Math.atan2(offset.z, offset.x) * Mth.RAD_TO_DEG) - 90.0F;
            float yaw = AngleCompat.approachDegrees(this.rotationYaw, wanted, maxTurn);
            this.rotationYaw = yaw;
            this.renderYawOffset = yaw;
            this.rotationYawHead = yaw;
        }

        if (this.isClinging()) {
            Vec3d normal = VecCompat.normal(this.getAttachFace());
            Vec3d along = offset.subtract(normal.scale(offset.dotProduct(normal)));

            if (McCompat.lengthSqr(along) > 0.01D) {
                this.setCrawlForward(along.normalize());
            }
        }

        facingTicks = FACING_TICKS;
        dataManager.set(DATA_FACING_TARGET, true);
    }

    private void tickFacing() {
        if (facingTicks > 0 && --facingTicks == 0) {
            dataManager.set(DATA_FACING_TARGET, false);
        }
    }

    @Override
    protected EntityBodyHelper createBodyHelper() {
        return new AlienBodyControl(this);
    }

    public void setClinging(boolean clinging, EnumFacing attach) {
        dataManager.set(DATA_CLINGING, clinging);
        dataManager.set(DATA_ATTACH_FACE, attach);

        if (clinging) {
            this.setCompact(true);
            this.fallDistance = 0.0F;
        }
    }

    public void setCompact(boolean compact) {
        if (this.isCompact() != compact) {
            dataManager.set(DATA_COMPACT, compact);
            this.refreshDimensions();
        }
    }

    public double getCrawlHalf() {
        return this.getCrawlSize() * 0.5D;
    }

    public float getBodyScale() {
        return EntityCompat.getScale(this);
    }

    public float getUprightWidth() {
        return this.uprightWidth * this.getBodyScale();
    }

    public float getUprightHeight() {
        return this.uprightHeight * this.getBodyScale();
    }

    private float getCrawlSize() {
        return Math.min(CRAWL_SIZE, this.uprightWidth) * this.getBodyScale();
    }

    public void refreshDimensions() {
        if (this.uprightWidth <= 0.0F) {
            return;
        }

        float newWidth = this.isCompact() ? this.getCrawlSize() : this.getUprightWidth();
        float newHeight = this.isCompact() ? this.getCrawlSize() : this.getUprightHeight();

        if (newWidth == this.width && newHeight == this.height) {
            return;
        }

        this.width = newWidth;
        this.height = newHeight;
        this.setEntityBoundingBox(VecCompat.boxAt(this.getPositionVector(), newWidth, newHeight));
    }

    @Override
    public void notifyDataManagerChange(DataParameter<?> key) {
        super.notifyDataManagerChange(key);

        if (DATA_COMPACT.equals(key) && this.world.isRemote) {
            this.refreshDimensions();
        }
    }

    @Override
    public void addVelocity(double x, double y, double z) {
        if (!this.isOffFloor() && this.getPassengers().isEmpty()) {
            super.addVelocity(x, y, z);
        }
    }

    @Override
    public void travel(float strafe, float vertical, float forward) {
        if (!this.isClinging()) {
            super.travel(strafe, vertical, forward);
            return;
        }

        if (this.isServerWorld() || this.canPassengerSteer()) {
            this.move(MoverType.SELF, this.motionX, this.motionY, this.motionZ);
            McCompat.setMotion(this, Vec3d.ZERO);
            this.fallDistance = 0.0F;
        }

        this.updateLimbSwing();
    }

    protected void updateLimbSwing() {
        double deltaX = this.posX - this.prevPosX;
        double deltaZ = this.posZ - this.prevPosZ;
        float swing = Math.min(1.0F, (float) Math.sqrt(deltaX * deltaX + deltaZ * deltaZ) * 4.0F);

        this.prevLimbSwingAmount = this.limbSwingAmount;
        this.limbSwingAmount += (swing - this.limbSwingAmount) * 0.4F;
        this.limbSwing += this.limbSwingAmount;
    }

    public double getTravelSpeed() {
        return travelSpeed;
    }

    public double getMaxCrawlSpeed() {
        return Double.MAX_VALUE;
    }

    private void updateTravelSpeed() {
        Vec3d moved = this.getPositionVector().subtract(this.lastTickPosX, this.lastTickPosY, this.lastTickPosZ);
        double distance = this.isClinging() ? moved.lengthVector() : Math.sqrt(McCompat.horizontalLengthSqr(moved));
        travelSpeed += (distance - travelSpeed) * TRAVEL_SPEED_SMOOTHING;
    }

    protected void tickSurfaceNavigation() {
        SurfaceNavigator navigator = this.getSurfaceNavigator();

        if (navigator != null) {
            navigator.afterBrainTick();
        }
    }

    @Override
    public void onUpdate() {
        this.updateStepHeight();
        super.onUpdate();
        this.setAir(EntityCompat.MAX_AIR);

        if (this.world.isRemote) {
            updateTravelSpeed();
            surfaceOrientation.tick(
                this.isClinging(),
                this.getAttachFace(),
                this.getCrawlForward(),
                this.renderYawOffset,
                this.getPositionVector().distanceTo(new Vec3d(this.lastTickPosX, this.lastTickPosY, this.lastTickPosZ))
            );
        }

        if (!this.world.isRemote) {
            tickFacing();

            if (this.isBurning() && this.ticksExisted % 2 == 0) {
                MobUtils.spawnFireParticles(this, (WorldServer) this.world);
            }
            removeImmuneEffects();

            if (canBreakOutOfSuffocation()) {
                tickSuffocationEscape((WorldServer) this.world);
            }
        }

        if (moveAnalysis != null)
            moveAnalysis.update();

        if (this.isAIDisabled()) {
            float yaw = 90.0f;
            this.rotationYaw = yaw;
            this.prevRotationYaw = yaw;
            this.renderYawOffset = yaw;
            this.prevRenderYawOffset = yaw;
        }

        if (this.ticksExisted % 10 == 0) {
            this.refreshDimensions();
        }
    }

    private void removeImmuneEffects() {
        if (this.getActivePotionEffects().isEmpty()) {
            return;
        }

        for (PotionEffect effect : new ArrayList<>(this.getActivePotionEffects())) {
            if (ModTags.REMOVABLE_EFFECTS.contains(effect.getPotion())) {
                this.removePotionEffect(effect.getPotion());
            }
        }
    }

    protected boolean canBreakOutOfSuffocation() {
        return false;
    }

    private void tickSuffocationEscape(WorldServer level) {
        if (this.isAIDisabled() || this.noClip || !this.isEntityAlive() || this.isClinging()) {
            suffocationTicks = 0;
            return;
        }

        SuffocationScan scan = scanSuffocation(level);

        if (!scan.stuck()) {
            suffocationTicks = 0;
            return;
        }

        if (++suffocationTicks < SUFFOCATION_GRACE_TICKS) {
            return;
        }

        suffocationTicks = 0;

        if (!scan.breakable().isEmpty() && GriefingRules.canEntityGrief(level, this)) {
            for (BlockPos pos : scan.breakable()) {
                level.destroyBlock(pos, true);
            }
            return;
        }

        nudgeToFreeSpace(level);
    }

    private static final class SuffocationScan {

        private final boolean stuck;

        private final List<BlockPos> breakable;

        private SuffocationScan(boolean stuck, List<BlockPos> breakable) {
            this.stuck = stuck;
            this.breakable = breakable;
        }

        public boolean stuck() {
            return stuck;
        }

        public List<BlockPos> breakable() {
            return breakable;
        }
    }

    private SuffocationScan scanSuffocation(WorldServer level) {
        ArrayList<BlockPos> breakable = new ArrayList<BlockPos>();
        boolean stuck = false;
        float width = this.width * 0.8F;
        Vec3d eyes = McCompat.eyePosition(this);
        AxisAlignedBB eyeBox = new AxisAlignedBB(eyes, eyes).grow(width * 0.5D, 5.0E-7D, width * 0.5D);

        for (
            BlockPos.MutableBlockPos mutable : BlockPos.getAllInBoxMutable(
                new BlockPos(eyeBox.minX, eyeBox.minY, eyeBox.minZ),
                new BlockPos(eyeBox.maxX, eyeBox.maxY, eyeBox.maxZ)
            )
        ) {
            IBlockState state = level.getBlockState(mutable);

            if (BlockCompat.isAir(state) || !state.causesSuffocation())
                continue;

            if (ModTags.RESIN.contains(state) || ModTags.VENT_BLOCKS.contains(state))
                continue;

            if (!CollisionShape.of(level, mutable, this).intersects(eyeBox, mutable))
                continue;

            stuck = true;

            if (ProtectedBlocks.hardness(state, level, mutable) >= 0F) {
                breakable.add(mutable.toImmutable());
            }
        }

        return new SuffocationScan(stuck, breakable);
    }

    private void nudgeToFreeSpace(WorldServer level) {
        BlockPos origin = new BlockPos(this);
        Vec3d current = this.getPositionVector();

        Vec3d best = null;
        double bestScore = Double.MAX_VALUE;

        for (int dx = -NUDGE_RADIUS; dx <= NUDGE_RADIUS; dx++) {
            for (int dy = -NUDGE_RADIUS; dy <= NUDGE_RADIUS; dy++) {
                for (int dz = -NUDGE_RADIUS; dz <= NUDGE_RADIUS; dz++) {
                    Vec3d candidate = new Vec3d(
                        origin.getX() + dx + 0.5D,
                        origin.getY() + dy,
                        origin.getZ() + dz + 0.5D
                    );

                    double score = candidate.squareDistanceTo(current) - dy * 0.01D;
                    if (score >= bestScore)
                        continue;

                    if (!level.getCollisionBoxes(this, VecCompat.boxAt(candidate, this.width, this.height)).isEmpty())
                        continue;

                    best = candidate;
                    bestScore = score;
                }
            }
        }

        if (best == null)
            return;

        this.getNavigator().clearPath();
        McCompat.setMotion(this, Vec3d.ZERO);
        this.setPositionAndUpdate(best.x, best.y, best.z);
    }

    @Override
    public boolean canRenderOnFire() {
        return false;
    }

    @Override
    public void fall(float distance, float damageMultiplier) {
        if (distance > 12.0F) {
            super.fall(distance, damageMultiplier);
        }
    }

    protected int getDeathDuration() {
        return 40;
    }

    @Override
    protected void onDeathUpdate() {
        ++this.deathTime;

        if (this.deathTime < getDeathDuration()) {
            return;
        }

        if (!this.world.isRemote) {
            this.setDead();
            return;
        }

        if (this.deathTime == getDeathDuration()) {
            for (int i = 0; i < 20; i++) {
                this.world.spawnParticle(
                    EnumParticleTypes.EXPLOSION_NORMAL,
                    this.posX + (this.rand.nextFloat() * 2.0F - 1.0F) * this.width,
                    this.posY + this.rand.nextFloat() * this.height,
                    this.posZ + (this.rand.nextFloat() * 2.0F - 1.0F) * this.width,
                    this.rand.nextGaussian() * 0.02D,
                    this.rand.nextGaussian() * 0.02D,
                    this.rand.nextGaussian() * 0.02D
                );
            }
        }
    }

    @Override
    public void onDeath(DamageSource source) {
        rememberDeath(source);
        reportDeath(source);

        MobUtils.spawnAcid(source, this);
        super.onDeath(source);
    }

    @Override
    public boolean attackEntityFrom(DamageSource source, float amount) {
        if (source == DamageSource.IN_WALL) {
            return false;
        }

        if (this.isEntityAlive() && amount > 4F) {
            MobUtils.spawnAcid(source, this);
        }
        boolean hiding = this.isHiding();
        boolean hurt = super.attackEntityFrom(source, amount);

        if (hurt) {
            onHurtBy(source.getTrueSource(), amount);
        }

        if (hurt && hiding && source.getTrueSource() instanceof EntityLivingBase) {
            EntityLivingBase attacker = (EntityLivingBase) source.getTrueSource();
            hearNoise(attacker.getPositionVector());
            HiveAlarm.disturbNest(this, attacker.getPositionVector());
        }

        return hurt;
    }

    @Override
    protected boolean canDespawn() {
        return false;
    }

    @Override
    public boolean canBeLeashedTo(EntityPlayer player) {
        return false;
    }

    public float getFireToleranceNbt() {
        return dataManager.get(FIRE_TOLERANCE_NBT);
    }

    public void setFireToleranceNbt(float value) {
        dataManager.set(FIRE_TOLERANCE_NBT, Math.min(value, FleeFireAction.MAX_TOLERANCE));
    }

    public boolean isWrithing() {
        return dataManager.get(DATA_WRITHING);
    }

    public void setWrithing(boolean writhing) {
        dataManager.set(DATA_WRITHING, writhing);
    }

    public boolean isFireHardened() {
        return getFireToleranceNbt() >= FleeFireAction.MAX_TOLERANCE;
    }
}
