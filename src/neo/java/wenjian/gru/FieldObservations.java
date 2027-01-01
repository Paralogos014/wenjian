package wenjian.gru;

import java.lang.reflect.Method;
import java.lang.reflect.Modifier;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.WeakHashMap;
import net.minecraft.server.level.ServerPlayer;
import net.neoforged.fml.ModList;

/** Optional one-way bridge. A client never uploads its notes, edits, deletions or import history. */
final class FieldObservations {
    private static final Map<ServerPlayer, Recent> SENT = new WeakHashMap<>();

    private FieldObservations() {}

    static void added(ServerPlayer player, FieldNotes.Note note) {
        if (ModList.get().isLoaded("thoughts") && player.connection != null) send(player, note, false);
    }

    static void replay(ServerPlayer player, List<FieldNotes.Note> notes) {
        if (!ModList.get().isLoaded("thoughts")) return;
        // Opening after joining with Thoughts installed also imports earlier fieldwork.
        for (var note : notes.reversed()) if (!send(player, note, true)) break;
    }

    private static boolean send(ServerPlayer player, FieldNotes.Note note, boolean replay) {
        if (Bridge.OBSERVE == null) return false;
        long now = player.level().getGameTime();
        Recent recent = SENT.computeIfAbsent(player, ignored -> new Recent());
        String id = note.id();
        if (replay && recent.sent(id, now)) return true;
        try {
            if (!Boolean.TRUE.equals(Bridge.OBSERVE.invoke(null, player, id, note.title(), note.body()))) return false;
            recent.remember(id, now);
            return true;
        } catch (ReflectiveOperationException | LinkageError unavailable) {
            return false;
        }
    }

    /** Session throttle only. Persistent import decisions belong to the receiving notebook. */
    static final class Recent {
        private final LinkedHashMap<String, Long> entries = new LinkedHashMap<>();

        boolean sent(String id, long now) {
            Long previous = entries.get(id);
            return previous != null && now >= previous && now - previous < 1200;
        }

        void remember(String id, long now) {
            entries.putLast(id, now);
            if (entries.size() > FieldNotes.LIMIT) entries.pollFirstEntry();
        }
    }

    private static final class Bridge {
        static final Method OBSERVE = resolve();
        static Method resolve() {
            try {
                var api = Class.forName("com.mcspacesim.thoughts.Thoughts", false, Bridge.class.getClassLoader());
                Method method = api.getMethod("observe", ServerPlayer.class, String.class, String.class, String.class);
                return Modifier.isStatic(method.getModifiers()) && method.getReturnType() == boolean.class ? method : null;
            } catch (ReflectiveOperationException | SecurityException | LinkageError unavailable) {
                return null;
            }
        }
    }
}
