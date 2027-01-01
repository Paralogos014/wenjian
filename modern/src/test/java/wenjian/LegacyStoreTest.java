package wenjian;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.UUID;
import net.minecraft.nbt.*;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import static org.junit.jupiter.api.Assertions.*;

class LegacyStoreTest {
    @TempDir Path directory;

    @Test void preservesOldOpaqueHandleAndDoesNotOverwriteEitherFile() throws Exception {
        var id = UUID.randomUUID();
        var row = new CompoundTag();
        // 1.21.1 CompoundTag.putUUID used a four-integer array.
        long hi = id.getMostSignificantBits(), lo = id.getLeastSignificantBits();
        row.putIntArray("id", new int[]{(int)(hi >>> 32), (int)hi, (int)(lo >>> 32), (int)lo});
        row.putString("author", "Lin");
        row.putString("p0", "旧笔记");
        var rows = new ListTag();
        rows.add(row);
        var data = new CompoundTag();
        data.put("books", rows);
        var root = new CompoundTag();
        root.put("data", data);
        var old = directory.resolve("wenjian_library.dat");
        NbtIo.writeCompressed(root, old);
        var original = Files.readAllBytes(old);
        var loaded = LegacyStore.read(directory, Archive.TYPE, "books", 1 << 20).orElseThrow();
        assertEquals("旧笔记", loaded.find(id).leaves[0]);
        assertEquals("Lin", loaded.find(id).signature);
        assertArrayEquals(original, Files.readAllBytes(old));
        assertThrows(NbtAccounterException.class, () -> LegacyStore.read(directory, Archive.TYPE, "books", 8));
        var modern = Files.createDirectories(directory.resolve("wenjian")).resolve("library.dat");
        Files.writeString(modern, "newer");
        assertTrue(LegacyStore.read(directory, Archive.TYPE, "books", 1 << 20).isEmpty());
        assertEquals("newer", Files.readString(modern));
        assertArrayEquals(original, Files.readAllBytes(old));
    }

    @Test void rejectsWrongSchemaAndMissingFile() throws Exception {
        assertTrue(LegacyStore.read(directory, Archive.TYPE, "books", 1 << 20).isEmpty());
        NbtIo.writeCompressed(new CompoundTag(), directory.resolve("wenjian_library.dat"));
        assertThrows(IOException.class, () -> LegacyStore.read(directory, Archive.TYPE, "books", 1 << 20));
    }
}
