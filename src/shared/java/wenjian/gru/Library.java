package wenjian.gru;

import java.nio.file.*;
import java.io.*;
import java.time.*;
import java.util.*;
import wenjian.reader.*;
import static java.nio.file.LinkOption.NOFOLLOW_LINKS;
import static wenjian.gru.Storage.*;

/** Worker-confined world catalogue. Only immutable entries cross to the game thread. */
final class Library implements AutoCloseable {
    record Edition(UUID key,UUID family,long serial,Shelf.Ref ref,DocumentPolicy policy,boolean configured,
                   long start,boolean released,boolean withdrawn,long day) {
        boolean readingExpired(long now){return policy.stopReading()&&policy.expired(start,now);}
        boolean live(long now){return !withdrawn&&!readingExpired(now);}
        boolean distributable(long now){return released&&live(now)&&!policy.expired(start,now);}
        Edition publish(long now,long date){
            return new Edition(key,family,serial,ref,policy,configured,start==0?now:start,true,false,date);
        }
        Edition revoke(){return new Edition(key,family,serial,ref,policy,configured,start,false,true,day);}
        int count(){return ref.pages()+(policy.savePdf()?1:0);}
        String label(){return policy.confidential()?"保密文件":ref.file();}
    }
    record Asset(byte[] data,PageSeals.Grant grant,boolean event,String hash){
        Asset(byte[] data,PageSeals.Grant grant,boolean event){this(data,grant,event,data==null?"":sha(data));}
    }
    record Preview(DocumentPolicy policy,UUID existing,long bytes){}
    record Estimate(List<Preview> rows,int errors){}
    record Listing(Map<UUID,Edition> versions,Map<String,Edition> current,Set<String> disabled) {
        Edition read(UUID key){return read(key,System.currentTimeMillis());}
        Edition read(UUID key,long now){
            var issued=versions.get(key);
            if(issued==null||disabled.contains(issued.ref.file())||issued.readingExpired(now))return null;
            if(!issued.policy.followLatest())return issued.withdrawn?null:issued;

            var latest=current.get(issued.ref.file());
            if(latest==null||!latest.live(now)||!issued.family.equals(latest.family)
                    ||issued.configured!=latest.configured||!issued.policy.equals(latest.policy))return null;
            // Withdrawing retires every snapshot. A subsequent publication may restore
            // the physical handle, never the old bytes, release state or receipts.
            if(issued.withdrawn&&!latest.released)return null;
            return latest;
        }
    }
    static final class Index {
        UUID world=UUID.randomUUID();
        long serial;
        Map<UUID,Edition> books=new LinkedHashMap<>();
        Map<UUID,Set<UUID>> receipts=new HashMap<>();
    }
    private final Path source,privateDir,indexFile;
    private final Shelf originals;
    private final EventPack event;
    private final Index state;
    private final Set<String> disabled=new HashSet<>();
    private final Map<String,DocumentPolicy> configs=new HashMap<>();
    private final Map<String,Long> signature=new HashMap<>();
    private final Cooldown<String> misses=new Cooldown<>(512);
    private final PdfHost renderer=new PdfHost();
    private record Slot(UUID edition,int page){}
    private final LinkedHashMap<Slot,Asset> recent=new LinkedHashMap<>(16,.75f,true);
    private int retained;
    private volatile Listing listing;
    private volatile Map<UUID,Set<UUID>> acknowledged=Map.of();
    private long lastCheck=-1;
    private boolean dirty;
    Library(Path world,boolean dedicated)throws IOException{
        source=directory(world.resolve("wenjian"));
        privateDir=directory(world.resolve("wenjian-gru"));
        indexFile=privateDir.resolve("library.json");
        originals=new Shelf(source);
        state=Files.exists(indexFile,NOFOLLOW_LINKS)?load(indexFile,Index.class):new Index();
        Path prepack=world.resolve("wenjian-event");
        event=dedicated&&Files.exists(prepack,NOFOLLOW_LINKS)?EventPack.load(prepack):null;
        snapshot();
    }
    UUID world(){return state.world;}
    Listing list(){return listing;}
    boolean received(UUID key,UUID who){return acknowledged.getOrDefault(key,Set.of()).contains(who);}
    void acknowledge(UUID key,UUID who)throws IOException{
        if(state.books.containsKey(key)&&state.receipts.computeIfAbsent(key,k->new HashSet<>()).add(who)){
            dirty=true;commit();
        }
    }
    private void snapshot(){
        Map<String,Edition> latest=new HashMap<>();
        for(var e:state.books.values())latest.put(e.ref.file(),e);
        var receipts=new HashMap<UUID,Set<UUID>>();
        state.receipts.forEach((k,v)->receipts.put(k,Set.copyOf(v)));
        acknowledged=Map.copyOf(receipts);
        listing=new Listing(Map.copyOf(state.books),Map.copyOf(latest),Set.copyOf(disabled));
    }
    private void commit()throws IOException{
        if(dirty){save(indexFile,state);dirty=false;}
        snapshot();
    }
    private Path folder(UUID key)throws IOException{return directory(privateDir.resolve(key.toString()));}
    private Path sidecar(String name){return source.resolve(name.substring(0,name.length()-4)+".json");}
    private static String filename(String name)throws IOException{
        if(!Shelf.safe(name)||name.contains("..")||name.length()>150||name.matches(".*[?*\"<>|].*"))throw new IOException();
        return name.toLowerCase(Locale.ROOT).endsWith(".pdf")?name:name+".pdf";
    }
    /** Keep a private snapshot for old physical copies. Do not embed private data in item tags. */
    Edition bind(String title,long now)throws Exception{return bind(title,now,null,null,true,null);}
    Edition bind(String title,long now,UUID player,String team,boolean operator,DocumentPolicy.Cover cover)throws Exception{
        String name=filename(title);
        if(misses.blocked(name,now)||listing.disabled.contains(name))throw new IOException();
        // Unknown names get one bounded filesystem lookup, never a directory listing or PDF render.
        if(!Files.isRegularFile(source.resolve(name),NOFOLLOW_LINKS)){
            misses.put(name,now,30000);throw new IOException();
        }
        if(player!=null){
            var side=sidecar(name);
            if(Files.exists(side,NOFOLLOW_LINKS)){
                var policy=DocumentPolicy.load(side);
                if(!policy.eligible(player,team)||!operator&&!policy.allowBinding())throw new IOException();
            }else if(!operator)throw new IOException();
        }
        try{
            var edition=importFile(name,now,false);
            if(edition.start==0&&edition.policy.distributionTtlHours()>0&&edition.policy.dailyAt().isEmpty()
                    &&(cover==null||edition.policy.accepts(cover,edition.ref.pages()))){
                edition=new Edition(edition.key,edition.family,edition.serial,edition.ref,edition.policy,edition.configured,
                    now,false,edition.withdrawn,edition.day);
                state.books.put(edition.key,edition);dirty=true;
            }
            commit();return edition;
        }catch(Exception e){misses.put(name,now,30000);throw e;}
    }
    private Edition importFile(String name,long now,boolean force)throws Exception{
        Path pdf=source.resolve(name),cfg=sidecar(name);
        boolean configured=Files.exists(cfg,NOFOLLOW_LINKS);
        if(!Files.isRegularFile(pdf,NOFOLLOW_LINKS)||Files.size(pdf)>Shelf.MAX_BYTES)throw new IOException();
        var old=listing.current.get(name);
        if(!configured&&old!=null&&old.configured)throw new IOException("missing policy");
        long stamp=Files.getLastModifiedTime(pdf,NOFOLLOW_LINKS).toMillis()*31+Files.size(pdf);
        var policy=configured?DocumentPolicy.load(cfg):DocumentPolicy.parse("{\"id\":\"legacy\"}");
        if(old!=null&&!force&&old.policy.equals(policy)&&Objects.equals(signature.get(name),stamp))return old;
        var ref=originals.inspect(name);
        if(!ref.file().equals(name))throw new IOException();
        if(old!=null&&old.ref.equals(ref)&&old.policy.equals(policy)&&old.configured==configured){
            signature.put(name,stamp);return old;
        }
        if(Arrays.stream(DocumentPolicy.Cover.values()).noneMatch(c->policy.accepts(c,ref.pages())))throw new IOException("carrier/page mismatch");
        if(state.books.size()>=4096)throw new IOException("catalogue full");
        UUID family=null;
        for(var e:state.books.values())if(e.ref.file().equals(name)&&e.policy.equals(policy))family=e.family;
        var e=new Edition(UUID.randomUUID(),family==null?UUID.randomUUID():family,++state.serial,ref,
            policy,configured,0,false,false,Long.MIN_VALUE);
        byte[] bytes=read(pdf,Shelf.MAX_BYTES);
        if(!sha(bytes).equals(ref.digest()))throw new IOException();
        write(folder(e.key).resolve("source.pdf"),bytes);
        signature.put(name,stamp);
        state.books.put(e.key,e);dirty=true;return e;
    }
    /** Read-only, explicit administrative estimate. Do not publish, sign, start a TTL or write snapshots. */
    Estimate preview(String target,long now)throws IOException{
        int errors=0;
        var results=new HashMap<String,Preview>();
        var duplicates=new HashSet<String>();
        try(var files=Files.newDirectoryStream(source);var check=new Shelf(source)){
            for(var file:files){
                String name=file.getFileName().toString();
                if(!name.toLowerCase(Locale.ROOT).endsWith(".pdf")||!Files.exists(sidecar(name),NOFOLLOW_LINKS))continue;
                try{
                    var p=DocumentPolicy.load(sidecar(name));
                    if(!target.equals("all")&&!target.equals(p.id()))continue;
                    if(results.containsKey(p.id())){duplicates.add(p.id());continue;}
                    var ref=check.inspect(filename(name));
                    if(Arrays.stream(DocumentPolicy.Cover.values()).noneMatch(c->p.accepts(c,ref.pages())))throw new IOException();
                    var old=listing.current.get(name);
                    boolean same=old!=null&&ref.equals(old.ref)&&old.policy.equals(p);
                    if(same&&p.expired(old.start,now))continue;
                    long bytes=p.savePdf()?Files.size(file):0;
                    for(int page=1;page<=ref.pages();page++)bytes+=check.page(ref,page).picture().length+(p.confidential()?28:0);
                    results.put(p.id(),new Preview(p,same?old.key:null,bytes));
                }catch(Exception ex){errors++;}
            }
        }
        duplicates.forEach(results::remove);
        return new Estimate(List.copyOf(results.values()),errors+duplicates.size());
    }
    /** Admin reload and scheduled releases use the same version ledger. No per-tick folder polling. */
    int refresh(String target,long now)throws Exception{
        misses.clear();disabled.clear();configs.clear();
        int errors=0;
        Set<String> conflicts=new HashSet<>();
        Map<String,String> ids=new HashMap<>();
        try(var files=Files.newDirectoryStream(source)){
            for(var file:files){
                String name=file.getFileName().toString();
                if(!name.toLowerCase(Locale.ROOT).endsWith(".pdf")||!Files.exists(sidecar(name),NOFOLLOW_LINKS))continue;
                try{
                    var p=DocumentPolicy.load(sidecar(name));
                    var prev=ids.putIfAbsent(p.id(),name);
                    if(prev!=null){conflicts.add(prev);conflicts.add(name);}
                    configs.put(name,p);
                }catch(Exception ex){disabled.add(name);errors++;}
            }
        }
        disabled.addAll(conflicts);errors+=conflicts.size();
        for(var e:listing.current.values())if(e.configured&&!configs.containsKey(e.ref.file())
                &&!(e.policy.deleteSource()&&e.policy.expired(e.start,now)))disabled.add(e.ref.file());
        for(var entry:configs.entrySet()){
            String name=entry.getKey();
            if(disabled.contains(name))continue;
            var policy=entry.getValue();
            boolean push=target!=null&&(target.equals("all")||target.equals(policy.id()));
            if(!push&&!listing.current.containsKey(name)&&policy.dailyAt().isEmpty())continue;
            try{
                var e=importFile(filename(name),now,true);
                if(push&&!e.distributable(now)&&!e.policy.expired(e.start,now)){
                    state.books.put(e.key,e.publish(now,e.day));dirty=true;
                }
            }catch(Exception ex){disabled.add(name);errors++;}
        }
        commit();lastCheck=-1;return errors;
    }
    void withdraw(String id)throws IOException{
        for(var e:state.books.values())if(e.configured&&(id.equals("all")||id.equals(e.policy.id()))){
            state.books.put(e.key,e.revoke());dirty=true;
        }
        commit();
    }
    boolean scheduled(long now)throws Exception{
        if(lastCheck==now/60000)return false;
        lastCheck=now/60000;
        boolean changed=false;
        for(var entry:configs.entrySet()){
            String name=entry.getKey();
            var e=listing.current.get(name);
            long day=entry.getValue().dueDay(Instant.ofEpochMilli(now));
            if(day==Long.MIN_VALUE||disabled.contains(name)||e!=null&&(day<=e.day||e.withdrawn))continue;
            try{
                e=importFile(name,now,true);
                if(e.policy.dueDay(Instant.ofEpochMilli(now))==day){
                    state.books.put(e.key,e.publish(now,day));dirty=true;changed|=!e.policy.expired(e.start,now);
                }
            }catch(Exception ex){disabled.add(name);changed=true;}
        }
        if(changed||dirty)commit();
        return changed;
    }
    void expire(long now)throws IOException{
        for(var e:listing.versions.values()){
            if(!e.policy.deleteSource()||!e.policy.expired(e.start,now))continue;
            Path dir=folder(e.key);
            recent.entrySet().removeIf(entry->{
                if(!entry.getKey().edition.equals(e.key))return false;
                retained-=entry.getValue().data.length;return true;
            });
            if(!Files.exists(dir.resolve("source.pdf"),NOFOLLOW_LINKS))continue;
            // Destructive expiry is explicitly opt-in. Never remove a replacement, sidecar or event pack.
            if(listing.current.get(e.ref.file())==e){
                var p=source.resolve(e.ref.file());
                if(Files.isRegularFile(p,NOFOLLOW_LINKS)&&Files.isRegularFile(sidecar(e.ref.file()),NOFOLLOW_LINKS)
                        &&DocumentPolicy.load(sidecar(e.ref.file())).equals(e.policy)&&sha(read(p,Shelf.MAX_BYTES)).equals(e.ref.digest()))
                    Files.delete(p);
            }
            for(int i=1;i<=e.ref.pages();i++){
                Files.deleteIfExists(dir.resolve(i+".page"));Files.deleteIfExists(dir.resolve(i+".key"));
            }
            Files.deleteIfExists(dir.resolve("source.pdf"));
        }
    }
    /** One page at a time, reused across readers. Legacy event misses may only stream the authorized page. */
    Asset asset(Edition e,int page,boolean fallback)throws Exception{
        if(page<1||page>e.count())throw new IOException();
        if(event(e))return prepare(e,page,fallback);
        Slot slot=new Slot(e.key,page);
        var hit=recent.get(slot);
        if(hit!=null)return hit;
        var asset=prepare(e,page,false);
        while(retained+asset.data.length>48*1024*1024){
            var first=recent.keySet().iterator().next();
            retained-=recent.remove(first).data.length;
        }
        recent.put(slot,asset);retained+=asset.data.length;
        return asset;
    }
    private Asset prepare(Edition e,int page,boolean fallback)throws Exception{
        Path dir=folder(e.key),blob=dir.resolve(page+".page"),materials=dir.resolve(page+".key");
        if(page>e.ref.pages()){
            if(e.policy.confidential()||!e.policy.savePdf())throw new IOException();
            byte[] original=read(dir.resolve("source.pdf"),Shelf.MAX_BYTES);
            if(!sha(original).equals(e.ref.digest()))throw new IOException();
            return new Asset(original,null,false);
        }
        if(event!=null&&!e.configured){
            var ticket=event.lookup(e.ref,page);
            if(ticket!=null){
                originals.confirm(e.ref);
                if(!fallback)return new Asset(null,ticket,true);
                return new Asset(originals.page(e.ref,page).picture(),null,true);
            }
        }
        if(Files.isRegularFile(blob,NOFOLLOW_LINKS)&&(!e.policy.confidential()||Files.isRegularFile(materials,NOFOLLOW_LINKS))){
            byte[] data=read(blob,PageTransfer.PAGE_BYTES+28);
            var grant=e.policy.confidential()?load(materials,PageSeals.Grant.class):null;
            return new Asset(data,grant,false);
        }
        byte[] bytes=read(dir.resolve("source.pdf"),Shelf.MAX_BYTES);
        if(!sha(bytes).equals(e.ref.digest()))throw new IOException();
        byte[] image=renderer.render(bytes,page);
        if(image.length>PageTransfer.PAGE_BYTES)throw new IOException();
        if(!e.policy.confidential()){write(blob,image);return new Asset(image,null,false);}
        var sealed=PageSeals.seal(image);
        save(materials,sealed.grant());write(blob,sealed.blob());
        return new Asset(sealed.blob(),sealed.grant(),false);
    }
    boolean event(Edition e){return event!=null&&!e.configured&&event.lookup(e.ref,1)!=null;}
    @Override public void close()throws IOException{recent.clear();originals.close();renderer.close();}
}
