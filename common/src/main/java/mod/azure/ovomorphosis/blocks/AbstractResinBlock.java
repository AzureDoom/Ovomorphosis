package mod.azure.ovomorphosis.blocks;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.util.RandomSource;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.AreaEffectCloud;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.AABB;
import org.jetbrains.annotations.NotNull;

import mod.azure.ovomorphosis.CommonMod;
import mod.azure.ovomorphosis.ai.hive.HiveGrudges;
import mod.azure.ovomorphosis.data.OvomorphosisSavedData;
import mod.azure.ovomorphosis.entities.AbstractAlienEntity;
import mod.azure.ovomorphosis.util.ModTags;

public abstract class AbstractResinBlock extends Block {

    public AbstractResinBlock(Properties properties) {
        super(properties);
    }

    @Override
    public @NotNull BlockState playerWillDestroy(
        @NotNull Level level,
        @NotNull BlockPos pos,
        @NotNull BlockState state,
        @NotNull Player player
    ) {
        if (level instanceof ServerLevel serverLevel) {
            HiveGrudges.provoke(serverLevel, pos, player, HiveGrudges.RESIN_BROKEN);
        }

        return super.playerWillDestroy(level, pos, state, player);
    }

    @Override
    public void neighborChanged(
        @NotNull BlockState state,
        @NotNull Level level,
        @NotNull BlockPos pos,
        @NotNull Block neighborBlock,
        @NotNull BlockPos neighborPos,
        boolean movedByPiston
    ) {
        super.neighborChanged(state, level, pos, neighborBlock, neighborPos, movedByPiston);
        if (level.isClientSide())
            return;

        var neighborState = level.getBlockState(neighborPos);
        if (!neighborState.is(ModTags.FIRE_BLOCKS))
            return;

        var posHash = pos.asLong();
        if ((level.getGameTime() + posHash) % 200 != 0)
            return;

        if (level instanceof ServerLevel serverLevel) {
            var cloudExists = !serverLevel.getEntitiesOfClass(
                AreaEffectCloud.class,
                new AABB(pos).inflate(4.0)
            ).isEmpty();
            if (!cloudExists && CommonMod.getConfig().blockConfigs.enableSmokeResinBurning) {
                spawnToxicCloud(serverLevel, pos);
            }
        }
    }

    @Override
    public void randomTick(
        @NotNull BlockState state,
        @NotNull ServerLevel level,
        @NotNull BlockPos pos,
        @NotNull RandomSource random
    ) {
        var onFire = Direction.stream()
            .anyMatch(dir -> level.getBlockState(pos.relative(dir)).is(ModTags.FIRE_BLOCKS));
        if (!onFire)
            return;

        level.getEntitiesOfClass(
            LivingEntity.class,
            new AABB(pos).inflate(3.5),
            e -> !(e instanceof AbstractAlienEntity)
        ).forEach(e -> {
            e.addEffect(new MobEffectInstance(MobEffects.POISON, 80, 0));
            e.addEffect(new MobEffectInstance(MobEffects.WEAKNESS, 60, 0));
        });
    }

    private static void spawnToxicCloud(ServerLevel level, BlockPos pos) {
        var cloud = new AreaEffectCloud(level, pos.getX() + 0.5, pos.getY() + 1.0, pos.getZ() + 0.5);
        cloud.setRadius(3.5F);
        cloud.setRadiusOnUse(-0.1F);
        cloud.setWaitTime(10);
        cloud.setDuration(200);
        cloud.setRadiusPerTick(-cloud.getRadius() / cloud.getDuration());
        cloud.addEffect(new MobEffectInstance(MobEffects.POISON, 100, 1));
        cloud.addEffect(new MobEffectInstance(MobEffects.WEAKNESS, 100, 0));
        cloud.setParticle(ParticleTypes.CAMPFIRE_SIGNAL_SMOKE);
        level.addFreshEntity(cloud);
    }

    /**
     * Counts a resin structure block (per {@link ModTags#RESIN} — deliberately excludes vent blocks, which have their
     * own separate lifecycle in {@code VentBlock}) toward the nearest hive whenever one genuinely newly appears, so
     * {@code HiveMemory#isFullyDestroyed} has an accurate live count to check against. Mirrors {@link #onRemove}'s own
     * guard: only an actual change of block (not an in-place state change, e.g. {@link ResinBlock} incrementing its own
     * layer count) is counted, so growth/decay of an existing block is never double-counted as a new one.
     */
    @Override
    protected void onPlace(
        @NotNull BlockState state,
        @NotNull Level level,
        @NotNull BlockPos pos,
        @NotNull BlockState oldState,
        boolean movedByPiston
    ) {
        super.onPlace(state, level, pos, oldState, movedByPiston);
        if (
            !level.isClientSide()
                && !oldState.is(state.getBlock())
                && state.is(ModTags.RESIN)
                && level instanceof ServerLevel serverLevel
        ) {
            OvomorphosisSavedData.findNearestHive(serverLevel, pos)
                .ifPresent(hive -> {
                    hive.incrementStructureBlockCount();
                    OvomorphosisSavedData.markHiveDirty(serverLevel);
                });
        }
    }

    /**
     * Records a hive breach whenever an actual resin structure block (per {@link ModTags#RESIN} — deliberately excludes
     * vent blocks, which have their own separate lifecycle in {@code VentBlock}) is removed, so a mob can later be
     * dispatched to repair it (see {@code HiveMemory#recordBreach}), and decrements that hive's live structure-block
     * count — removing the hive from save data entirely once nothing of it is left standing (see
     * {@code OvomorphosisSavedData#removeHiveIfDestroyed}) so a newly created xenomorph can't join a dead hive. Shared
     * here (rather than duplicated across {@link ResinBlock}, {@code ResinWebFullBlock}, and the plain full-cube resin
     * block) since all of them extend this class and none currently override {@code onRemove} without still calling
     * {@code super}.
     * <p>
     * Guarded by {@code !state.is(newState.getBlock())} so an in-place state change (e.g. {@link ResinBlock}
     * incrementing its own layer count) is never mistaken for a breach — only an actual change of block counts.
     */
    @Override
    protected void onRemove(
        @NotNull BlockState state,
        @NotNull Level level,
        @NotNull BlockPos pos,
        @NotNull BlockState newState,
        boolean movedByPiston
    ) {
        if (
            !level.isClientSide()
                && !state.is(newState.getBlock())
                && state.is(ModTags.RESIN)
                && level instanceof ServerLevel serverLevel
        ) {
            OvomorphosisSavedData.findNearestHive(serverLevel, pos)
                .ifPresent(hive -> {
                    hive.recordBreach(serverLevel, pos);
                    hive.decrementStructureBlockCount();
                    if (!OvomorphosisSavedData.removeHiveIfDestroyed(serverLevel, hive)) {
                        OvomorphosisSavedData.markHiveDirty(serverLevel);
                    }
                });
        }
        super.onRemove(state, level, pos, newState, movedByPiston);
    }
}
