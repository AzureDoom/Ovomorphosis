package mod.azure.ovomorphosis.network;

import io.netty.buffer.ByteBuf;
import net.minecraftforge.fml.common.network.simpleimpl.IMessage;
import net.minecraftforge.fml.common.network.simpleimpl.IMessageHandler;
import net.minecraftforge.fml.common.network.simpleimpl.MessageContext;

import mod.azure.ovomorphosis.Ovomorphosis;
import mod.azure.ovomorphosis.client.layer.EggmorphRenderState;

public class EggmorphProgressMessage implements IMessage {

    private int entityId;

    private float progress;

    public EggmorphProgressMessage() {}

    public EggmorphProgressMessage(int entityId, float progress) {
        this.entityId = entityId;
        this.progress = progress;
    }

    @Override
    public void fromBytes(ByteBuf buf) {
        entityId = buf.readInt();
        progress = buf.readFloat();
    }

    @Override
    public void toBytes(ByteBuf buf) {
        buf.writeInt(entityId);
        buf.writeFloat(progress);
    }

    public static class Handler implements IMessageHandler<EggmorphProgressMessage, IMessage> {

        @Override
        public IMessage onMessage(EggmorphProgressMessage message, MessageContext context) {
            Ovomorphosis.proxy.runOnClient(context, () -> {
                if (message.progress <= 0.0F) {
                    EggmorphRenderState.clear(message.entityId);
                } else {
                    EggmorphRenderState.set(message.entityId, message.progress);
                }
            });
            return null;
        }
    }
}
