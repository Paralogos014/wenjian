package wenjian.gru;

import java.io.*;
import java.nio.file.*;
import java.util.*;
import wenjian.reader.*;
import static java.nio.file.LinkOption.NOFOLLOW_LINKS;
import static wenjian.gru.Storage.*;
import wenjian.gru.Protocol.Meta;

/** Worker-confined account/server cache. Never scan outside the generated UUID directories. */
final class Inbox {
    static final long LIMIT=512L*1024*1024;
    record Row(Meta meta,String title,Path folder){}
    private static final class Entry {
        Meta meta;
        Map<Integer,String> hashes=new HashMap<>();
        boolean complete,notified;
        Entry(Meta meta){this.meta=meta;}
    }
    private final Path root;
    private final Map<UUID,Entry> entries=new HashMap<>();
    private long usage;
    Inbox(Path root)throws IOException{
        this.root=directory(root);
        try(var dirs=Files.newDirectoryStream(this.root)){
            for(var d:dirs){
                if(!Files.isDirectory(d,NOFOLLOW_LINKS)||!Files.isRegularFile(d.resolve("entry.json"),NOFOLLOW_LINKS))continue;
                try{
                    var e=load(d.resolve("entry.json"),Entry.class);
                    if(!d.getFileName().toString().equals(e.meta.key().toString())||e.hashes==null)continue;
                    entries.put(e.meta.key(),e);
                    for(int i=1;i<=e.meta.count();i++)usage+=size(path(e.meta,i));
                }catch(IOException|RuntimeException invalid){/* Ignore unrelated or incomplete directories. */}
            }
        }
        purge(System.currentTimeMillis());
    }
    private static long size(Path p)throws IOException{return Files.isRegularFile(p,NOFOLLOW_LINKS)?Files.size(p):0;}
    private Path folder(Meta m)throws IOException{return directory(root.resolve(m.key().toString()));}
    private Path path(Meta m,int i)throws IOException{
        if(i<1||i>m.count())throw new IOException();
        return folder(m).resolve(i>m.pages()?"original.pdf":i+(m.secret()?".wjp":".png"));
    }
    private void persist(Entry e)throws IOException{save(folder(e.meta).resolve("entry.json"),e);}
    void begin(Meta m)throws IOException{
        if(m.event()||m.expired(System.currentTimeMillis()))throw new IOException();
        var old=entries.get(m.key());
        if(old!=null&&(!old.meta.world().equals(m.world())||!old.meta.family().equals(m.family())
                ||old.meta.serial()!=m.serial()||old.meta.pages()!=m.pages()||old.meta.secret()!=m.secret()||old.meta.pdf()!=m.pdf()))
            throw new IOException();
        if(old==null&&entries.size()>=2048)throw new IOException("cache full");
        var e=entries.computeIfAbsent(m.key(),k->new Entry(m));
        e.meta=m;persist(e);
    }
    String digest(Meta m,int i)throws IOException{
        var e=entries.get(m.key());
        if(e==null||m.expired(System.currentTimeMillis()))return "";
        String expected=e.hashes.get(i);
        if(expected==null)return "";
        try{
            if(sha(read(path(m,i),max(m,i))).equals(expected))return expected;
        }catch(IOException ignore){}
        e.hashes.remove(i);e.complete=false;persist(e);return "";
    }
    static int max(Meta m,int i){return i>m.pages()?Shelf.MAX_BYTES:PageTransfer.PAGE_BYTES+28;}
    void store(Meta m,int i,byte[] bytes,String digest)throws IOException{
        var e=entries.get(m.key());
        if(e==null||bytes.length==0||bytes.length>max(m,i)||!sha(bytes).equals(digest)||m.expired(System.currentTimeMillis()))throw new IOException();
        if(i>m.pages()&&(bytes.length<5||bytes[0]!='%'||bytes[1]!='P'||bytes[2]!='D'||bytes[3]!='F'||bytes[4]!='-'))throw new IOException();
        Path target=path(m,i);
        long proposed=usage-size(target)+bytes.length;
        if(proposed>LIMIT)throw new IOException("cache full");
        write(target,bytes);usage=proposed;
        e.hashes.put(i,digest);persist(e);
    }
    int missing(Meta m,int start)throws IOException{
        for(int i=start;i<=m.count();i++)if(digest(m,i).isEmpty())return i;
        return 0;
    }
    boolean finish(Meta m)throws IOException{
        var e=entries.get(m.key());
        if(e==null||m.expired(System.currentTimeMillis()))throw new IOException();
        for(int i=1;i<=m.count();i++)if(!e.hashes.containsKey(i))throw new IOException();
        boolean notify=m.push()&&m.important()&&!e.notified;
        e.complete=true;e.notified|=notify;persist(e);
        return notify;
    }
    byte[] picture(Meta m,int page,byte[] ticket)throws IOException{
        if(page<1||page>m.pages()||m.expired(System.currentTimeMillis())||!m.readable(System.currentTimeMillis()))throw new IOException();
        var blob=read(path(m,page),max(m,page));
        if(!sha(blob).equals(entries.get(m.key()).hashes.get(page)))throw new IOException();
        return open(m,blob,ticket);
    }
    static byte[] open(Meta m,byte[] blob,byte[] ticket)throws IOException{
        if(!m.secret())return blob;
        if(ticket.length!=PageSeals.TICKET_BYTES)throw new IOException();
        var in=java.nio.ByteBuffer.wrap(ticket);
        UUID id=new UUID(in.getLong(),in.getLong());
        return PageSeals.open(new PageSeals.Grant(id,Arrays.copyOfRange(ticket,16,48)),blob);
    }
    void purge(long now)throws IOException{
        for(var e:List.copyOf(entries.values()))if(e.meta.expired(now)){
            for(int i=1;i<=e.meta.count();i++){
                var file=path(e.meta,i);
                long length=size(file);
                if(Files.deleteIfExists(file))usage-=length;
            }
            Files.deleteIfExists(folder(e.meta).resolve("entry.json"));
            entries.remove(e.meta.key());
        }
    }
    List<Row> rows()throws IOException{
        purge(System.currentTimeMillis());
        var list=entries.values().stream().filter(e->e.complete)
                .sorted(Comparator.comparingLong((Entry e)->e.meta.serial()).reversed()).toList();
        Map<UUID,Integer> names=new HashMap<>();
        List<Row> result=new ArrayList<>();
        for(var e:list){
            var m=e.meta;
            int n=names.merge(m.family(),1,Integer::sum)-1;
            String title=m.title();
            if(n>0){
                int dot=title.lastIndexOf('.');
                if(dot<1)dot=title.length();
                title=title.substring(0,dot)+"("+n+")"+title.substring(dot);
            }
            result.add(new Row(m,title,folder(m)));
        }
        return List.copyOf(result);
    }
}
