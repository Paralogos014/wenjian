package wenjian.reader;

import java.io.IOException;
import java.nio.file.*;
import java.util.*;
import java.util.concurrent.atomic.AtomicReference;
import javax.imageio.ImageIO;
import java.io.ByteArrayOutputStream;
import java.awt.image.BufferedImage;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.io.TempDir;
import static org.junit.jupiter.api.Assertions.*;
import static wenjian.reader.PageTransfer.*;

/** Exercises the same edition, server sender, local cache and missed-page paths used by the mod.
 * Models held item references. No game or local developer PDFs are needed. */
class EventReadingTest {
    @TempDir Path tmp;

    @Test void soloRenameCannotReadAnEventEvenWithTheWholePublicCache() throws Exception {
        Path src=Files.createDirectory(tmp.resolve("host"));
        Path event=tmp.resolve("export");
        Files.write(src.resolve("代号 07.pdf"),EventPackTest.fixture(0));
        var pack=EventPack.build(src,event);
        var solo=Files.createDirectory(tmp.resolve("solo"));
        Path books=Files.createDirectory(solo.resolve("wenjian"));
        try(var host=new Shelf(src);var local=new Shelf(books)){
            var edition=host.inspect("代号 07");
            assertEquals(Publication.Route.BIND,Publication.route(false,true,true,false,true));
            assertThrows(IOException.class,()->local.inspect("代号 07"));
            var grant=pack.lookup(edition,1);
            var page=event.resolve("client").resolve(PageSeals.filename(grant.id()));
            Files.copy(page,books.resolve("代号 07.pdf"));
            assertThrows(Exception.class,()->local.inspect("代号 07"));
            // Even a local world supplied with this server directory must not initialize event mode.
            Files.move(event.resolve("server"),solo.resolve("wenjian-event"));
            var delivery=HostPages.open(false,solo);
            assertEquals(0,delivery.size());
            assertNull(delivery.find(local,edition,1));
            assertNull(HostPages.direct(true).find(host,edition,1));
            // An independently authored local file may have the same title without opening the event edition.
            Files.write(books.resolve("代号 07.pdf"),EventPackTest.fixture(2));
            var own=local.inspect("代号 07");
            assertNotEquals(edition,own);
            assertThrows(IOException.class,()->local.page(edition,1));
            assertNotNull(local.page(own,1).picture());
            assertNull(pack.lookup(own,1));
        }
    }

    private static byte[] sample() throws Exception{
        var image=new BufferedImage(200,150,BufferedImage.TYPE_INT_RGB);
        var pixels=new Random(198);
        for(int y=0;y<150;y++)for(int x=0;x<200;x++)image.setRGB(x,y,pixels.nextInt());
        var out=new ByteArrayOutputStream();
        ImageIO.write(image,"png",out);
        return out.toByteArray();
    }

    @Test void holdingTheSameCopyAgainRequiresAFreshSession() throws Exception {
        UUID alice=UUID.randomUUID(),bob=UUID.randomUUID();
        Object book=new Object();
        var a=new AtomicReference<>(book);
        var b=new AtomicReference<>();
        var sealed=PageSeals.seal(sample());
        try(var old=new Sender(alice,2,()->a.get()==book)){
            var first=new Request(old.session(),1,1);
            assertTrue(old.request(alice,first));
            assertNotNull(old.grant(alice,first,sealed.grant()));
            a.set(null);b.set(book);
            assertFalse(old.fallback(alice,first));
            assertFalse(old.request(alice,new Request(old.session(),2,2)));
            try(var now=new Sender(bob,2,()->b.get()==book)){
                assertFalse(now.request(bob,first));
                var next=new Request(now.session(),1,2);
                assertTrue(now.request(bob,next));
                assertNull(now.grant(alice,next,sealed.grant()));
                assertNotNull(now.grant(bob,next,sealed.grant()));
            }
            a.set(book);
            assertFalse(old.request(alice,new Request(old.session(),3,1)));
        }
    }

    @Test void losingCopyWhileEditionIsCheckedOrScreenClosesStopsDispatch()throws Exception{
        var grant=PageSeals.seal(sample()).grant();
        UUID player=UUID.randomUUID();
        for(int cause=0;cause<3;cause++){
            Object book=new Object();
            var hand=new AtomicReference<>(book);
            try(var s=new Sender(player,2,()->hand.get()==book)){
                var first=new Request(s.session(),1,1);
                assertTrue(s.request(player,first));
                switch(cause){
                    case 0 -> hand.set(new Object()); // replacement copy
                    case 1 -> s.close();
                    case 2 -> assertTrue(s.request(player,new Request(s.session(),2,2)));
                }
                assertNull(s.grant(player,first,grant));
                assertFalse(s.fallback(player,first));
                assertNull(s.next(player));
            }
        }
    }

    @Test void missingOrCorruptFilesFallBackOnceToSameRequestWithNoRetargeting()throws Exception {
        var png=sample();
        var sealed=PageSeals.seal(png);
        UUID player=UUID.randomUUID();
        try(var s=new Sender(player,2,()->true)){
            var r=new Request(s.session(),1,1);
            assertTrue(s.request(player,r));
            assertFalse(s.fallback(player,r));
            byte[] ticket=s.grant(player,r,sealed.grant());
            assertEquals(48,ticket.length);
            assertThrows(IOException.class,()->PageSeals.read(tmp,ticket));
            var file=tmp.resolve(PageSeals.filename(sealed.grant().id()));
            var bad=sealed.blob().clone();
            bad[bad.length-1]^=1;
            Files.write(file,bad);
            assertThrows(IOException.class,()->PageSeals.read(tmp,ticket));
            Files.write(file,sealed.blob());
            assertArrayEquals(png,PageSeals.read(tmp,ticket));
            assertFalse(s.fallback(UUID.randomUUID(),r));
            assertFalse(s.fallback(player,new Request(r.session(),r.revision(),2)));
            assertFalse(s.fallback(player,new Request(r.session(),2,1)));
            assertFalse(s.rendered(r,png));
            assertTrue(s.fallback(player,r));
            assertFalse(s.fallback(player,r));
            assertTrue(s.rendered(r,png));
            try(var receiver=new Receiver()){
                receiver.expect(r);
                byte[] image=null;
                for(var chunk=s.next(player);chunk!=null;chunk=s.next(player))image=receiver.receive(chunk);
                assertArrayEquals(png,image);
            }
            assertFalse(s.rendered(r,png));
            assertNull(s.grant(player,r,sealed.grant()));
        }
    }

    @Test void independentEditionsNeverSharePageCredentials() throws Exception{
        byte[] png=sample();
        var a=PageSeals.seal(png);var b=PageSeals.seal(png);
        assertNotEquals(a.grant().id(),b.grant().id());
        assertFalse(Arrays.equals(a.grant().key(),b.grant().key()));
        assertThrows(IOException.class,()->PageSeals.open(a.grant(),b.blob()));
        assertThrows(IOException.class,()->PageSeals.open(new PageSeals.Grant(b.grant().id(),a.grant().key()),a.blob()));
        assertThrows(IOException.class,()->PageSeals.read(tmp,new byte[49]));
        assertThrows(IOException.class,()->PageSeals.open(a.grant(),new byte[16]));
    }
}
