package wenjian.gru;

import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.regex.Pattern;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;

/** Only short, single-player observations. No document handles, page contents or editable components. */
final class FieldNotes {
    static final int LIMIT = 32;
    private static final Pattern KIND = Pattern.compile("[a-z_]{1,20}");

    private FieldNotes() {}

    static boolean text(String value, int max) {
        if (value == null || value.length() > max || value.isBlank()) return false;
        return value.codePoints().noneMatch(c -> c == '§' || Character.isISOControl(c)
                || Character.getType(c) == Character.FORMAT || Character.getType(c) == Character.SURROGATE
                || Character.getType(c) == Character.LINE_SEPARATOR || Character.getType(c) == Character.PARAGRAPH_SEPARATOR);
    }

    record Note(String kind, String title, String body) {
        static Note of(String kind, String title, String body) {
            if (kind == null || !KIND.matcher(kind).matches() || !text(title, 40) || !text(body, 140)) return null;
            return new Note(kind, title, body);
        }

        String id() {
            byte[] key = (kind + "\0" + title + "\0" + body).getBytes(StandardCharsets.UTF_8);
            return "field_" + UUID.nameUUIDFromBytes(key).toString().replace("-", "");
        }

        @Override public String toString() { return "Note[private]"; }
    }

    static List<Note> read(CompoundTag journal) {
        ListTag list = journal.getList("Entries", Tag.TAG_COMPOUND);
        List<Note> notes = new ArrayList<>();
        for (int i = 0; i < Math.min(list.size(), LIMIT); i++) {
            CompoundTag row = list.getCompound(i);
            Note note = Note.of(row.getString("Kind"), row.getString("Title"), row.getString("Body"));
            if (note != null && !notes.contains(note)) notes.add(note);
        }
        return List.copyOf(notes);
    }

    static boolean add(CompoundTag journal, Note incoming) {
        if (incoming == null) return false;
        List<Note> notes = read(journal);
        if (notes.contains(incoming)) return false;
        ListTag list = new ListTag();
        list.add(encode(incoming));
        for (Note note : notes) {
            if (list.size() == LIMIT) break;
            list.add(encode(note));
        }
        journal.put("Entries", list);
        return true;
    }

    private static CompoundTag encode(Note note) {
        CompoundTag row = new CompoundTag();
        row.putString("Kind", note.kind);
        row.putString("Title", note.title);
        row.putString("Body", note.body);
        return row;
    }
}
