package mod.azure.ovomorphosis.ai.hive;

import net.minecraft.entity.player.EntityPlayer;
import net.minecraft.util.EnumFacing;
import net.minecraft.util.math.BlockPos;
import net.minecraft.world.EnumSkyBlock;
import net.minecraft.world.WorldServer;

import java.util.Random;
import javax.annotation.Nullable;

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

    public static boolean isHome(WorldServer level, BlockPos pos) {
        int furniture = 0;

        for (
            BlockPos spot : BlockPos.getAllInBox(
                pos.add(-HOME_REACH, -HOME_HEIGHT, -HOME_REACH),
                pos.add(HOME_REACH, HOME_HEIGHT, HOME_REACH)
            )
        ) {
            if (level.isBlockLoaded(spot) && level.getTileEntity(spot) != null && ++furniture >= HOME_FURNITURE) {
                return true;
            }
        }

        return false;
    }

    public static @Nullable BlockPos findSite(WorldServer level, EntityPlayer victim) {
        Random random = level.rand;
        BlockPos home = new BlockPos(victim);

        for (int attempt = 0; attempt < SITE_ATTEMPTS; attempt++) {
            BlockPos site = home.add(
                random.nextInt(SITE_REACH * 2 + 1) - SITE_REACH,
                random.nextInt(SITE_HEIGHT * 2 + 1) - SITE_HEIGHT,
                random.nextInt(SITE_REACH * 2 + 1) - SITE_REACH
            );

            if (site.distanceSq(home) >= MIN_PLAYER_DISTANCE_SQR && isSite(level, site)) {
                return site;
            }
        }

        return null;
    }

    public static @Nullable BlockPos findWall(WorldServer level, BlockPos site) {
        for (EnumFacing side : EnumFacing.HORIZONTALS) {
            BlockPos wall = site.offset(side);

            if (!HiveTerrain.isOpen(level, wall) && HiveTerrain.isDiggable(level, wall)) {
                return wall;
            }
        }

        return null;
    }

    public static @Nullable BlockPos findEntrance(WorldServer level, AbstractAlienEntity mob, BlockPos exit) {
        BlockPos standing = new BlockPos(mob);

        if (!HiveTerrain.isOpen(level, standing) || !HiveTerrain.isOpen(level, standing.up())) {
            return null;
        }

        BlockPos wall = findWall(level, standing);

        if (wall != null && !wall.equals(exit) && wall.distanceSq(exit) <= MAX_CRAWL_SQR) {
            return wall;
        }

        for (EnumFacing side : EnumFacing.HORIZONTALS) {
            BlockPos spot = standing.offset(side);

            if (isFloor(level, spot) && spot.distanceSq(exit) <= MAX_CRAWL_SQR) {
                return spot;
            }
        }

        return null;
    }

    public static HiveMemory breakIn(WorldServer level, BlockPos site, BlockPos entrance, BlockPos exit) {
        HiveMemory outpost = OvomorphosisSavedData.foundHive(level, site, true);
        placeVent(level, outpost, exit);
        placeVent(level, outpost, entrance);
        OvomorphosisSavedData.markHiveDirty(level);
        return outpost;
    }

    public static void furnish(WorldServer level, HiveMemory outpost, BlockPos site) {
        BlockPos web = findWebSpot(level, site);

        if (web != null) {
            level.setBlockState(web, BlockRegistry.RESIN_WEB_CROSS.getDefaultState());
            outpost.trackOwnedWebCross(web);
        }

        Random random = level.rand;

        for (int patch = 0; patch < RESIN_PATCHES; patch++) {
            BlockPos spot = site.add(
                random.nextInt(RESIN_REACH * 2 + 1) - RESIN_REACH,
                0,
                random.nextInt(RESIN_REACH * 2 + 1) - RESIN_REACH
            );

            if (isFloor(level, spot) && !ModTags.RESIN.contains(level.getBlockState(spot.down()))) {
                level.setBlockState(
                    spot,
                    BlockRegistry.RESIN.getDefaultState()
                        .withProperty(ResinBlock.LAYERS, 1 + random.nextInt(3))
                        .withProperty(ResinBlock.FACING, EnumFacing.getHorizontal(random.nextInt(4)))
                );
            }
        }

        OvomorphosisSavedData.markHiveDirty(level);
    }

    private static boolean isSite(WorldServer level, BlockPos site) {
        return level.isBlockLoaded(site) && isFloor(level, site) && HiveTerrain.isOpen(level, site.up())
            && HiveTerrain.depthBelowSurface(level, site) > 1
            && level.getLightFor(EnumSkyBlock.BLOCK, site) <= MAX_LIGHT
            && findWall(level, site) != null && findWebSpot(level, site) != null;
    }

    private static @Nullable BlockPos findWebSpot(WorldServer level, BlockPos site) {
        for (EnumFacing side : EnumFacing.HORIZONTALS) {
            BlockPos spot = site.offset(side);

            if (isFloor(level, spot) && HiveTerrain.isOpen(level, spot.up())) {
                return spot;
            }
        }

        return null;
    }

    private static boolean isFloor(WorldServer level, BlockPos pos) {
        BlockPos below = pos.down();
        return level.isBlockLoaded(pos) && HiveTerrain.isOpen(level, pos)
            && level.getBlockState(below).isSideSolid(level, below, EnumFacing.UP);
    }

    private static void placeVent(WorldServer level, HiveMemory outpost, BlockPos pos) {
        if (!HiveTerrain.isOpen(level, pos)) {
            level.destroyBlock(pos, true);
        }

        level.setBlockState(pos, BlockRegistry.RESIN_VENT.getDefaultState());
        outpost.registerVentBlock(pos);
    }
}
