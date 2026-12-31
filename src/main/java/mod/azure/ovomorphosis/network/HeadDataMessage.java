package mod.azure.ovomorphosis.network;

import io.netty.buffer.ByteBuf;
import net.minecraft.network.PacketBuffer;
import net.minecraft.util.ResourceLocation;
import net.minecraftforge.fml.common.network.simpleimpl.IMessage;
import net.minecraftforge.fml.common.network.simpleimpl.IMessageHandler;
import net.minecraftforge.fml.common.network.simpleimpl.MessageContext;

import java.util.Collections;
import java.util.HashMap;
import java.util.Map;

import mod.azure.ovomorphosis.Ovomorphosis;
import mod.azure.ovomorphosis.client.facehugger.EntityHeadData;

public class HeadDataMessage implements IMessage {

    private static final int MAX_ID_LENGTH = 256;

    private Map<ResourceLocation, EntityHeadData> heads = Collections.emptyMap();

    private Map<ResourceLocation, EntityHeadData> babyHeads = Collections.emptyMap();

    public static HeadDataMessage fromCurrent() {
        HeadDataMessage message = new HeadDataMessage();
        message.heads = EntityHeadData.ENTITY_HEAD_DATA_BY_TYPE;
        message.babyHeads = EntityHeadData.BABY_HEAD_DATA_BY_TYPE;
        return message;
    }

    @Override
    public void fromBytes(ByteBuf buf) {
        PacketBuffer buffer = new PacketBuffer(buf);
        heads = readHeads(buffer);
        babyHeads = readHeads(buffer);
    }

    @Override
    public void toBytes(ByteBuf buf) {
        PacketBuffer buffer = new PacketBuffer(buf);
        writeHeads(buffer, heads);
        writeHeads(buffer, babyHeads);
    }

    private static Map<ResourceLocation, EntityHeadData> readHeads(PacketBuffer buffer) {
        int count = buffer.readVarInt();
        Map<ResourceLocation, EntityHeadData> map = new HashMap<>();
        for (int i = 0; i < count; i++) {
            ResourceLocation id = new ResourceLocation(buffer.readString(MAX_ID_LENGTH));
            map.put(id, EntityHeadData.read(buffer));
        }
        return map;
    }

    private static void writeHeads(PacketBuffer buffer, Map<ResourceLocation, EntityHeadData> heads) {
        buffer.writeVarInt(heads.size());
        heads.forEach((id, data) -> {
            buffer.writeString(id.toString());
            data.write(buffer);
        });
    }

    public static class Handler implements IMessageHandler<HeadDataMessage, IMessage> {

        @Override
        public IMessage onMessage(HeadDataMessage message, MessageContext context) {
            Ovomorphosis.proxy.runOnClient(
                context,
                () -> EntityHeadData.replaceAll(message.heads, message.babyHeads)
            );
            return null;
        }
    }
}
