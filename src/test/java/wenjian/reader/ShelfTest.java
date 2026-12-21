package wenjian.reader;
import java.io.*;
import java.nio.file.*;
import java.nio.charset.StandardCharsets;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.io.TempDir;
import static org.junit.jupiter.api.Assertions.*;

class ShelfTest {
    @TempDir Path folder;
    @Test void rejectPaths() {
        for (var s:new String[]{"/x","../notes","D:secret","x\\b",".x","a\0b"," "}) assertFalse(Shelf.safe(s));
    }
    @Test void noSilentEditionSwap() throws Exception {
        Path letter=folder.resolve("交接 01.txt");
        Files.writeString(letter,"值班记录\n下一行\f下一页");
        try(var shelf=new Shelf(folder)) {
            var ref=shelf.inspect("交接 01");
            assertEquals(2,ref.pages());
            assertEquals("下一页",shelf.page(ref,2).text());
            assertThrows(IOException.class,()->shelf.page(ref,0));
            Files.writeString(letter,"new");
            assertThrows(IOException.class,()->shelf.page(ref,1));
            Files.writeString(folder.resolve("交接 01.pdf"),"oops");
            assertThrows(IOException.class,()->shelf.inspect("交接 01"));
            assertEquals(1,shelf.inspect("交接 01.txt").pages());
        }
    }
    @Test void longText() throws Exception {
        var s="🍎".repeat(541);
        var pages=Shelf.split(s.getBytes(StandardCharsets.UTF_8));
        assertEquals(2,pages.size());
        assertEquals(s,String.join("",pages).replace("\n",""));
        assertThrows(IOException.class,()->Shelf.split(new byte[]{(byte)0x80}));
    }
}
