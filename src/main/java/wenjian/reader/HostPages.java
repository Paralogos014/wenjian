package wenjian.reader;

import java.io.IOException;
import java.nio.file.*;

/** Singleplayer, regular servers and event servers share the same binding rules.
 * Only a dedicated host can take the fast path. Never scan the player's cache for names. */
public final class HostPages {
    public enum Mode { SINGLEPLAYER, SERVER, EVENT }
    private final Mode mode;
    private final EventPack pages;

    private HostPages(Mode mode,EventPack pages){this.mode=mode;this.pages=pages;}
    public static HostPages direct(boolean dedicated){
        return new HostPages(dedicated?Mode.SERVER:Mode.SINGLEPLAYER,null);
    }
    public static HostPages open(boolean dedicated,Path world) throws IOException {
        if(!dedicated)return direct(false);
        var folder=world.resolve("wenjian-event");
        if(Files.notExists(folder,LinkOption.NOFOLLOW_LINKS))return direct(true);
        if(!Files.isDirectory(folder,LinkOption.NOFOLLOW_LINKS))throw new IOException("Invalid event folder");
        return new HostPages(Mode.EVENT,EventPack.load(folder));
    }
    public Mode mode(){return mode;}
    public int size(){return pages==null?0:pages.size();}

    /** Runs on the host worker. A caller must still revalidate the physical book after this returns. */
    public PageSeals.Grant find(Shelf shelf,Shelf.Ref edition,int number)throws IOException{
        if(pages==null||edition==null||number<1||number>edition.pages())return null;
        var grant=pages.lookup(edition,number);
        if(grant!=null)shelf.confirm(edition);
        return grant;
    }
}
