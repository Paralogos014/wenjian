package wenjian;

import io.netty.buffer.Unpooled;
import io.netty.handler.codec.DecoderException;
import java.util.Random;
import java.util.UUID;
import net.minecraft.core.RegistryAccess;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import org.junit.jupiter.api.Test;
import wenjian.reader.PageSeals;
import wenjian.reader.PageTransfer;
import static org.junit.jupiter.api.Assertions.*;
import static wenjian.Wire.*;

/** Native payload bodies only, before channel IDs, Minecraft framing and compression. */
class WireTest {
    private static final UUID SESSION=new UUID(47,198);
    private static final long REVISION=4_294_967_298L;

    private static <T> T roundTrip(StreamCodec<RegistryFriendlyByteBuf,T> codec,T value,int bytes){
        var buf=new RegistryFriendlyByteBuf(Unpooled.buffer(),RegistryAccess.EMPTY);
        try{
            codec.encode(buf,value);
            assertEquals(bytes,buf.readableBytes());
            T restored=codec.decode(buf);
            assertEquals(0,buf.readableBytes());
            return restored;
        }finally{buf.release();}
    }

    @Test void ordinaryTurnAndCacheMissRetainTheExactSessionRevisionAndPage(){
        for(int page:new int[]{1,127,128,512}){
            for(int op:new int[]{TURN,MISS}){
                var req=new Input(SESSION,REVISION,op,page,"");
                assertEquals(req,roundTrip(Input.CODEC,req,page<128?27:28));
            }
        }
        var note=new Input(SESSION,REVISION,SAVE,1,"页".repeat(128));
        assertEquals(note,roundTrip(Input.CODEC,note,412)); // 384 UTF-8 bytes + two-byte length
    }

    @Test void pageGrantCarriesOnlyTheOpaqueTicketAndNoTitleOrImageOffsets(){
        // Session 16, revision 8, opcode 1, page 1 or 2, zero offset/total 2,
        // empty UTF prefix 1, byte array prefix 1 and the 48-byte ticket.
        assertEquals(48,PageSeals.TICKET_BYTES);
        byte[] sample=new byte[PageSeals.TICKET_BYTES];
        new Random(198).nextBytes(sample);
        for(int page:new int[]{1,127,128,512}){
            var grant=new Output(SESSION,REVISION,TICKET,page,0,0,"",sample);
            var decoded=roundTrip(Output.CODEC,grant,page<128?78:79);
            assertEquals(SESSION,decoded.session());
            assertEquals(REVISION,decoded.revision());
            assertEquals(TICKET,decoded.op());
            assertEquals(page,decoded.page());
            assertEquals(0,decoded.offset());
            assertEquals(0,decoded.total());
            assertEquals("",decoded.text());
            assertArrayEquals(sample,decoded.data());
        }
    }

    @Test void largestOrdinaryImageChunkStillFitsTheFallbackPath(){
        assertEquals(24*1024,PageTransfer.PART_BYTES);
        byte[] sample=new byte[PageTransfer.PART_BYTES];
        new Random(197).nextBytes(sample);
        var chunk=new Output(SESSION,REVISION,IMAGE,1,0,sample.length,"",sample);
        var restored=roundTrip(Output.CODEC,chunk,24*1024+34);
        assertEquals(IMAGE,restored.op());
        assertEquals(sample.length,restored.total());
        assertArrayEquals(sample,restored.data());
    }

    @Test void decoderRejectsPayloadsOneByteOverTheSharedLimit(){
        var buf=new RegistryFriendlyByteBuf(Unpooled.buffer(),RegistryAccess.EMPTY);
        try{
            byte[] excess=new byte[PageTransfer.PART_BYTES+1];
            for(int op:new int[]{IMAGE,TICKET}){
                buf.clear();
                Output.CODEC.encode(buf,new Output(SESSION,REVISION,op,1,0,0,"",excess));
                assertThrows(DecoderException.class,()->Output.CODEC.decode(buf));
            }
        }finally{buf.release();}
    }
}
