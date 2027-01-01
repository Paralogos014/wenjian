package wenjian;

import com.mojang.logging.LogUtils;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.util.Optional;
import net.minecraft.nbt.*;
import net.minecraft.server.MinecraftServer;
import net.minecraft.world.level.saveddata.SavedData;
import net.minecraft.world.level.saveddata.SavedDataType;
import net.minecraft.world.level.storage.LevelResource;

/** 1.21.1 stored world-wide data in unnamespaced files at the world root. */
public final class LegacyStore {
    private LegacyStore() {}

    public static <T extends SavedData> void importIfMissing(MinecraftServer server, SavedDataType<T> type,
                                                            String rows, long quota) {
        try {
            var data = read(server.getWorldPath(LevelResource.DATA), type, rows, quota);
            var store = server.getDataStorage();
            if (data.isPresent() && store.get(type) == null) {
                store.set(type, data.get());
                LogUtils.getLogger().info("Imported legacy {}. Original file retained.", type.id());
            }
        } catch (IOException | RuntimeException ex) {
            LogUtils.getLogger().warn("Cannot import legacy {}. Original file retained.", type.id(), ex);
        }
    }

    static <T extends SavedData> Optional<T> read(Path directory, SavedDataType<T> type,
                                                 String rows, long quota) throws IOException {
        var current = type.id().withSuffix(".dat").resolveAgainst(directory);
        if (!Files.notExists(current, LinkOption.NOFOLLOW_LINKS)) return Optional.empty();
        var old = directory.resolve(type.id().getNamespace() + "_" + type.id().getPath() + ".dat");
        if (!Files.isRegularFile(old, LinkOption.NOFOLLOW_LINKS)) return Optional.empty();
        var tag = NbtIo.readCompressed(old, NbtAccounter.create(quota)).getCompoundOrEmpty("data");
        if (!(tag.get(rows) instanceof ListTag)) throw new IOException("Missing legacy records for " + type.id());
        return Optional.of(type.codecFactory().create(null).parse(NbtOps.INSTANCE, tag).getOrThrow());
    }
}
