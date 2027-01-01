package wenjian.gru;

import net.minecraft.core.UUIDUtil;
import java.util.UUID;
import net.minecraft.nbt.CompoundTag;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

final class StatementLedgerTest {
    private final StatementLedger ledger = new StatementLedger();
    private final UUID author = UUID.randomUUID(), subject = UUID.randomUUID();

    private StatementLedger.Result issue(UUID who, UUID accused, boolean livestock, long tick) {
        return ledger.sign(who, "Witness", accused, "Farmer", livestock, tick);
    }

    @Test void onlyTheOriginalWorldAndHandleCanReadIt() {
        var entry = issue(author, subject, true, 8).entry();
        var signed = entry.statement();
        assertEquals(author, signed.author());
        assertEquals(subject, signed.subject());
        assertTrue(signed.livestock());
        assertNotEquals(entry.handle(), signed.id());
        assertNull(ledger.find(signed.id(), 8));
        assertNull(new StatementLedger().find(entry.handle(), 8));
        assertNull(ledger.find(UUID.randomUUID(), 8));
        assertEquals(entry, ledger.find(entry.handle(), 8));
        assertEquals(entry, ledger.find(entry.handle(), 9));
    }

    @Test void saveReloadKeepsTheNamesAndDeduplicationKeyWithoutOnlinePlayers() {
        var original = issue(author, subject, false, 20).entry();
        var restored = StatementLedger.load(ledger.save(new CompoundTag(), null).copy(), null);
        var found = restored.find(original.handle(), 9000);
        assertEquals(original, found);
        assertEquals("Witness", found.authorName());
        assertEquals("Farmer", found.subjectName());
        assertFalse(found.statement().livestock());
        assertNull(restored.sign(author, "Renamed", subject, "RenamedAgain", false, 9001).entry());
    }

    @Test void aDayIsExactlyTwentyFourThousandTicks() {
        var old = issue(author, subject, false, 123).entry();
        assertNull(ledger.find(old.handle(), 122));
        assertEquals(old, ledger.find(old.handle(), 123 + 23_999));
        assertNull(ledger.find(old.handle(), 123 + 24_000));
        var renewed = issue(author, subject, false, 123 + 24_000).entry();
        assertNotEquals(old.statement().id(), renewed.statement().id());
        assertNotEquals(old.handle(), renewed.handle());
        assertNull(ledger.find(old.handle(), 123 + 24_000));
        assertEquals(1, ledger.save(new CompoundTag(), null).getListOrEmpty("Issued").size());
    }

    @Test void aDifferentClaimOrSpeakerDoesNotReuseAnExistingSignature() {
        assertNull(issue(author, author, false, 0).entry());
        assertNull(issue(author, subject, false, -1).entry());
        var a = issue(author, subject, false, 0).entry();
        assertEquals("wenjian.statement.wait", issue(author, subject, true, 99).refusal());
        var b = issue(author, subject, true, 100).entry();
        assertNotEquals(a.statement().id(), b.statement().id());
        assertEquals("wenjian.statement.duplicate", issue(author, subject, false, 5000).refusal());
        assertNotNull(issue(UUID.randomUUID(), subject, false, 5000).entry());
    }

    @Test void capsDoNotEvictValidStatements() {
        for (int i = 0; i < 16; i++) assertNotNull(issue(author, UUID.randomUUID(), false, i * 100L).entry());
        assertEquals("wenjian.statement.full", issue(author, subject, false, 1600).refusal());
        var first = issue(UUID.randomUUID(), subject, false, 1700).entry();
        for (int i = 17; i < 1024; i++) assertNotNull(issue(UUID.randomUUID(), subject, false, 1700).entry());
        assertEquals("wenjian.statement.full", issue(UUID.randomUUID(), subject, false, 1800).refusal());
        assertEquals(first, ledger.find(first.handle(), 1800));
        assertNotNull(issue(UUID.randomUUID(), subject, false, 24_000).entry());
        assertEquals(first, ledger.find(first.handle(), 24_000));
    }

    @Test void damagedRowsAndRepeatedPublicIdsCannotBecomeFreshEvidence() {
        var first = issue(author, subject, false, 0).entry();
        var data = ledger.save(new CompoundTag(), null);
        var records = data.getListOrEmpty("Issued");
        var copy = records.getCompoundOrEmpty(0).copy();
        var unrelated = UUID.randomUUID();
        copy.store("handle", UUIDUtil.CODEC, unrelated);
        copy.store("subject", UUIDUtil.CODEC, UUID.randomUUID());
        records.add(copy);
        var broken = copy.copy();
        broken.remove("at");
        broken.store("id", UUIDUtil.CODEC, UUID.randomUUID());
        records.add(broken);
        var restored = StatementLedger.load(data, null);
        assertNull(restored.find(unrelated, 10));
        assertEquals(first, restored.find(first.handle(), 10));
    }

    @Test void sameNameStillShowsThePublicIdentitySuffix() {
        var player = UUID.fromString("abcdef00-0112-3344-5566-778899aabbcc");
        assertEquals("Farmer #abcdef", StatementLedger.label("Farmer", player));
        assertEquals("饲养员甲 #abcdef", StatementLedger.label("饲养员甲", player));
        assertEquals("#abcdef", StatementLedger.label("§cForged", player));
        assertEquals("#abcdef", StatementLedger.label("Two\nLines", player));
    }
}
