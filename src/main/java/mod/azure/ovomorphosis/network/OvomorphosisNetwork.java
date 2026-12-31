package mod.azure.ovomorphosis.network;

import net.minecraft.entity.Entity;
import net.minecraft.entity.EntityLivingBase;
import net.minecraft.entity.player.EntityPlayerMP;
import net.minecraft.world.WorldServer;
import net.minecraftforge.fml.common.network.NetworkRegistry;
import net.minecraftforge.fml.common.network.simpleimpl.IMessage;
import net.minecraftforge.fml.common.network.simpleimpl.SimpleNetworkWrapper;
import net.minecraftforge.fml.relauncher.Side;

import mod.azure.ovomorphosis.CommonMod;

public final class OvomorphosisNetwork {

    private static final SimpleNetworkWrapper CHANNEL = NetworkRegistry.INSTANCE.newSimpleChannel(CommonMod.MOD_ID);

    private OvomorphosisNetwork() {}

    public static void initialize() {
        CHANNEL.registerMessage(
            EggmorphProgressMessage.Handler.class,
            EggmorphProgressMessage.class,
            0,
            Side.CLIENT
        );
        CHANNEL.registerMessage(HeadDataMessage.Handler.class, HeadDataMessage.class, 1, Side.CLIENT);
        CHANNEL.registerMessage(BurstingMessage.Handler.class, BurstingMessage.class, 2, Side.CLIENT);
    }

    public static void sendEggmorphProgress(int entityId, float progress, Entity entity) {
        sendToTracking(new EggmorphProgressMessage(entityId, progress), entity);
    }

    public static void sendBursting(EntityLivingBase host, boolean bursting) {
        sendToTracking(new BurstingMessage(host.getEntityId(), bursting), host);
    }

    public static void sendHeadData(EntityPlayerMP player) {
        CHANNEL.sendTo(HeadDataMessage.fromCurrent(), player);
    }

    private static void sendToTracking(IMessage message, Entity entity) {
        if (!(entity.world instanceof WorldServer)) {
            return;
        }
        CHANNEL.sendToAllTracking(message, entity);
        if (entity instanceof EntityPlayerMP) {
            CHANNEL.sendTo(message, (EntityPlayerMP) entity);
        }
    }
}
