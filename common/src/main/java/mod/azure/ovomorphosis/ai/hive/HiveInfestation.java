package mod.azure.ovomorphosis.ai.hive;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.LightLayer;
import org.jetbrains.annotations.Nullable;

import mod.azure.ovomorphosis.ai.util.HiveMemory;
import mod.azure.ovomorphosis.blocks.ResinBlock;
import mod.azure.ovomorphosis.data.OvomorphosisSavedData;
import mod.azure.ovomorphosis.entities.AbstractAlienEntity;
import mod.azure.ovomorphosis.registry.BlockRegistry;
import mod.azure.ovomorphosis.util.ModTags;

public final class HiveInfestation {

    private static final int HOME_REACH = 8;

    private static final int HOME_HEIGHT = 4;

    private static final int HOME_FURNITURE = 3;

    private static final int SITE_ATTEMPTS = 64;

    private static final int SITE_REACH = 16;

    private static final int SITE_HEIGHT = 5;

    private static final int MAX_LIGHT = 7;

    private static final double MIN_PLAYER_DISTANCE_SQR = 6.0D * 6.0D;

    private static final double MAX_CRAWL_SQR = 15.0D * 15.0D;

    private static final int RESIN_REACH = 2;

    private static final int RESIN_PATCHES = 7;

    private HiveInfestation() {}

    public static boolean isHome(ServerLevel level, BlockPos pos) {
        var furniture = 0;

        for (
            var spot : BlockPos.betweenClosed(
                pos.offset(-HOME_REACH, -HOME_HEIGHT, -HOME_REACH),
                pos.offset(HOME_REACH, HOME_HEIGHT, HOME_REACH)
            )
        ) {
            if (level.isLoaded(spot) && level.getBlockEntity(spot) != null && ++furniture >= HOME_FURNITURE) {
                return true;
            }
        }

        return false;
    }

    public static @Nullable BlockPos findSite(ServerLevel level, Player victim) {
        var random = level.getRandom();
        var home = victim.blockPosition();

        for (var attempt = 0; attempt < SITE_ATTEMPTS; attempt++) {
            var site = home.offset(
                random.nextInt(SITE_REACH * 2 + 1) - SITE_REACH,
                random.nextInt(SITE_HEIGHT * 2 + 1) - SITE_HEIGHT,
                random.nextInt(SITE_REACH * 2 + 1) - SITE_REACH
            );

            if (site.distSqr(home) >= MIN_PLAYER_DISTANCE_SQR && isSite(level, site)) {
                return site;
            }
        }

        return null;
    }

    public static @Nullable BlockPos findWall(ServerLevel level, BlockPos site) {
        for (var side : Direction.Plane.HORIZONTAL) {
            var wall = site.relative(side);

            if (!HiveTerrain.isOpen(level, wall) && HiveTerrain.isDiggable(level, wall)) {
                return wall;
            }
        }

        return null;
    }

    public static @Nullable BlockPos findEntrance(ServerLevel level, AbstractAlienEntity mob, BlockPos exit) {
        var standing = mob.blockPosition();

        if (!HiveTerrain.isOpen(level, standing) || !HiveTerrain.isOpen(level, standing.above())) {
            return null;
        }

        var wall = findWall(level, standing);

        if (wall != null && !wall.equals(exit) && wall.distSqr(exit) <= MAX_CRAWL_SQR) {
            return wall;
        }

        for (var side : Direction.Plane.HORIZONTAL) {
            var spot = standing.relative(side);

            if (isFloor(level, spot) && spot.distSqr(exit) <= MAX_CRAWL_SQR) {
                return spot;
            }
        }

        return null;
    }

    public static HiveMemory breakIn(ServerLevel level, BlockPos site, BlockPos entrance, BlockPos exit) {
        var outpost = OvomorphosisSavedData.foundHive(level, site, true);
        placeVent(level, outpost, exit);
        placeVent(level, outpost, entrance);
        OvomorphosisSavedData.markHiveDirty(level);
        return outpost;
    }

    public static void furnish(ServerLevel level, HiveMemory outpost, BlockPos site) {
        var web = findWebSpot(level, site);

        if (web != null) {
            level.setBlockAndUpdate(web, BlockRegistry.RESIN_WEB_CROSS.get().defaultBlockState());
            outpost.trackOwnedWebCross(web);
        }

        var random = level.getRandom();

        for (var patch = 0; patch < RESIN_PATCHES; patch++) {
            var spot = site.offset(
                random.nextInt(RESIN_REACH * 2 + 1) - RESIN_REACH,
                0,
                random.nextInt(RESIN_REACH * 2 + 1) - RESIN_REACH
            );

            if (isFloor(level, spot) && !level.getBlockState(spot.below()).is(ModTags.RESIN)) {
                level.setBlockAndUpdate(
                    spot,
                    BlockRegistry.RESIN.get()
                        .defaultBlockState()
                        .setValue(ResinBlock.LAYERS, 1 + random.nextInt(3))
                        .setValue(ResinBlock.FACING, Direction.from2DDataValue(random.nextInt(4)))
                );
            }
        }

        OvomorphosisSavedData.markHiveDirty(level);
    }

    private static boolean isSite(ServerLevel level, BlockPos site) {
        return level.isLoaded(site) && isFloor(level, site) && HiveTerrain.isOpen(level, site.above())
            && HiveTerrain.depthBelowSurface(level, site) > 1
            && level.getBrightness(LightLayer.BLOCK, site) <= MAX_LIGHT
            && findWall(level, site) != null && findWebSpot(level, site) != null;
    }

    private static @Nullable BlockPos findWebSpot(ServerLevel level, BlockPos site) {
        for (var side : Direction.Plane.HORIZONTAL) {
            var spot = site.relative(side);

            if (isFloor(level, spot) && HiveTerrain.isOpen(level, spot.above())) {
                return spot;
            }
        }

        return null;
    }

    private static boolean isFloor(ServerLevel level, BlockPos pos) {
        var below = pos.below();
        return level.isLoaded(pos) && HiveTerrain.isOpen(level, pos)
            && level.getBlockState(below).isFaceSturdy(level, below, Direction.UP);
    }

    private static void placeVent(ServerLevel level, HiveMemory outpost, BlockPos pos) {
        if (!HiveTerrain.isOpen(level, pos)) {
            level.destroyBlock(pos, true);
        }

        level.setBlockAndUpdate(pos, BlockRegistry.RESIN_VENT.get().defaultBlockState());
        outpost.registerVentBlock(pos);
    }
}
