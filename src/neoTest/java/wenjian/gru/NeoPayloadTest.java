package wenjian.gru;

import io.netty.buffer.Unpooled;
import java.util.*;
import net.minecraft.core.RegistryAccess;
import net.minecraft.network.RegistryFriendlyByteBuf;
import org.junit.jupiter.api.Test;
import static wenjian.gru.Protocol.*;
import static org.junit.jupiter.api.Assertions.*;

class NeoPayloadTest {
    @Test void openContainsNoTitleAndRejectsTrailingBytes(){
        var b=new RegistryFriendlyByteBuf(Unpooled.buffer(),RegistryAccess.EMPTY);
        try{
            var request=new Gru.Up(new Request(OPEN,NONE,0,1,""));
            Gru.Up.CODEC.encode(b,request);
            assertEquals(24,b.readableBytes());
            assertEquals(request,Gru.Up.CODEC.decode(b));
            Gru.Up.CODEC.encode(b,request);
            b.writeByte(1);
            assertThrows(IllegalArgumentException.class,()->Gru.Up.CODEC.decode(b));
        }finally{b.release();}
    }
    @Test void grantsSurviveDeferredEncoding(){
        var b=new RegistryFriendlyByteBuf(Unpooled.buffer(),RegistryAccess.EMPTY);
        try{
            byte[] grant=new byte[48];new Random(8).nextBytes(grant);
            byte[] expected=grant.clone();
            var header=new Gru.Down(new Response(HEADER,UUID.randomUUID(),7,1,0,"",grant,null));
            Arrays.fill(grant,(byte)0);
            Gru.Down.CODEC.encode(b,header);
            var response=Gru.Down.CODEC.decode(b).message();
            assertEquals(7,response.revision());
            assertArrayEquals(expected,response.data());
            assertFalse(b.isReadable());
        }finally{b.release();}
    }
}
