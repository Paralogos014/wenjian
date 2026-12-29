package wenjian.gru;

import java.io.*;
import java.nio.*;
import java.nio.file.*;
import java.time.*;
import java.util.*;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.io.TempDir;
import wenjian.gru.DocumentPolicy.Cover;
import wenjian.reader.*;
import static org.junit.jupiter.api.Assertions.*;
import static wenjian.gru.Protocol.*;

class DeliveryTest {
    @TempDir Path world;
    Path pdf,cfg;
    static final long NOW=Instant.parse("2026-12-22T19:00:00Z").toEpochMilli();
    static final UUID WHO=UUID.randomUUID();
    private static byte[] fixture(int change)throws Exception{
        return wenjian.reader.SamplePdf.make(change);
    }
    @BeforeEach void prepare()throws Exception{
        var root=Files.createDirectory(world.resolve("wenjian"));
        pdf=Files.write(root.resolve("test.pdf"),fixture(0));cfg=root.resolve("test.json");
    }
    void policy(String extra)throws Exception{Files.writeString(cfg,"{\"id\":\"test\""+extra+"}");}
    @Test void defaultsAndTypes(){
        var p=DocumentPolicy.parse("{\"id\":\"manual\"}");
        assertTrue(p.confidential());assertFalse(p.allowBinding());assertFalse(p.savePdf());assertEquals("",p.dailyAt());
        for(var cover:Cover.values()){
            assertTrue(p.accepts(cover,1));assertEquals(cover==Cover.ARCHIVE,p.accepts(cover,2));
        }
        var restrict=DocumentPolicy.parse("{\"id\":\"manual\",\"carriers\":[\"form\",\"book\"]}");
        assertTrue(restrict.accepts(Cover.BOOK,2));assertFalse(restrict.accepts(Cover.FORM,2));
        assertTrue(restrict.accepts(Cover.FORM,1));assertFalse(restrict.accepts(Cover.ARCHIVE,1));
        for(String s:List.of("\"savePdf\":true","\"allowBinding\":\"false\"","\"distributionTtlHours\":-1",
             "\"deleteSource\":true","\"dailyAt\":\"25:00\"","\"carriers\":[\"typo\"]","\"unknown\":1"))
            assertThrows(RuntimeException.class,()->DocumentPolicy.parse("{\"id\":\"bad\","+s+"}"));
    }
    @Test void cooldownAndLateArrival()throws Exception{
        var c=new Cooldown<String>(2);c.put("a",100,30000);assertTrue(c.blocked("a",30099));
        assertFalse(c.blocked("a",30100));assertFalse(c.blocked("b",101));
        try(var lib=new Library(world,true)){
            assertThrows(IOException.class,()->lib.bind("late",NOW));
            Files.copy(pdf,pdf.resolveSibling("late.pdf"));
            assertThrows(IOException.class,()->lib.bind("late",NOW+29999));
            assertNotNull(lib.bind("late",NOW+30000));
            assertThrows(IOException.class,()->lib.bind("../test",NOW));
        }
    }
    @Test void noPushUntilExplicitThenReceiptsSurviveRestart()throws Exception{
        policy(",\"allowBinding\":true");
        UUID key;
        try(var lib=new Library(world,true)){
            lib.refresh(null,NOW);assertTrue(lib.list().current().isEmpty());
            var e=lib.bind("test",NOW);key=e.key();
            assertFalse(e.distributable(NOW));assertTrue(e.policy().allowBinding());
            lib.refresh("test",NOW);assertTrue(lib.list().read(key).distributable(NOW));
            lib.acknowledge(key,WHO);
        }
        try(var lib=new Library(world,true)){
            lib.refresh("all",NOW+5000);
            assertTrue(lib.received(key,WHO));assertFalse(lib.received(key,UUID.randomUUID()));
            assertEquals(key,lib.list().current().get("test.pdf").key());
            lib.withdraw("test");assertNull(lib.list().read(key));
        }
    }
    @Test void dailyExpiryAndNoSilentRenewal()throws Exception{
        policy(",\"dailyAt\":\"20:00\",\"distributionTtlHours\":1");
        try(var lib=new Library(world,true)){
            lib.refresh(null,NOW);assertFalse(lib.scheduled(NOW));assertTrue(lib.scheduled(NOW+3600000));
            assertFalse(lib.scheduled(NOW+3601000));
            var e=lib.list().current().get("test.pdf");
            assertTrue(e.distributable(NOW+7199999));assertFalse(e.distributable(NOW+7200000));
            assertTrue(e.live(NOW+7200000));assertFalse(lib.scheduled(NOW+90000000));
            lib.refresh("all",NOW+90000000);assertFalse(lib.list().read(e.key()).distributable(NOW+90000000));
        }
    }
    @Test void sourceDeletionChecksEditionAndIsOptIn()throws Exception{
        policy(",\"distributionTtlHours\":1,\"stopReading\":true,\"deleteSource\":true");
        try(var lib=new Library(world,true)){
            lib.refresh("all",NOW);
            var old=lib.list().current().get("test.pdf");assertTrue(old.live(NOW+3599999));
            Files.write(pdf,fixture(2));lib.expire(NOW+3600000);
            assertTrue(Files.exists(pdf));assertFalse(old.live(NOW+3600000));
            lib.refresh("all",NOW+3600000);lib.expire(NOW+7200000);
            assertTrue(Files.notExists(pdf));assertTrue(Files.exists(cfg));
        }
    }
    @Test void followedCopySurvivesWithdrawRepublishAndRestartWithoutNewReceipts()throws Exception{
        policy(",\"followLatest\":true,\"allowBinding\":true,\"confidential\":false,\"carriers\":[\"archive\"]");
        UUID original,current;
        try(var lib=new Library(world,true)){
            original=lib.bind("test",NOW,WHO,null,false,Cover.ARCHIVE).key();
            lib.refresh("test",NOW);
            lib.acknowledge(original,WHO);
            Files.write(pdf,fixture(7));
            lib.refresh(null,NOW+100);
            lib.refresh("test",NOW+200);
            current=lib.bind("test",NOW+300,WHO,null,false,Cover.ARCHIVE).key();
            assertNotEquals(original,current);
            lib.acknowledge(current,WHO);
            assertEquals(current,lib.list().read(original).key());
            lib.withdraw("test");
            assertNull(lib.list().read(original));
            assertNull(lib.list().read(current));
            lib.refresh(null,NOW+400);
            assertNull(lib.list().read(original));
            lib.refresh("test",NOW+500);
            assertEquals(lib.list().read(current),lib.list().read(original));
        }
        try(var lib=new Library(world,true)){
            lib.refresh(null,NOW+600);
            lib.refresh("all",NOW+700);
            assertEquals(current,lib.list().read(original).key());
            assertEquals(2,lib.list().versions().size());
            assertTrue(lib.received(original,WHO));assertTrue(lib.received(current,WHO));
            assertFalse(lib.received(current,UUID.randomUUID()));
            assertTrue(lib.list().versions().get(original).withdrawn());
            assertFalse(lib.list().versions().get(original).distributable(NOW+700));
        }
    }
    @Test void changedPolicyCannotRedirectAnOldBookToAnotherFamily()throws Exception{
        policy(",\"followLatest\":true,\"audience\":\"team:blue\"");
        try(var lib=new Library(world,true)){
            lib.refresh("all",NOW);
            var issued=lib.list().current().get("test.pdf");
            policy(",\"followLatest\":true,\"confidential\":false,\"audience\":\"all\"");
            lib.refresh("all",NOW+100);
            assertNotEquals(issued.family(),lib.list().current().get("test.pdf").family());
            assertNull(lib.list().read(issued.key()));
        }
    }
    @Test void fixedVersionWithdrawalNeverReleasesTheOtherSnapshot()throws Exception{
        policy(",\"followLatest\":false");
        try(var lib=new Library(world,true)){
            lib.refresh("all",NOW);
            var a=lib.list().current().get("test.pdf");
            Files.write(pdf,fixture(3));lib.refresh("all",NOW+100);
            var b=lib.list().current().get("test.pdf");
            assertEquals(a,lib.list().read(a.key(),NOW+120));
            lib.withdraw("all");lib.refresh("test",NOW+200);
            assertNull(lib.list().read(a.key(),NOW+201));
            assertEquals(b.key(),lib.list().read(b.key(),NOW+201).key());
        }
    }
    @Test void oldHandleRequiresPublicationAndBothReadingGrants()throws Exception{
        policy(",\"followLatest\":true,\"audience\":\"team:blue\",\"carriers\":[\"archive\"],\"distributionTtlHours\":1,\"stopReading\":true");
        try(var lib=new Library(world,true)){
            lib.refresh("all",NOW);
            var a=lib.list().current().get("test.pdf");
            lib.withdraw("test");
            Files.write(pdf,fixture(5));
            lib.refresh(null,NOW+1000);
            assertNull(lib.list().read(a.key(),NOW+1000),"reload is not publication");
            lib.refresh("test",NOW+2000);
            var b=lib.list().current().get("test.pdf");
            assertEquals(b,lib.list().read(a.key(),NOW+3599999));
            assertTrue(b.policy().confidential());
            assertFalse(b.policy().eligible(WHO,"red"));assertTrue(b.policy().eligible(WHO,"blue"));
            assertFalse(b.policy().accepts(Cover.BINDER,b.ref().pages()));
            assertNull(lib.list().read(a.key(),NOW+3600000));
            assertEquals(b,lib.list().read(b.key(),NOW+3600000));
            assertNull(lib.list().read(b.key(),NOW+3602000));
            lib.refresh("test",NOW+3603000);
            assertNull(lib.list().read(a.key(),NOW+3603000));
        }
    }
    @Test void republishingAnotherSeriesDoesNotRestoreWithdrawnCopies()throws Exception{
        policy(",\"followLatest\":true");
        try(var lib=new Library(world,true)){
            lib.refresh("all",NOW);
            var a=lib.list().current().get("test.pdf");
            lib.withdraw("test");
            Files.writeString(cfg,"{\"id\":\"renamed\",\"followLatest\":true}");
            lib.refresh("renamed",NOW+100);
            assertNull(lib.list().read(a.key(),NOW+100));
            var b=lib.list().current().get("test.pdf");
            assertEquals(b,lib.list().read(b.key(),NOW+100));
        }
    }
    @Test void fixedAndDynamicEditions()throws Exception{
        for(boolean follow:List.of(false,true)){
            policy(",\"followLatest\":"+follow);
            try(var lib=new Library(world,true)){
                lib.refresh("all",NOW);
                var before=lib.list().current().get("test.pdf");
                var one=lib.asset(before,1,false);
                Files.write(pdf,fixture(follow?5:3));lib.refresh("all",NOW+100);
                var after=lib.list().current().get("test.pdf");
                assertNotEquals(after.key(),before.key());assertEquals(after.family(),before.family());
                assertEquals(follow?after.key():before.key(),lib.list().read(before.key()).key());
                assertArrayEquals(one.data(),lib.asset(before,1,false).data());
                assertNotEquals(one.grant().id(),lib.asset(after,1,false).grant().id());
            }
        }
    }
    @Test void eventPreloadKeepsLegacyPathAndNoKeyInPayload()throws Exception{
        var out=world.resolve("pack");EventPack.build(pdf.getParent(),out);
        Files.move(out.resolve("server"),world.resolve("wenjian-event"));
        try(var lib=new Library(world,true)){
            var e=lib.bind("test",NOW);assertTrue(lib.event(e));assertFalse(e.policy().allowBinding());
            var a=lib.asset(e,1,false);assertNull(a.data());assertNotNull(a.grant());
            byte[] packed=Files.readAllBytes(out.resolve("client").resolve(PageSeals.filename(a.grant().id())));
            assertArrayEquals(PageSeals.open(a.grant(),packed),lib.asset(e,1,true).data());
        }
        try(var solo=new Library(world,false)){assertFalse(solo.event(solo.bind("test",NOW)));}
    }
    @Test void sealedCacheAndCorruption()throws Exception{
        policy("");
        try(var lib=new Library(world,true)){
            var e=lib.bind("test",NOW);
            var m=new Meta(lib.world(),e.key(),e.family(),1,e.label(),2,true,false,false,0,false,false,0);
            var cache=new Inbox(world.resolve("cache"));cache.begin(m);
            var a=lib.asset(e,1,false);
            cache.store(m,1,a.data(),Storage.sha(a.data()));assertEquals(2,cache.missing(m,1));
            assertThrows(IOException.class,()->cache.picture(m,1,new byte[0]));
            var g=a.grant();
            var ticket=ByteBuffer.allocate(48).putLong(g.id().getMostSignificantBits()).putLong(g.id().getLeastSignificantBits()).put(g.key()).array();
            assertTrue(PageTransfer.withinLimits(cache.picture(m,1,ticket)));
            Files.write(world.resolve("cache").resolve(e.key().toString()).resolve("1.wjp"),new byte[]{1});
            assertEquals(1,cache.missing(m,1));
        }
    }
    @Test void publicPdfAndAtomicListing()throws Exception{
        policy(",\"savePdf\":true,\"confidential\":false,\"important\":true");
        try(var lib=new Library(world,true)){
            var cache=new Inbox(world.resolve("cache"));
            for(int n=1;n<=3;n++){
                Files.write(pdf,fixture(n));lib.refresh("all",NOW);
                var e=lib.list().current().get("test.pdf");
                var m=new Meta(lib.world(),e.key(),e.family(),n,e.label(),2,false,true,true,0,true,false,0);
                cache.begin(m);
                for(int i=1;i<=3;i++){
                    var a=lib.asset(e,i,false);assertNull(a.grant());
                    cache.store(m,i,a.data(),Storage.sha(a.data()));
                }
                assertEquals(n-1,cache.rows().size());assertTrue(cache.finish(m));assertFalse(cache.finish(m));
                assertEquals(0,cache.missing(m,1));
                assertArrayEquals(Files.readAllBytes(pdf),Files.readAllBytes(cache.rows().get(0).folder().resolve("original.pdf")));
            }
            assertEquals(List.of("test.pdf","test(1).pdf","test(2).pdf"),new Inbox(world.resolve("cache")).rows().stream().map(Inbox.Row::title).toList());
        }
    }
    @Test void packetLimitsAndRoundTrip(){
        var id=UUID.randomUUID();
        var r=new Request(TURN,id,7,512,"");
        var buf=r.encode();assertTrue(buf.readableBytes()<30);assertEquals(r,Request.parse(buf));buf.release();
        var m=new Meta(id,id,id,1,"通告",512,false,true,true,0,true,false,12345);
        assertTrue(m.readable(12344));assertFalse(m.readable(12345));assertFalse(m.expired(12345));
        var b=new Response(OFFER,id,0,0,0,"",new byte[0],m).encode();assertEquals(m,Response.parse(b).meta());b.release();
        var tooBig=new Response(PART,id,1,1,0,"",new byte[24577],null).encode();
        assertThrows(RuntimeException.class,()->Response.parse(tooBig));tooBig.release();
        assertThrows(IllegalArgumentException.class,()->new Meta(id,id,id,1,"no",1,true,true,false,0,true,false,0));
    }
    @Test void previewDoesNotStartAnExpiryAndBindingIsAnExplicitGrant()throws Exception{
        policy(",\"audience\":\"team:red\",\"distributionTtlHours\":2");
        try(var lib=new Library(world,true)){
            var estimate=lib.preview("all",NOW);
            assertEquals(1,estimate.rows().size());assertEquals(0,estimate.errors());assertTrue(estimate.rows().get(0).bytes()>0);
            assertThrows(IOException.class,()->lib.bind("test",NOW,WHO,"red",false,Cover.ARCHIVE));
            assertThrows(IOException.class,()->lib.bind("test",NOW,WHO,"blue",true,Cover.ARCHIVE));
            assertTrue(lib.list().current().isEmpty());
            policy(",\"audience\":\"team:red\",\"distributionTtlHours\":2,\"allowBinding\":true");
            assertEquals(0,lib.bind("test",NOW,WHO,"red",false,Cover.SLIP).start());
            var bound=lib.bind("test",NOW+1,WHO,"red",false,Cover.ARCHIVE);
            assertEquals(NOW+1,bound.start());assertFalse(bound.distributable(NOW+2));
        }
    }
    @Test void purgeOnlyManagedBytesAndRejectPartialData()throws Exception{
        var cache=new Inbox(world.resolve("user"));
        long expiry=System.currentTimeMillis()+60000;
        var m=new Meta(UUID.randomUUID(),UUID.randomUUID(),UUID.randomUUID(),1,"report",1,false,false,false,expiry,true,false,0);
        cache.begin(m);
        var data=new byte[]{1,2,3};
        assertThrows(IOException.class,()->cache.store(m,1,data,"wrong"));
        assertEquals(1,cache.missing(m,1));assertTrue(cache.rows().isEmpty());
        cache.store(m,1,data,Storage.sha(data));cache.finish(m);
        var dir=cache.rows().get(0).folder();
        var unrelated=Files.writeString(dir.resolve("mine.txt"),"keep");
        cache.purge(expiry-1);assertTrue(Files.exists(dir.resolve("1.png")));
        cache.purge(expiry);assertTrue(cache.rows().isEmpty());
        assertTrue(Files.notExists(dir.resolve("1.png")));assertEquals("keep",Files.readString(unrelated));
    }
    @Test void configChangesSeparateFamiliesAndInvalidConfigFailsClosed()throws Exception{
        policy(",\"important\":true");
        try(var lib=new Library(world,true)){
            lib.refresh("all",NOW);var e=lib.list().current().get("test.pdf");
            Files.writeString(cfg,"{ \"important\" : true, \"id\":\"test\" }");
            lib.refresh("all",NOW+100);assertEquals(e.key(),lib.list().current().get("test.pdf").key());
            policy(",\"important\":false");
            lib.refresh("all",NOW+100);assertNotEquals(e.family(),lib.list().current().get("test.pdf").family());
            Files.writeString(cfg,"{\"confidential\":");
            assertEquals(1,lib.refresh("all",NOW+100));assertNull(lib.list().read(e.key()));
        }
    }
    @Test void sameAssetIsSharedAndNoChangeMeansNoPendingOffer()throws Exception{
        policy(",\"dailyAt\":\"08:00\"");
        try(var lib=new Library(world,true)){
            lib.refresh(null,NOW);assertTrue(lib.scheduled(NOW));
            var e=lib.list().current().get("test.pdf");
            var cached=lib.asset(e,1,false);
            for(int i=0;i<20;i++)assertSame(cached,lib.asset(e,1,false));
            lib.acknowledge(e.key(),WHO);lib.scheduled(NOW+86400000);
            var nextDay=lib.list().current().get("test.pdf");
            assertEquals(e.key(),nextDay.key());assertTrue(lib.received(nextDay.key(),WHO));
            assertFalse(lib.received(nextDay.key(),UUID.randomUUID()));
        }
    }
}
