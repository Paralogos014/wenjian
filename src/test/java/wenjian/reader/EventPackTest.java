package wenjian.reader;

import java.io.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.security.MessageDigest;
import java.util.*;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import static org.junit.jupiter.api.Assertions.*;

class EventPackTest {
    @TempDir Path directory;

    /** Two simple vector pages, no system font, external assets or live world needed. */
    static byte[] fixture(int shift){
        var objects=new ArrayList<String>();
        objects.add("<< /Type /Catalog /Pages 2 0 R >>");
        objects.add("<< /Type /Pages /Count 2 /Kids [3 0 R 5 0 R] >>");
        for(int i=0;i<2;i++){
            objects.add("<< /Type /Page /Parent 2 0 R /MediaBox [0 0 64 36] /Resources << >> /Contents "
                    +(4+i*2)+" 0 R >>");
            String shape="0.1 0.4 0.6 rg "+(5+shift+i*20)+" 5 12 22 re f\n";
            objects.add("<< /Length "+shape.length()+" >>\nstream\n"+shape+"endstream");
        }
        StringBuilder buf=new StringBuilder("%PDF-1.4\n");
        var refs=new StringBuilder("xref\n0 7\n0000000000 65535 f \n");
        for(int i=0;i<objects.size();i++){
            refs.append(String.format(Locale.ROOT,"%010d 00000 n \n",buf.length()));
            buf.append(i+1).append(" 0 obj\n").append(objects.get(i)).append("\nendobj\n");
        }
        int xref=buf.length();
        buf.append(refs).append("trailer\n<< /Size 7 /Root 1 0 R >>\nstartxref\n").append(xref).append("\n%%EOF\n");
        return buf.toString().getBytes(StandardCharsets.US_ASCII);
    }

    private static Set<String> entries(Path dir)throws IOException{
        try(var files=Files.list(dir)){
            return Set.copyOf(files.map(p->p.getFileName().toString()).toList());
        }
    }

    @Test void onlyOpaquePagesLeaveHostAndEveryPageMatchesTheOriginalEdition()throws Exception{
        var src=Files.createDirectory(directory.resolve("原稿"));
        var pdf=Files.write(src.resolve("A 01.PDF"),fixture(0));
        Files.write(src.resolve("另一册.pdf"),fixture(0)); // duplicate bytes, distinct editions
        Files.writeString(src.resolve("说明.txt"),"Do not package");
        var out=directory.resolve("活动");
        var build=EventPack.build(src,out);
        assertEquals(4,build.size());
        var host=out.resolve("server");
        var client=out.resolve("client");
        assertEquals(Set.of("server","client"),entries(out));
        assertEquals(Set.of("index.wji"),entries(host));
        assertThrows(IOException.class,()->EventPack.load(client));
        var pack=EventPack.load(host);
        assertEquals(4,pack.size());
        var expected=new HashSet<String>();
        try(var shelf=new Shelf(src)){
            for(String name:List.of("A 01.PDF","另一册.pdf")){
                var ref=shelf.inspect(name);
                for(int n=1;n<=2;n++){
                    var grant=pack.lookup(ref,n);
                    assertNotNull(grant);
                    assertEquals(build.lookup(ref,n).id(),grant.id());
                    assertArrayEquals(build.lookup(ref,n).key(),grant.key());
                    assertTrue(expected.add(grant.id()+".wjp"));
                    byte[] png=shelf.page(ref,n).picture();
                    assertArrayEquals(png,PageSeals.read(client,grant.ticket()));
                    assertFalse(Arrays.equals(png,Files.readAllBytes(client.resolve(PageSeals.filename(grant.id())))));
                }
                assertNull(pack.lookup(ref,0));
                assertNull(pack.lookup(ref,3));
                assertNull(pack.lookup(new Shelf.Ref("other.pdf",ref.digest(),2),1));
                assertNull(pack.lookup(new Shelf.Ref(name,ref.digest(),3),1));
            }
            assertEquals(expected,entries(client));
            assertNull(pack.lookup(shelf.inspect("说明"),1));
            Files.write(pdf,fixture(1));
            assertNull(pack.lookup(shelf.inspect("A 01.PDF"),1));
        }
    }

    @Test void failureAfterFirstDocumentLeavesNoVisibleOrStagedPack()throws Exception{
        var src=Files.createDirectory(directory.resolve("source"));
        Files.write(src.resolve("a.pdf"),fixture(0));
        Files.writeString(src.resolve("z.pdf"),"not a PDF");
        assertThrows(IOException.class,()->EventPack.build(src,directory.resolve("result")));
        assertEquals(Set.of("source"),entries(directory));
        assertEquals(Set.of("a.pdf","z.pdf"),entries(src));
        assertArrayEquals(fixture(0),Files.readAllBytes(src.resolve("a.pdf")));
    }

    @Test void dedicatedHostRequiresBothAPrivateIndexAndAnUnchangedSource()throws Exception{
        var world=Files.createDirectory(directory.resolve("world"));
        var src=Files.createDirectory(world.resolve("wenjian"));
        var pdf=Files.write(src.resolve("briefing.pdf"),fixture(0));
        var out=directory.resolve("export");
        EventPack.build(src,out);
        assertEquals(HostPages.Mode.SERVER,HostPages.open(true,world).mode());
        Files.move(out.resolve("server"),world.resolve("wenjian-event"));
        assertEquals(HostPages.Mode.SINGLEPLAYER,HostPages.open(false,world).mode());
        var event=HostPages.open(true,world);
        assertEquals(HostPages.Mode.EVENT,event.mode());
        assertEquals(2,event.size());
        Shelf.Ref ref;
        try(var initial=new Shelf(src)){ref=initial.inspect("briefing");}
        try(var restarted=new Shelf(src)){
            assertNotNull(event.find(restarted,ref,1));
            assertNull(event.find(restarted,ref,3));
            Files.delete(pdf);
            assertThrows(IOException.class,()->event.find(restarted,ref,2));
        }
        Files.write(pdf,fixture(1));
        try(var changed=new Shelf(src)){
            assertThrows(IOException.class,()->event.find(changed,ref,1));
            assertNull(event.find(changed,changed.inspect("briefing"),1));
        }
    }

    @Test void outputMustBeFreshOutsideSourcesAndNoEmptyPublication()throws Exception{
        var src=Files.createDirectory(directory.resolve("source"));
        var out=directory.resolve("result");
        Files.writeString(src.resolve("notice.txt"),"Only text");
        assertThrows(IOException.class,()->EventPack.build(src,out));
        Files.write(src.resolve("page.pdf"),fixture(0));
        Files.createDirectory(src.resolve("nested"));
        assertThrows(IOException.class,()->EventPack.build(src,src.resolve("nested/out")));
        assertThrows(IOException.class,()->EventPack.build(src,src.resolve("../source/out")));
        assertTrue(entries(src.resolve("nested")).isEmpty());
        Files.createDirectory(out);
        assertThrows(IOException.class,()->EventPack.build(src,out));
        Files.writeString(out.resolve("keep"),"existing");
        assertThrows(IOException.class,()->EventPack.build(src,out));
        assertEquals(Set.of("keep"),entries(out));
        assertEquals("existing",Files.readString(out.resolve("keep")));
    }

    @Test void privateIndexRefusesCorruptionTruncationOversizedCountsAndDuplicatePageIds()throws Exception{
        var src=Files.createDirectory(directory.resolve("source"));
        Files.write(src.resolve("only.pdf"),fixture(0));
        var out=directory.resolve("result");
        EventPack.build(src,out);
        Path host=out.resolve("server"), file=host.resolve("index.wji");
        byte[] original=Files.readAllBytes(file);
        for(byte[] bad:List.of(Arrays.copyOf(original,original.length-1),Arrays.copyOf(original,original.length+1))){
            Files.write(file,bad);
            assertThrows(IOException.class,()->EventPack.load(host));
        }
        byte[] bad=original.clone();
        bad[bad.length-33]^=1;
        Files.write(file,bad);
        assertThrows(IOException.class,()->EventPack.load(host));
        bad=original.clone();
        Arrays.fill(bad,4,8,(byte)0x7f);
        writeCheckedIndex(file,bad);
        assertThrows(IOException.class,()->EventPack.load(host));
        bad=original.clone();
        int page2=bad.length-32-48;
        System.arraycopy(bad,page2-48,bad,page2,16);
        writeCheckedIndex(file,bad);
        assertThrows(IOException.class,()->EventPack.load(host));
    }

    private static void writeCheckedIndex(Path file,byte[] bytes)throws Exception{
        int n=bytes.length-32;
        var sha=MessageDigest.getInstance("SHA-256");
        sha.update(bytes,0,n);
        System.arraycopy(sha.digest(),0,bytes,n,32);
        Files.write(file,bytes);
    }

    @Test void rejectsDirectoryAliasesAndPdfLinksWhenSupported()throws Exception{
        var src=Files.createDirectory(directory.resolve("source"));
        var original=Files.write(src.resolve("a.pdf"),fixture(0));
        var alias=directory.resolve("alias");
        try {Files.createSymbolicLink(alias,src);}
        catch(UnsupportedOperationException|FileSystemException restricted){
            // Standard Windows accounts without Developer Mode cannot create symlinks.
            org.junit.jupiter.api.Assumptions.abort("Symlink creation unavailable");
        }
        assertThrows(IOException.class,()->EventPack.build(alias,directory.resolve("a")));
        assertThrows(IOException.class,()->EventPack.build(src,alias.resolve("b")));
        Files.createSymbolicLink(src.resolve("copy.pdf"),original);
        assertThrows(IOException.class,()->EventPack.build(src,directory.resolve("c")));
        assertEquals(Set.of("source","alias"),entries(directory));
    }
}
