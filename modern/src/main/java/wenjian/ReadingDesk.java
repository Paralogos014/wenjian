package wenjian;

import java.util.*;
import java.util.concurrent.*;
import java.util.function.*;
import net.minecraft.core.component.DataComponents;
import net.minecraft.network.chat.Component;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.storage.LevelResource;
import net.neoforged.neoforge.network.PacketDistributor;
import wenjian.reader.*;
import static wenjian.Wire.*;

/** Game-thread authority. Workers know only a host path or a server-side edition, never a player. */
final class ReadingDesk implements AutoCloseable {
    private final MinecraftServer server;
    private final Shelf shelf;
    private final java.nio.file.Path documents;
    private final HostPages delivery;
    private record Prepared(PageSeals.Grant ticket,Shelf.Page page) {}
    private final Archive archive;
    private final Map<UUID,Session> active=new LinkedHashMap<>();
    private final Map<UUID,Access> inspecting=new HashMap<>();
    private final ThreadPoolExecutor worker=new ThreadPoolExecutor(1,1,0L,TimeUnit.MILLISECONDS,
            new ArrayBlockingQueue<>(48),Thread.ofPlatform().daemon().name("Wenjian reader").factory());
    // Private numbered bookmarks are transient, capped, and never stored on shared copies.
    private record Mark(UUID reader,UUID book) {}
    private final Map<Mark,Integer> bookmarks=new LinkedHashMap<>(32,.75f,true) {
        @Override protected boolean removeEldestEntry(Map.Entry<Mark,Integer> e){return size()>512;}
    };
    private boolean closed;
    private int offset;

    ReadingDesk(MinecraftServer server) {
        this.server=server;
        archive=Archive.get(server);
        var world=server.getWorldPath(LevelResource.ROOT);
        documents=world.resolve("wenjian");
        shelf=new Shelf(documents);
        HostPages selected;
        try { selected=HostPages.open(server.isDedicatedServer(),world); }
        catch(java.io.IOException bad){
            com.mojang.logging.LogUtils.getLogger().warn("Invalid wenjian-event index. Retaining authorized direct delivery.");
            selected=HostPages.direct(server.isDedicatedServer());
        }
        delivery=selected;
        com.mojang.logging.LogUtils.getLogger().info("Wenjian mode {} ({} cached pages)",delivery.mode(),delivery.size());
        try {shelf.prepare();}catch(Exception ex){com.mojang.logging.LogUtils.getLogger().warn("Cannot prepare wenjian folder",ex);}
    }

    private record Access(ServerPlayer p,InteractionHand hand,PlacedBook.Copy copy,ItemStack item,
                          net.minecraft.world.level.Level origin) {
        boolean valid() {
            if(p.level()!=origin || p.isRemoved() || p.hasDisconnected() || !p.connection.isAcceptingMessages()
                    || p.level().getServer().getPlayerList().getPlayer(p.getUUID())!=p
                    || !p.isAlive() || p.isSpectator() || item.getCount()!=1)return false;
            if (copy==null) return p.getItemInHand(hand)==item;
            return !copy.isRemoved()&&copy.getLevel()==p.level()&&copy.item==item&&Wenjian.near(p,copy.getBlockPos())
                    &&p.level().getBlockEntity(copy.getBlockPos())==copy;
        }
        void dirty(){if(copy!=null)copy.setChanged();else p.getInventory().setChanged();}
        void say(String text){p.sendSystemMessage(Component.literal(text),true);}
    }

    private <T> void async(Callable<T> job,Consumer<T> reply) {
        try {
            worker.execute(()->{
                T result=null;
                try {result=job.call();}
                catch(Exception|LinkageError ex) {com.mojang.logging.LogUtils.getLogger().debug("Document unavailable",ex);}
                T value=result;
                if(!server.isStopped())server.execute(()->{if(!closed)reply.accept(value);});
            });
        } catch(RejectedExecutionException ex){reply.accept(null);}
    }

    void open(ServerPlayer p,InteractionHand hand,PlacedBook.Copy placed,ItemStack item) {
        Access access=new Access(p,hand,placed,item,p.level());
        if(item.getCount()!=1){access.say("请单独拿出一本书");return;}
        if(!access.valid()||inspecting.containsKey(p.getUUID()))return;
        UUID id=Archive.id(item);
        Component custom=item.get(DataComponents.CUSTOM_NAME);
        var route=Publication.route(id!=null,placed==null,custom!=null,item.is(Wenjian.JOURNAL.get()),
                server.isSingleplayerOwner(p.nameAndId())||p.permissions().hasPermission(net.minecraft.server.permissions.Permissions.COMMANDS_GAMEMASTER));
        if(route==Publication.Route.OPEN){
            var entry=archive.find(id);
            if(entry==null)access.say("此世界没有这份原件");
            else begin(access,entry);
            return;
        }
        if(route==Publication.Route.CREATE_NOTE){begin(access,archive.bind(item,null));return;}
        if(route==Publication.Route.UNAVAILABLE) {
            access.say(placed==null?"空白书册 · 由世界主人或管理员用文件名命名并打开一次":"请先拿起书册，再装订或开始书写");
            return;
        }
        String title=custom.getString();
        if(!Shelf.safe(title)){access.say("请使用文件名，不要加入路径");return;}
        // Never accept an arbitrary name from a client payload. Associate only a fresh, single copy.
        inspecting.put(p.getUUID(),access);
        async(()->{
            var ref=shelf.inspect(title);
            return managed(documents,ref)?null:ref;
        },ref->{
            if(inspecting.get(p.getUUID())!=access)return;
            inspecting.remove(p.getUUID());
            if(!access.valid() || !Objects.equals(custom,item.get(DataComponents.CUSTOM_NAME)) || Archive.id(item)!=null
                    || !(server.isSingleplayerOwner(p.nameAndId())||p.permissions().hasPermission(net.minecraft.server.permissions.Permissions.COMMANDS_GAMEMASTER)))return;
            if(ref==null) {
                access.say(item.is(Wenjian.JOURNAL.get())?"没有同名资料，清除书名可开始写手记":"无法绑定，请核对文件名、格式和大小");
                return;
            }
            // Remove the staging filename before distributing the copy on a dedicated server.
            // A subsequent public cover name is cosmetic and can never retarget this edition.
            var bound=archive.bind(item,ref);
            if(server.isDedicatedServer())item.remove(DataComponents.CUSTOM_NAME);
            begin(access,bound);
        });
    }

    // Legacy placed books do not carry the audience, expiry or carrier of a v4 document.
    static boolean managed(java.nio.file.Path root,Shelf.Ref ref){
        var file=ref.file();
        return file.toLowerCase(Locale.ROOT).endsWith(".pdf")&&!java.nio.file.Files.notExists(
                root.resolve(file.substring(0,file.length()-4)+".json"),java.nio.file.LinkOption.NOFOLLOW_LINKS);
    }

    void invalidate(ServerPlayer p){
        UUID id=p.getUUID();
        var staging=inspecting.get(id);
        if(staging!=null&&staging.p==p)inspecting.remove(id);
        var session=active.get(id);
        if(session!=null&&session.access.p==p){
            active.remove(id);
            session.end("");
        }
    }

    private void begin(Access a,Archive.Entry entry) {
        a.dirty();
        ServerPlayer p=a.p();
        UUID uid=p.getUUID();
        var old=active.remove(uid);
        if(old!=null)old.end("");
        var s=new Session(a,entry);
        active.put(uid,s);
        PacketDistributor.sendToPlayer(p,opening(s.sender.session(),bookmarks.getOrDefault(s.mark,1),
                s.mark.book(),a.item,entry,a.copy==null));
    }

    static Output opening(UUID session,int page,UUID copy,ItemStack item,Archive.Entry entry,boolean held){
        // The binding filename was removed before opening. Only subsequent public
        // cover names may override the localized type. Never use the archive path.
        Component custom=item.get(DataComponents.CUSTOM_NAME);
        if(custom==null && !java.util.Objects.equals(item.get(DataComponents.ITEM_NAME), item.getPrototype().get(DataComponents.ITEM_NAME)))
            custom=item.get(DataComponents.ITEM_NAME);
        String title=custom==null?item.getItem().getDescriptionId():custom.getString();
        if(title.length()>128)title=title.substring(0,Character.isHighSurrogate(title.charAt(127))?127:128);
        boolean signed=!entry.signature.isEmpty();
        int mode=signed?2:entry.writable()&&held?1:0;
        return new Output(session,custom==null?0:ReadingMark.LITERAL_COVER,OPEN,page,mode,entry.count(),
                signed?title+" · "+entry.signature:title,ReadingMark.forBook(copy,entry.writable()));
    }

    void handle(ServerPlayer p,Input msg) {
        Session s=active.get(p.getUUID());
        if(s==null||p!=s.access.p||!s.sender.session().equals(msg.session()))return;
        if(msg.op()==EXIT){active.remove(p.getUUID());s.dispose();return;}
        if(!s.valid()){s.end("阅读条件已变化");return;}
        var entry=s.entry;
        var request=new PageTransfer.Request(msg.session(),msg.revision(),msg.page());
        if(msg.op()==MISS){
            // A missing/corrupt local blob never selects a different page or skips a physical check.
            if(s.sender.fallback(p.getUUID(),request)){s.direct=true;s.pending=true;}
            return;
        }
        if(msg.op()!=TURN&&msg.op()!=SAVE&&msg.op()!=SIGN)return;
        if(!s.sender.request(p.getUUID(),request))return;
        s.current=request;
        s.direct=false;
        if(msg.op()!=TURN) {
            if(!Publication.mayWrite(s.access.copy==null,entry.pdf==null,!entry.signature.isEmpty(),s.displayed,msg.page(),msg.text())){s.end("本页不能修改");return;}
            entry.leaves[msg.page()-1]=msg.text();
            if(msg.op()==SIGN)entry.signature=p.getGameProfile().name();
            s.version=++entry.version;
            archive.setDirty();
            if(msg.op()==SIGN){s.end("已签名，手记已封存");return;}
        }
        if(entry.pdf==null) {
            s.displayed=msg.page();
            s.text(TEXT,0,0,entry.leaves[msg.page()-1]);
        } else s.pending=true;
    }

    private final class Session {
        final Access access;
        final Mark mark;
        final Archive.Entry entry;
        final PageTransfer.Sender sender;
        volatile boolean done;
        boolean busy,pending,direct;
        long version;
        int displayed,nextRender;
        volatile PageTransfer.Request current;

        Session(Access access,Archive.Entry entry) {
            this.access=access;this.entry=entry;version=entry.version;
            mark=new Mark(access.p.getUUID(),Archive.id(access.item));
            sender=new PageTransfer.Sender(access.p.getUUID(),entry.count(),this::valid);
        }
        boolean valid(){
            return !done&&!closed&&active.get(access.p.getUUID())==this&&version==entry.version
                    &&access.valid()&&archive.find(Archive.id(access.item))==entry;
        }
        void text(int op,int flag,int pages,String text) {
            int number=current==null?bookmarks.getOrDefault(mark,1):current.page();
            if(op==TEXT)bookmarks.put(mark,number);
            PacketDistributor.sendToPlayer(access.p,new Output(sender.session(),current==null?0:current.revision(),
                    op,number,flag,pages,text,new byte[0]));
        }
        void end(String reason) {
            try {
                if(!done&&!access.p.hasDisconnected()&&access.p.connection.isAcceptingMessages())text(END,0,0,reason);
            } finally {dispose();}
        }
        void dispose(){
            done=true;current=null;sender.close();
        }
        void render() {
            if(!pending||busy||nextRender>server.getTickCount())return;
            busy=true; pending=false; nextRender=server.getTickCount()+5;
            var job=current;
            var edition=entry.pdf;
            boolean useCache=!direct;
            async(()->{
                if(done||current!=job||managed(documents,edition))return null;
                var key=useCache?delivery.find(shelf,edition,job.page()):null;
                return key!=null?new Prepared(key,null):new Prepared(null,shelf.page(edition,job.page()));
            },prepared->{
                busy=false;
                if(!valid()||job!=current)return;
                if(prepared==null){end("资料暂时不可读，请核对原件或稍后重试");return;}
                if(prepared.ticket()!=null){
                    byte[] token=sender.grant(access.p.getUUID(),job,prepared.ticket());
                    if(token==null)return;
                    PacketDistributor.sendToPlayer(access.p,new Output(job.session(),job.revision(),TICKET,
                            job.page(),0,0,"",token));
                    bookmarks.put(mark,job.page());
                    return;
                }
                var page=prepared.page();
                if(page.picture()==null)text(TEXT,0,0,page.text());
                else if(!sender.rendered(job,page.picture()))end("本页无法显示");
            });
        }
    }

    void tick(){
        if(!inspecting.isEmpty())inspecting.values().removeIf(a->!a.valid());
        if(active.isEmpty())return;
        active.values().removeIf(s->{if(s.valid())return false;s.end("已离开书册");return true;});
        if(active.isEmpty())return;
        var line=List.copyOf(active.values());
        int sent=0;
        for(int i=0;i<line.size();i++){
            var s=line.get((i+offset)%line.size());
            s.render();
            if(sent>=4)continue;
            var chunk=s.sender.next(s.access.p.getUUID());
            if(chunk==null)continue;
            var r=chunk.request();
            PacketDistributor.sendToPlayer(s.access.p,new Output(r.session(),r.revision(),IMAGE,r.page(),chunk.offset(),
                    chunk.length(),"",chunk.bytes()));
            if(chunk.offset()+chunk.bytes().length==chunk.length())bookmarks.put(s.mark,r.page());
            sent++;
        }
        offset=(offset+Math.max(1,sent))%line.size();
    }
    @Override public void close(){
        closed=true;
        active.values().forEach(Session::dispose);active.clear();inspecting.clear();bookmarks.clear();
        worker.getQueue().clear();
        worker.execute(()->{try{shelf.close();}catch(Exception ex){com.mojang.logging.LogUtils.getLogger().warn("Reader cleanup failed",ex);}});
        worker.shutdown();
    }
}
