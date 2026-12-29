package wenjian;

import java.util.*;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.neoforged.neoforge.network.registration.PayloadRegistrar;
import wenjian.api.CardFace;

/** Invitations never contain card data. Clients can only answer a server-issued session. */
public final class CardWire {
    private CardWire() {}
    public static final int INVITE=0,OPEN=1,END=2;
    public record Answer(UUID session,boolean accept) implements CustomPacketPayload {
        static final Type<Answer> ID=new Type<>(ResourceLocation.fromNamespaceAndPath("wenjian","answer"));
        static final StreamCodec<RegistryFriendlyByteBuf,Answer> CODEC=StreamCodec.of(
            (b,v)->{b.writeUUID(v.session);b.writeBoolean(v.accept);},b->new Answer(b.readUUID(),b.readBoolean()));
        @Override public Type<Answer> type(){return ID;}
    }
    public record Notice(UUID session,int kind,String sender,int ticks,CardFace face,UUID reference) implements CustomPacketPayload {
        public Notice {
            if(kind<INVITE || kind>END || ticks<0 || ticks>600 || (kind==OPEN)!=(face!=null) || (kind==OPEN)!=(reference!=null) || sender.length()>32)
                throw new IllegalArgumentException("card message");
        }
        static final Type<Notice> ID=new Type<>(ResourceLocation.fromNamespaceAndPath("wenjian","presentation"));
        static final StreamCodec<RegistryFriendlyByteBuf,Notice> CODEC=StreamCodec.of((b,v)->{
            b.writeUUID(v.session); b.writeByte(v.kind); b.writeUtf(v.sender,32); b.writeVarInt(v.ticks);
            if(v.face!=null){writeFace(b,v.face);b.writeUUID(v.reference);}
        },b->{
            var session=b.readUUID();
            int kind=b.readUnsignedByte();
            return new Notice(session,kind,b.readUtf(32),b.readVarInt(),kind==OPEN?readFace(b):null,kind==OPEN?b.readUUID():null);
        });
        @Override public Type<Notice> type(){return ID;}
    }
    private static void writeFace(RegistryFriendlyByteBuf b,CardFace f){
        b.writeUtf(f.style(),24); b.writeUtf(f.title(),32); b.writeUtf(f.name(),32);
        b.writeUtf(f.subtitle(),48); b.writeUtf(f.number(),32); b.writeUtf(f.issuer(),48); b.writeUtf(f.portrait(),128);
        b.writeByte(f.front().size()); for(String line:f.front())b.writeUtf(line,48);
        b.writeByte(f.back().size()); for(String line:f.back())b.writeUtf(line,64);
    }
    private static List<String> lines(RegistryFriendlyByteBuf b,int limit,int width){
        int count=b.readUnsignedByte();
        if(count>limit)throw new IllegalArgumentException("too many rows");
        var rows=new ArrayList<String>(count);
        for(int i=0;i<count;i++)rows.add(b.readUtf(width));
        return rows;
    }
    private static CardFace readFace(RegistryFriendlyByteBuf b){
        return new CardFace(b.readUtf(24),b.readUtf(32),b.readUtf(32),b.readUtf(48),b.readUtf(32),
                b.readUtf(48),b.readUtf(128),lines(b,3,48),lines(b,6,64));
    }
    static java.util.function.BiConsumer<Notice,Object> display=(msg,origin)->{};
    static void register(PayloadRegistrar registrar){
        registrar.playToServer(Answer.ID,Answer.CODEC,(answer,ctx)->ctx.enqueueWork(()->{
            if(Wenjian.cards!=null && ctx.player() instanceof ServerPlayer p && p.connection==ctx.listener())
                Wenjian.cards.reply(p,answer);
        }));
        registrar.playToClient(Notice.ID,Notice.CODEC,(msg,ctx)->ctx.enqueueWork(()->display.accept(msg,ctx.listener())));
    }
}
