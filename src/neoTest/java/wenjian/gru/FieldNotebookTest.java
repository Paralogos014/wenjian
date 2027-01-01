package wenjian.gru;

import io.netty.buffer.Unpooled;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import net.minecraft.core.RegistryAccess;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.Tag;
import net.minecraft.network.RegistryFriendlyByteBuf;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;
import static wenjian.gru.FieldNotebook.Page;
import static wenjian.gru.FieldNotebook.Pages;
import static wenjian.gru.FieldNotes.Note;

final class FieldNotebookTest {
    @Test void onlyBoundedPlainTextIsAccepted() {
        assertNotNull(Note.of("a_".repeat(10), "牛".repeat(40), "村".repeat(140)));
        for (String kind : new String[]{null, "", "Bad", "other:book", "a1", "x".repeat(21)})
            assertNull(Note.of(kind, "title", "body"));
        assertNull(Note.of("cow", "t".repeat(41), "body"));
        assertNull(Note.of("cow", "title", "b".repeat(141)));
        for (String bad : new String[]{null, "", "  ", "a\tb", "§c", "\u202Ehidden", "\uD801"}) {
            assertNull(Note.of("cow", bad, "body"));
            assertNull(Note.of("cow", "title", bad));
        }
    }

    @Test void recordsKeepIndependentStableImportIdsWithoutLeakingText() {
        var first = Note.of("feeding", "晚餐", "牛靠近了。");
        var again = Note.of("feeding", "晚餐", "牛靠近了。");
        assertTrue(first.id().matches("field_[0-9a-f]{32}"));
        assertEquals(first.id(), again.id());
        assertNotEquals(first.id(), Note.of("alarm", "晚餐", first.body()).id());
        assertNotEquals(first.id(), Note.of("feeding", "晚", "餐" + first.body()).id());
        assertNotEquals(first.id(), Note.of("feeding", first.title(), first.body() + "！").id());
        assertFalse(first.toString().contains(first.body()));
    }

    @Test void duplicateIsANoOpAndRetentionDropsOnlyTheOldest() {
        CompoundTag journal = new CompoundTag();
        journal.putBoolean("Paused", true);
        for (int i = 0; i < 35; i++)
            assertTrue(FieldNotes.add(journal, Note.of("alarm", "高鸣", "场次 " + i)));
        var saved = journal.copy();
        assertFalse(FieldNotes.add(journal, Note.of("alarm", "高鸣", "场次 15")));
        assertFalse(FieldNotes.add(journal, null));
        assertEquals(saved, journal);
        var notes = FieldNotes.read(saved);
        assertEquals(32, notes.size());
        assertEquals("场次 34", notes.getFirst().body());
        assertEquals("场次 3", notes.getLast().body());
        assertTrue(saved.getBoolean("Paused"));
    }

    @Test void invalidRowsCannotPoisonAValidJournal() {
        CompoundTag saved = new CompoundTag();
        var note = Note.of("trade", "村庄", "又来了熟客");
        FieldNotes.add(saved, note);
        var list = saved.getList("Entries", Tag.TAG_COMPOUND);
        list.add(list.getCompound(0).copy());
        list.add(new CompoundTag());
        assertEquals(List.of(note), FieldNotes.read(saved));
        assertTrue(FieldNotes.add(saved, Note.of("trade", "村庄", "开市")));
        assertEquals(2, saved.getList("Entries", Tag.TAG_COMPOUND).size());
    }

    @Test void snapshotIsBoundedImmutableAndContainsNoPrivateMetadata() {
        var entry = new Page("牛".repeat(40), "村".repeat(140));
        var entries = new ArrayList<>(Collections.nCopies(32, entry));
        var snapshot = new Pages(false, entries);
        entries.clear();
        assertEquals(32, snapshot.pages().size());
        assertFalse(entry.toString().contains("牛"));
        assertFalse(snapshot.toString().contains("村"));
        var buf = new RegistryFriendlyByteBuf(Unpooled.buffer(), RegistryAccess.EMPTY);
        try {
            Pages.CODEC.encode(buf, snapshot);
            assertTrue(buf.readableBytes() < 18_000);
            assertEquals(snapshot, Pages.CODEC.decode(buf));
            assertFalse(buf.isReadable());
            buf.writeBoolean(true);
            buf.writeByte(33);
            assertThrows(IllegalArgumentException.class, () -> Pages.CODEC.decode(buf));
        } finally {
            buf.release();
        }
        assertThrows(IllegalArgumentException.class, () -> new Pages(true, Collections.nCopies(33, entry)));
        assertThrows(IllegalArgumentException.class, () -> new Page("x", "§k"));
    }

    @Test void recentDeliveryOnlyThrottlesTheCurrentConnectionForOneMinute() {
        var recent = new FieldObservations.Recent();
        recent.remember("item", 1000);
        assertTrue(recent.sent("item", 2199));
        assertFalse(recent.sent("item", 2200));
        assertFalse(recent.sent("item", 999));
        assertFalse(new FieldObservations.Recent().sent("item", 1000));
        for (int i = 0; i < 32; i++) recent.remember("next_" + i, 1500);
        assertFalse(recent.sent("item", 1500));
        assertTrue(recent.sent("next_31", 1500));
    }
}
