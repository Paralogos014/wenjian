package wenjian.reader;

import java.nio.ByteBuffer;
import java.util.Arrays;
import java.util.UUID;
import java.util.function.BooleanSupplier;

/**
 * Transport-independent part of one personal reading session. Page numbers start at 1.
 * A receiver knows just its session and the page it requested. Resource locations,
 * real document IDs, the directory and the source PDF never enter a chunk.
 */
public final class PageTransfer {
    public static final int PART_BYTES = 24 * 1024;
    public static final int PAGE_BYTES = 8 * 1024 * 1024;
    private static final int MAX_SIDE = 4096;
    private PageTransfer() {}

    public record Request(UUID session, long revision, int page) {}
    public record Chunk(Request request, int offset, int length, byte[] bytes) {}

    // Only a rasterizer's output belongs here. Bound client texture dimensions before decoding.
    public static boolean withinLimits(byte[] data) {
        if (data == null || data.length < 45 || data.length > PAGE_BYTES) return false;
        var header = ByteBuffer.wrap(data);
        if (header.getLong() != 0x89504E470D0A1A0AL || header.getInt() != 13 || header.getInt() != 0x49484452) return false;
        int w = header.getInt(), h = header.getInt();
        return w > 0 && w <= MAX_SIDE && h > 0 && h <= MAX_SIDE && (long)w*h <= 4194304
            && header.getLong(data.length - 8) == 0x49454e44ae426082L;
    }

    /**
     * One instance per server-side reader, bound to one book. Never take owner or
     * access state from a packet. All calls (including async completion) on server thread.
     */
    public static final class Sender implements AutoCloseable {
        private final UUID owner;
        private final UUID session = UUID.randomUUID();
        private final int pages;
        private final BooleanSupplier stillAllowed;
        private Request current;
        private byte[] page;
        private int offset;
        private boolean closed, granted, fallback;
        private boolean started;

        public Sender(UUID owner, int pages, BooleanSupplier stillAllowed) {
            if (owner == null || pages < 1 || stillAllowed == null) throw new IllegalArgumentException();
            this.owner = owner;
            this.pages = pages;
            this.stillAllowed = stillAllowed;
        }

        public UUID session() { return session; }

        private boolean valid() {
            if (!closed && !stillAllowed.getAsBoolean()) close();
            return !closed;
        }

        public boolean request(UUID player, Request next) {
            if (!owner.equals(player) || next == null || !session.equals(next.session()) || next.page() < 1
                    || next.page() > pages || next.revision() < 1
                    || current != null && next.revision() <= current.revision() || !valid()) return false;
            current = next;
            granted = fallback = started = false;
            page = null;
            offset = 0;
            return true;
        }

        // Issue at most one page ticket per accepted request. Recheck physical possession
        // after the worker returns, immediately before handing bytes to the network.
        public byte[] grant(UUID player, Request job, PageSeals.Grant grant) {
            if (!owner.equals(player) || current == null || !current.equals(job)
                    || grant == null || granted || started || !valid()) return null;
            granted = true;
            return grant.ticket();
        }

        /** A cache miss can only fall back to the already authorized page once. */
        public boolean fallback(UUID player, Request job) {
            if (!owner.equals(player) || current == null || !current.equals(job)
                    || !granted || fallback || started || !valid()) return false;
            fallback = true;
            return true;
        }

        /** Discard a late result if the player has turned a page or lost the book. */
        public boolean rendered(Request job, byte[] immutablePng) {
            if (current == null || !current.equals(job) || started || granted && !fallback || offset != 0 || page != null
                    || !valid() || !withinLimits(immutablePng)) return false;
            started = true;
            page = immutablePng;
            return true;
        }

        /** The network adapter must schedule this within its budget, only to owner. */
        public Chunk next(UUID player) {
            if (!owner.equals(player) || page == null || !valid()) return null;
            int end = Math.min(page.length, offset + PART_BYTES);
            var chunk = new Chunk(current, offset, page.length, Arrays.copyOfRange(page, offset, end));
            offset = end;
            if (end == page.length) page = null;
            return chunk;
        }

        @Override public void close() { closed = true; page = null; current = null; }
    }

    /** Sequential reliable transport, one bounded in-flight buffer per open screen. */
    public static final class Receiver implements AutoCloseable {
        private Request expected;
        private byte[] page;
        private int received;
        public void expect(Request job) { close(); expected = job; }

        public byte[] receive(Chunk chunk) {
            if (expected == null || chunk == null || !expected.equals(chunk.request())) return null;
            int total = chunk.length();
            byte[] part = chunk.bytes();
            if (total < 1 || total > PAGE_BYTES || page != null && page.length != total
                    || chunk.offset() != received || part == null || part.length == 0
                    || part.length > PART_BYTES || part.length > total - received) {
                close();
                return null;
            }
            if (page == null) page = new byte[total];
            System.arraycopy(part, 0, page, received, part.length);
            received += part.length;
            if (received < total) return null;
            var result = page;
            close();
            return withinLimits(result) ? result : null;
        }

        @Override public void close() { expected = null; received = 0; page = null; }
    }
}
