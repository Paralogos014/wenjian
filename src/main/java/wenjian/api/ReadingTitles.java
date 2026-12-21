package wenjian.api;

import java.util.UUID;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.function.BiConsumer;

/** Client-local, title-only notification after an actual draw. No page, issuer or viewer data. */
public final class ReadingTitles {
    private ReadingTitles(){}
    private static final CopyOnWriteArrayList<BiConsumer<UUID,String>> listeners=new CopyOnWriteArrayList<>();

    public static void subscribe(BiConsumer<UUID,String> listener) {
        listeners.addIfAbsent(java.util.Objects.requireNonNull(listener));
    }
    public static void displayed(UUID reference,String title) {
        if(reference==null || title==null || title.isBlank())return;
        for(var listener:listeners){
            try { listener.accept(reference,title); }
            catch(RuntimeException unavailable) {
                com.mojang.logging.LogUtils.getLogger().warn("Unable to record local reading title");
            }
        }
    }
}
