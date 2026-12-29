package wenjian.gru;

import com.google.gson.*;
import java.io.*;
import java.nio.file.*;
import java.time.*;
import java.util.*;
import static java.nio.file.LinkOption.NOFOLLOW_LINKS;

/** Parsed only on the host. Never send a sidecar, source path or audience to a reader. */
public record DocumentPolicy(String id, boolean confidential, boolean important, String audience,
        boolean allowBinding, boolean savePdf, boolean followLatest, List<String> carriers,
        int distributionTtlHours, boolean stopReading, boolean purgeClient, boolean deleteSource,
        String dailyAt, String zone) {
    public enum Cover {
        BOOK("书籍","modern_book"), BINDER("装订册","plain_binder"), ARCHIVE("档案簿","journal"),
        SLIP("单据","notice"), FORM("表单","freight"), CARD("证件","works");
        public final String title, model;
        Cover(String title,String model){this.title=title;this.model=model;}
        public boolean accepts(int pages){return pages==1||this==BOOK||this==BINDER||this==ARCHIVE;}
        public String key(){return name().toLowerCase(Locale.ROOT);}
    }
    public boolean accepts(Cover cover,int pages){
        return cover!=null && cover.accepts(pages) && (carriers.isEmpty()
                ? pages==1||cover==Cover.ARCHIVE : carriers.contains(cover.key()));
    }
    public boolean eligible(UUID player,String team){
        return audience.equals("all") || team!=null&&audience.equals("team:"+team)
                || Arrays.asList(audience.split(",")).contains(player.toString());
    }
    public long deadline(long published){
        return distributionTtlHours==0||published==0?0:Math.addExact(published,distributionTtlHours*3600000L);
    }
    public boolean expired(long published,long now){return deadline(published)>0&&now>=deadline(published);}
    public long dueDay(Instant now){
        if(dailyAt.isEmpty())return Long.MIN_VALUE;
        var local=now.atZone(ZoneId.of(zone));
        return local.toLocalTime().isBefore(LocalTime.parse(dailyAt))?Long.MIN_VALUE:local.toLocalDate().toEpochDay();
    }
    public static DocumentPolicy load(Path path)throws IOException{
        if(!Files.isRegularFile(path,NOFOLLOW_LINKS)||Files.size(path)>16384)throw new IOException("配置文件不可用");
        try(var in=Files.newInputStream(path,NOFOLLOW_LINKS)){
            var bytes=in.readNBytes(16385);
            if(bytes.length>16384)throw new IOException("配置过大");
            return parse(new String(bytes,java.nio.charset.StandardCharsets.UTF_8));
        }
    }
    private static String string(JsonObject o,String key,String fallback){
        var v=o.remove(key);
        if(v==null)return fallback;
        if(!v.isJsonPrimitive()||!v.getAsJsonPrimitive().isString())throw new IllegalArgumentException(key);
        return v.getAsString();
    }
    private static boolean flag(JsonObject o,String key,boolean fallback){
        var v=o.remove(key);
        if(v==null)return fallback;
        if(!v.isJsonPrimitive()||!v.getAsJsonPrimitive().isBoolean())throw new IllegalArgumentException(key);
        return v.getAsBoolean();
    }
    public static DocumentPolicy parse(String json){
        var o=JsonParser.parseString(json).getAsJsonObject();
        String id=string(o,"id",""),audience=string(o,"audience","all");
        if(!id.matches("[a-z0-9_-]{1,48}")||id.equals("all"))throw new IllegalArgumentException("id");
        if(!audience.equals("all")&&!audience.matches("team:[^,\\s]{1,32}")){
            if(audience.length()>4096)throw new IllegalArgumentException("audience");
            for(String s:audience.split(",",-1))if(!UUID.fromString(s).toString().equals(s))throw new IllegalArgumentException("audience");
        }
        String daily=string(o,"dailyAt",""),zone=string(o,"zone","UTC");
        ZoneId.of(zone);
        if(!daily.isEmpty()){
            if(!daily.matches("[0-9]{2}:[0-9]{2}"))throw new IllegalArgumentException("dailyAt");
            LocalTime.parse(daily);
        }
        var ttl=o.remove("distributionTtlHours");
        int hours=ttl==null||ttl.isJsonNull()?0:Integer.parseInt(ttl.toString());
        boolean secret=flag(o,"confidential",true),pdf=flag(o,"savePdf",false);
        boolean stop=flag(o,"stopReading",false),purge=flag(o,"purgeClient",false),delete=flag(o,"deleteSource",false);
        if(hours<0||hours>876000||secret&&pdf||hours==0&&(stop||purge||delete)||delete&&!stop)
            throw new IllegalArgumentException("不兼容的原件、保密或到期设置");
        var kinds=new TreeSet<String>();
        var c=o.remove("carriers");
        if(c!=null){
            for(var value:c.getAsJsonArray())kinds.add(Cover.valueOf(value.getAsString().toUpperCase(Locale.ROOT)).key());
            if(kinds.isEmpty())throw new IllegalArgumentException("carriers");
        }
        var result=new DocumentPolicy(id,secret,flag(o,"important",false),audience,flag(o,"allowBinding",false),
            pdf,flag(o,"followLatest",false),List.copyOf(kinds),hours,stop,purge,delete,daily,zone);
        if(o.size()!=0)throw new IllegalArgumentException("未知配置字段");
        return result;
    }
}
