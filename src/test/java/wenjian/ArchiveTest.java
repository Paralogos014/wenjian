package wenjian;

import java.util.UUID;
import net.minecraft.nbt.*;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class ArchiveTest {
    @Test void opaqueCopiesKeepTheirEditionAndSignatureAfterReload() {
        UUID pocket=UUID.randomUUID(), book=UUID.randomUUID();
        var original=new CompoundTag();
        var ids=new ListTag();
        var first=new CompoundTag();
        first.putUUID("id",pocket);first.putString("author","Lin");
        for(int i=0;i<12;i++)first.putString("p"+i,"手记 "+(i+1));
        ids.add(first);
        var second=new CompoundTag();
        second.putUUID("id",book);second.putString("file","log.pdf");
        second.putString("digest","edition-A");second.putInt("pages",4);ids.add(second);
        original.put("books",ids);
        var before=Archive.load(original,null);
        var after=Archive.load(before.save(new CompoundTag(),null),null);
        assertNull(after.find(UUID.randomUUID()));
        assertEquals("Lin",after.find(pocket).signature);
        assertFalse(after.find(pocket).writable());
        assertEquals("手记 12",after.find(pocket).leaves[11]);
        assertArrayEquals(before.find(pocket).leaves,after.find(pocket).leaves);
        assertEquals(before.find(book).pdf,after.find(book).pdf);
        assertEquals(4,after.find(book).count());
        assertFalse(after.find(book).writable());
    }
}
