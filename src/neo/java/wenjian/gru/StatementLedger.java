package wenjian.gru;

import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.UUID;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;
import net.minecraft.server.MinecraftServer;
import net.minecraft.world.level.saveddata.SavedData;

/** One ledger per world. The item carries a lookup handle distinct from the public deduplication ID. */
final class StatementLedger extends SavedData {
    static final int LIFETIME = 24000, LIMIT = 1024, PER_AUTHOR = 16, INTERVAL = 100;
    private final Map<UUID, Entry> entries = new HashMap<>();

    record Entry(UUID handle, Statements.Statement statement, String authorName, String subjectName) {}
    record Result(Entry entry, String refusal) {
        static Result reject(String reason) { return new Result(null, "wenjian.statement." + reason); }
    }

    static StatementLedger get(MinecraftServer server) {
        return server.overworld().getDataStorage().computeIfAbsent(
                new Factory<>(StatementLedger::new, StatementLedger::load, null), "wenjian_statements");
    }

    static String label(String name, UUID id) {
        String suffix = id.toString().substring(0, 6);
        return name != null && name.matches("[\\p{L}\\p{Nd}_-]{1,16}") ? name + " #" + suffix : "#" + suffix;
    }

    Entry find(UUID handle, long now) {
        Entry entry = entries.get(handle);
        if (entry == null) return null;
        long start = entry.statement.issuedAt();
        return now >= start && now - start < LIFETIME ? entry : null;
    }

    Result sign(UUID author, String authorName, UUID subject, String subjectName, boolean livestock, long now) {
        if (now < 0 || author.equals(subject)) return Result.reject("invalid");
        if (entries.values().removeIf(row -> now - row.statement.issuedAt() >= LIFETIME)) setDirty();
        int active = 0;
        boolean recent = false;
        for (var row : entries.values()) {
            var signed = row.statement;
            if (!signed.author().equals(author)) continue;
            active++;
            if (signed.subject().equals(subject) && signed.livestock() == livestock) return Result.reject("duplicate");
            if (now - signed.issuedAt() < INTERVAL) recent = true;
        }
        if (recent) return Result.reject("wait");
        if (active >= PER_AUTHOR || entries.size() >= LIMIT) return Result.reject("full");
        var statement = new Statements.Statement(UUID.randomUUID(), author, subject, livestock, now);
        var entry = new Entry(UUID.randomUUID(), statement, authorName, subjectName);
        entries.put(entry.handle, entry);
        setDirty();
        return new Result(entry, null);
    }

    @Override public CompoundTag save(CompoundTag tag, HolderLookup.Provider registries) {
        var rows = new ListTag();
        for (Entry entry : entries.values()) {
            var row = new CompoundTag();
            var signed = entry.statement;
            row.putUUID("handle", entry.handle);
            row.putUUID("id", signed.id());
            row.putUUID("author", signed.author());
            row.putUUID("subject", signed.subject());
            row.putString("authorName", entry.authorName);
            row.putString("subjectName", entry.subjectName);
            row.putLong("at", signed.issuedAt());
            row.putBoolean("livestock", signed.livestock());
            rows.add(row);
        }
        tag.put("Issued", rows);
        return tag;
    }

    static StatementLedger load(CompoundTag tag, HolderLookup.Provider registries) {
        var out = new StatementLedger();
        var rows = tag.getList("Issued", Tag.TAG_COMPOUND);
        var ids = new HashSet<UUID>();
        for (int i = 0; i < Math.min(LIMIT, rows.size()); i++) {
            var row = rows.getCompound(i);
            if (!row.hasUUID("handle") || !row.hasUUID("id") || !row.hasUUID("author") || !row.hasUUID("subject")
                    || !row.contains("at", Tag.TAG_LONG) || !row.contains("livestock", Tag.TAG_BYTE)) continue;
            var signed = new Statements.Statement(row.getUUID("id"), row.getUUID("author"), row.getUUID("subject"),
                    row.getBoolean("livestock"), row.getLong("at"));
            UUID handle = row.getUUID("handle");
            if (signed.issuedAt() < 0 || signed.author().equals(signed.subject()) || signed.id().equals(handle)
                    || out.entries.containsKey(handle) || !ids.add(signed.id())) continue;
            out.entries.put(handle, new Entry(handle, signed, row.getString("authorName"), row.getString("subjectName")));
        }
        return out;
    }
}
