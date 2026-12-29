package wenjian;

import java.util.*;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.neoforged.neoforge.network.event.RegisterPayloadHandlersEvent;
import wenjian.reader.PageTransfer;

public final class Wire {
    private Wire(){}
    static java.util.function.BiConsumer<Output,Object> display=(msg,origin)->{};
    public static final int TURN=0, SAVE=1, SIGN=2, EXIT=3, MISS=4;
    public static final int OPEN=0, TEXT=1, IMAGE=2, END=3, TICKET=4;
    public record Input(UUID session,long revision,int op,int page,String text) implements CustomPacketPayload {
        static final Type<Input> ID=new Type<>(ResourceLocation.fromNamespaceAndPath("wenjian","request"));
        static final StreamCodec<RegistryFriendlyByteBuf,Input> CODEC=StreamCodec.of(
            (b,v)->{b.writeUUID(v.session);b.writeLong(v.revision);b.writeByte(v.op);b.writeVarInt(v.page);b.writeUtf(v.text,256);},
            b->new Input(b.readUUID(),b.readLong(),b.readUnsignedByte(),b.readVarInt(),b.readUtf(256)));
        @Override public Type<Input> type(){return ID;}
    }
    public record Output(UUID session,long revision,int op,int page,int offset,int total,String text,byte[] data) implements CustomPacketPayload {
        static final Type<Output> ID=new Type<>(ResourceLocation.fromNamespaceAndPath("wenjian","leaf"));
        static final StreamCodec<RegistryFriendlyByteBuf,Output> CODEC=StreamCodec.of(
            (b,v)->{b.writeUUID(v.session);b.writeLong(v.revision);b.writeByte(v.op);b.writeVarInt(v.page);
                b.writeVarInt(v.offset);b.writeVarInt(v.total);b.writeUtf(v.text,2048);b.writeByteArray(v.data);},
            b->new Output(b.readUUID(),b.readLong(),b.readUnsignedByte(),b.readVarInt(),b.readVarInt(),b.readVarInt(),
                b.readUtf(2048),b.readByteArray(PageTransfer.PART_BYTES)));
        @Override public Type<Output> type(){return ID;}
    }
    static void register(RegisterPayloadHandlersEvent event){
        var r=event.registrar(Wenjian.PROTOCOL);
        CardWire.register(r);
        r.playToServer(Input.ID,Input.CODEC,(in,ctx)->ctx.enqueueWork(()->{
            if(Wenjian.desk!=null && ctx.player() instanceof ServerPlayer p && p.connection==ctx.listener())Wenjian.desk.handle(p,in);
        }));
        r.playToClient(Output.ID,Output.CODEC,(out,ctx)->ctx.enqueueWork(()->display.accept(out,ctx.listener())));
    }
}
