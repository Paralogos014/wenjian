package wenjian.gru;

import java.util.*;
import net.minecraft.network.FriendlyByteBuf;
import io.netty.buffer.Unpooled;
import wenjian.reader.*;

/** No arbitrary paths or document names in client requests. */
final class Protocol {
    static final int OPEN=1,STYLE=2,TURN=3,GET=4,MISS=5,CLOSE=6,ACK=7,SYNC=8;
    static final int OFFER=10,HEADER=11,PART=12,END=13,ERROR=14,UNAVAILABLE=15;
    static final UUID NONE=new UUID(0,0);
    record Request(int op,UUID session,int revision,int number,String digest){
        FriendlyByteBuf encode(){
            var b=new FriendlyByteBuf(Unpooled.buffer());
            write(b);
            return b;
        }
        void write(FriendlyByteBuf b){
            b.writeByte(op);b.writeUUID(session);b.writeInt(revision);b.writeShort(number);b.writeUtf(digest,64);
        }
        static Request parse(FriendlyByteBuf b){
            if(b.readableBytes()>92)throw new IllegalArgumentException();
            var r=new Request(b.readUnsignedByte(),b.readUUID(),b.readInt(),b.readShort(),b.readUtf(64));
            if(b.isReadable()||r.revision<0||!r.digest.isEmpty()&&!r.digest.matches("[0-9a-f]{64}"))throw new IllegalArgumentException();
            return r;
        }
    }
    record Meta(UUID world,UUID key,UUID family,long serial,String title,int pages,boolean secret,boolean pdf,
                boolean important,long erase,boolean push,boolean event,long readUntil){
        Meta{
            if(pages<1||pages>512||pdf&&secret||serial<1||title.length()>160||erase<0||readUntil<0||event&&(!secret||push))throw new IllegalArgumentException();
        }
        boolean readable(long now){return readUntil==0||now<readUntil;}
        int count(){return pages+(pdf?1:0);}
        boolean expired(long now){return erase!=0&&now>=erase;}
        void write(FriendlyByteBuf b){
            b.writeUUID(world);b.writeUUID(key);b.writeUUID(family);b.writeLong(serial);b.writeUtf(title,160);
            b.writeShort(pages);b.writeBoolean(secret);b.writeBoolean(pdf);b.writeBoolean(important);
            b.writeLong(erase);b.writeBoolean(push);b.writeBoolean(event);b.writeLong(readUntil);
        }
        static Meta read(FriendlyByteBuf b){
            return new Meta(b.readUUID(),b.readUUID(),b.readUUID(),b.readLong(),b.readUtf(160),b.readUnsignedShort(),
                b.readBoolean(),b.readBoolean(),b.readBoolean(),b.readLong(),b.readBoolean(),b.readBoolean(),b.readLong());
        }
    }
    record Response(int op,UUID session,int revision,int page,int length,String text,byte[] data,Meta meta){
        FriendlyByteBuf encode(){
            var b=new FriendlyByteBuf(Unpooled.buffer());
            write(b);
            return b;
        }
        void write(FriendlyByteBuf b){
            b.writeByte(op);b.writeUUID(session);b.writeInt(revision);b.writeShort(page);b.writeInt(length);
            b.writeUtf(text,160);b.writeByteArray(data);if(op==OFFER)meta.write(b);
        }
        static Response parse(FriendlyByteBuf b){
            int op=b.readUnsignedByte();
            var msg=new Response(op,b.readUUID(),b.readInt(),b.readUnsignedShort(),b.readInt(),b.readUtf(160),
                b.readByteArray(PageTransfer.PART_BYTES),op==OFFER?Meta.read(b):null);
            if(b.isReadable()||msg.length<0||msg.length>Shelf.MAX_BYTES||msg.page>513)throw new IllegalArgumentException();
            return msg;
        }
    }
    static Response notice(int op,UUID session,String message){
        return new Response(op,session,0,0,0,message,new byte[0],null);
    }
    private Protocol(){}
}
