package wenjian;

import static org.junit.jupiter.api.Assertions.*;
import io.netty.buffer.Unpooled;
import java.util.*;
import net.minecraft.core.RegistryAccess;
import net.minecraft.network.RegistryFriendlyByteBuf;
import org.junit.jupiter.api.Test;
import wenjian.api.CardFace;
import static wenjian.CardWire.*;

class PresentationTest {
    static final UUID A=new UUID(199,1), B=new UUID(199,2);
    static final CardFace FACE=new CardFace("identity","身份证","测试人员","籍贯未填","ID-1","登记处","",
            List.of("正面"), List.of("背面","不授予操作权限"));

    @Test void onlyInvitedReaderCanAcceptOnceAndDuplicateDoesNotExtendThirtySeconds(){
        Presentation v=new Presentation(A,true,90);
        assertFalse(v.open());
        assertFalse(v.answer(B,v.session,true,96,true));
        assertFalse(v.answer(A,B,true,98,true));
        assertTrue(v.answer(A,v.session,true,289,true));
        assertTrue(v.open());
        assertFalse(v.answer(A,v.session,true,888,true));
        assertTrue(v.live(888,true));
        assertFalse(v.live(889,true));
    }
    @Test void invitationExpiresAtTenSecondsIncludingAcrossTickRollover(){
        int start=Integer.MAX_VALUE-60;
        Presentation v=new Presentation(A,true,start);
        assertTrue(v.live(start+199,true));
        assertFalse(v.answer(A,v.session,true,start+200,true));
        assertFalse(v.open());
    }
    @Test void handoverBeforeOrAfterAcceptanceIsFinal(){
        for(boolean accepted:List.of(false,true)){
            Presentation v=new Presentation(A,true,0);
            if(accepted)assertTrue(v.answer(A,v.session,true,5,true));
            assertFalse(v.live(6,false));
            assertFalse(v.answer(A,v.session,true,7,true));
            assertFalse(v.open());
        }
    }
    @Test void selfReadCanBeClosedButNotByADifferentReader(){
        Presentation v=new Presentation(A,false,0);
        assertTrue(v.live(2000,true));
        assertFalse(v.answer(B,v.session,false,2001,true));
        assertTrue(v.open());
        assertFalse(v.answer(A,v.session,false,2002,true));
        assertFalse(v.open());
    }
    @Test void inviteHasNoPrintOrNotebookReferenceAndOnlyOpenCanCarryBoth(){
        var invite=new Notice(A,INVITE,"Sender",200,null,null);
        var open=new Notice(A,OPEN,"Sender",600,FACE,B);
        var end=new Notice(A,END,"",0,null,null);
        for(Notice n:List.of(invite,open,end)){
            var b=new RegistryFriendlyByteBuf(Unpooled.buffer(),RegistryAccess.EMPTY);
            try{
                Notice.CODEC.encode(b,n);
                if(n==invite) assertEquals(26,b.readableBytes());
                if(n==end) assertEquals(19,b.readableBytes());
                assertEquals(n,Notice.CODEC.decode(b));
                assertEquals(0,b.readableBytes());
            }finally{b.release();}
        }
        assertThrows(IllegalArgumentException.class,()->new Notice(A,INVITE,"x",200,FACE,B));
        assertThrows(IllegalArgumentException.class,()->new Notice(A,OPEN,"x",200,null,null));
    }
    @Test void noMemoryForDraftNoSignatureInTitleNoCredentialAsJournalId(){
        assertNull(ReadingMark.read(ReadingMark.forBook(A,true)));
        UUID key=ReadingMark.read(ReadingMark.forBook(A,false));
        assertNotNull(key);
        assertNotEquals(A,key);
        assertEquals(key,ReadingMark.read(ReadingMark.forBook(A,false)));
        assertNotEquals(key,ReadingMark.read(ReadingMark.forBook(B,false)));
        assertEquals("值班 · 记录",ReadingMark.title("值班 · 记录 · Author",2));
        assertEquals("值班 · 记录",ReadingMark.title("值班 · 记录",0));
    }
    @Test void facesHaveBoundedPlainTextAndLocalPortraitOnly(){
        assertThrows(IllegalArgumentException.class,()->new CardFace("a","a","n","s","id","i","https://example.com",List.of(),List.of()));
        assertThrows(IllegalArgumentException.class,()->new CardFace("a","a","n","s","id","i","",List.of("§k"),List.of()));
        assertThrows(IllegalArgumentException.class,()->new CardFace("a","a","n","s","id","i","",List.of(),Collections.nCopies(7,"x")));
    }
}
