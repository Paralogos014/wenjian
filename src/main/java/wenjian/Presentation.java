package wenjian;

import java.util.UUID;

/** Server ticks only. A delayed acceptance can never revive a previous invitation. */
final class Presentation {
    static final int INVITE_TICKS=200, VIEW_TICKS=600;
    final UUID session=UUID.randomUUID();
    final UUID viewer;
    final boolean shared;
    private boolean open,closed;
    private int started;

    Presentation(UUID viewer,boolean shared,int now){
        this.viewer=viewer;
        this.shared=shared;
        this.open=!shared;
        this.started=now;
    }
    boolean open(){return open&&!closed;}
    boolean live(int now,boolean physical){
        if(!physical || shared && now-started>=(open?VIEW_TICKS:INVITE_TICKS))closed=true;
        return !closed;
    }
    boolean answer(UUID player,UUID id,boolean accept,int now,boolean physical) {
        if(!viewer.equals(player)||!session.equals(id)||!live(now,physical))return false;
        if(!accept){closed=true;return false;}
        if(open)return false;
        open=true;
        started=now;
        return true;
    }
}
