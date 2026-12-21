package wenjian.reader;

/** The user can name a cover, but only a publisher may commit it to a host file. */
public final class Publication {
    private Publication(){}
    public enum Route { OPEN, BIND, CREATE_NOTE, UNAVAILABLE }
    public static Route route(boolean bound,boolean handheld,boolean named,boolean journal,boolean permitted) {
        if(bound)return Route.OPEN;
        if(named&&permitted&&handheld)return Route.BIND;
        if(journal&&handheld)return Route.CREATE_NOTE;
        return Route.UNAVAILABLE;
    }
    public static boolean mayWrite(boolean handheld,boolean journal,boolean sealed,int shown,int requested,String text) {
        return handheld&&journal&&!sealed&&shown==requested&&requested>=1&&requested<=12
                &&text.codePointCount(0,text.length())<=128&&text.codePoints().noneMatch(c->
                    (Character.isISOControl(c)&&c!='\n') || c=='§'||(c>=0xd800&&c<=0xdfff));
    }
}
