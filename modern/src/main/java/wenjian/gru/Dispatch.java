package wenjian.gru;

import com.mojang.brigadier.arguments.StringArgumentType;
import java.nio.ByteBuffer;
import java.util.*;
import java.util.concurrent.*;
import java.util.function.Consumer;
import net.minecraft.commands.*;
import net.minecraft.network.chat.Component;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.item.*;
import net.minecraft.world.level.storage.LevelResource;
import org.slf4j.LoggerFactory;
import wenjian.reader.*;
import wenjian.gru.DocumentPolicy.Cover;
import wenjian.gru.Library.Edition;
import static wenjian.gru.Protocol.*;
import static net.minecraft.commands.Commands.*;
import static wenjian.gru.Gru.send;

final class Dispatch {
    private static final org.slf4j.Logger LOG=LoggerFactory.getLogger("wenjian");
    static Desk desk;
    static void registerCommands(com.mojang.brigadier.CommandDispatcher<CommandSourceStack> commands){
        var root=literal("wenjian").requires(s->s.permissions().hasPermission(net.minecraft.server.permissions.Permissions.COMMANDS_GAMEMASTER));
        for(String action:List.of("push","preview","withdraw"))
            root.then(literal(action).then(argument("id",StringArgumentType.word()).executes(c->
                admin(c.getSource(),action,StringArgumentType.getString(c,"id")))));
        for(String action:List.of("status","reload"))
            root.then(literal(action).executes(c->admin(c.getSource(),action,"all")));
        commands.register(root);
    }
    private static int admin(CommandSourceStack source,String action,String id){
        if(desk==null||desk.library==null){source.sendFailure(Component.literal("文库未就绪，请检查服务端日志"));return 0;}
        desk.command(source,action,id);return 1;
    }
    static boolean connected(ServerPlayer p){
        return p!=null&&p.connection!=null&&!p.hasDisconnected()&&p.level().getServer().getPlayerList().getPlayer(p.getUUID())==p
            &&!p.getClass().getName().startsWith("carpet.patches.")&&!p.getClass().getSimpleName().contains("FakePlayer")
            &&Gru.canSend(p);
    }
    private static boolean eligible(ServerPlayer p,Edition e){
        return e.policy().eligible(p.getUUID(),p.getTeam()==null?null:p.getTeam().getName());
    }
    static final class Desk {
        final MinecraftServer server;
        final ThreadPoolExecutor worker=new ThreadPoolExecutor(1,1,0,TimeUnit.SECONDS,new ArrayBlockingQueue<>(64),
                r->{Thread t=new Thread(r,"Wenjian GRU library");t.setDaemon(true);return t;});
        final Map<UUID,Flow> sessions=new LinkedHashMap<>();
        final Set<ServerPlayer> inspecting=new HashSet<>();
        final Map<ServerPlayer,Set<UUID>> manual=new HashMap<>();
        final Cooldown<UUID> controls=new Cooldown<>(256),sync=new Cooldown<>(256);
        final Cooldown<String> failures=new Cooldown<>(1024);
        volatile Library library;
        volatile boolean closed;
        boolean maintenance;
        int offset;
        Desk(MinecraftServer server){
            this.server=server;
            var world=server.getWorldPath(LevelResource.ROOT);
            boolean dedicated=server.isDedicatedServer();
            execute(()->{
                var lib=new Library(world,dedicated);
                int errors=lib.refresh(null,System.currentTimeMillis());
                lib.scheduled(System.currentTimeMillis());
                lib.expire(System.currentTimeMillis());
                if(errors>0)LOG.warn("Wenjian disabled {} invalid entries",errors);
                library=lib;
                return true;
            },ok->{if(ok!=null)broadcast();else LOG.error("Wenjian library unavailable. Check server-side files.");});
        }
        <T> void execute(Callable<T> task,Consumer<T> callback){
            try{
                worker.execute(()->{
                    T value=null;
                    try{value=task.call();}catch(Exception|LinkageError ex){LOG.debug("Wenjian task failed",ex);}
                    T result=value;
                    if(!closed)server.execute(()->{if(!closed)callback.accept(result);});
                });
            }catch(RejectedExecutionException busy){callback.accept(null);}
        }
        void stop(){
            closed=true;sessions.clear();inspecting.clear();
            worker.shutdown();
            try{if(worker.awaitTermination(10,TimeUnit.SECONDS)&&library!=null)library.close();}
            catch(Exception e){LOG.warn("Reader shutdown incomplete");}
        }
        void drop(ServerPlayer p){inspecting.remove(p);manual.remove(p);sessions.values().removeIf(f->f.player==p);}
        void command(CommandSourceStack source,String action,String id){
            if(action.equals("status")){
                source.sendSuccess(()->Component.literal("文库 "+library.list().current().size()+" 份 · 传输会话 "+sessions.size()+" · 后台队列 "+worker.getQueue().size()),false);return;
            }
            if(action.equals("preview")){
                execute(()->library.preview(id,System.currentTimeMillis()),estimate->{
                    if(estimate==null){source.sendFailure(Component.literal("预览失败"));return;}
                    long total=0;int viewers=0;
                    for(var row:estimate.rows())for(var p:server.getPlayerList().getPlayers()){
                        if(!connected(p)||!row.policy().eligible(p.getUUID(),p.getTeam()==null?null:p.getTeam().getName())
                            ||row.existing()!=null&&library.received(row.existing(),p.getUUID()))continue;
                        total+=row.bytes();viewers++;
                    }
                    String text=String.format(Locale.ROOT,"可发布 %d 份 · 未签收 %d 人次 · 无缓存约 %.2f MiB · 错误 %d",
                        estimate.rows().size(),viewers,total/1048576.0,estimate.errors());
                    source.sendSuccess(()->Component.literal(text),false);
                });return;
            }
            execute(()->{
                if(action.equals("withdraw")){library.withdraw(id);return 0;}
                return library.refresh(action.equals("push")?id:null,System.currentTimeMillis());
            },errors->{
                if(errors==null){source.sendFailure(Component.literal("处理失败，请检查目录和配置"));return;}
                failures.clear();
                int docs=0,players=0;
                for(var e:library.list().current().values()){
                    if(!e.configured()||!id.equals("all")&&!e.policy().id().equals(id)
                            ||library.list().disabled().contains(e.ref().file()))continue;
                    docs++;
                    for(var p:server.getPlayerList().getPlayers())if(connected(p)&&eligible(p,e)&&!library.received(e.key(),p.getUUID()))players++;
                }
                String text="匹配 "+docs+" 份 · 在线未签收 "+players+" 人次 · 配置错误 "+errors;
                source.sendSuccess(()->Component.literal(text),false);
                broadcast();
            });
        }
        void broadcast(){for(var p:server.getPlayerList().getPlayers())offer(p,false);}
        void offer(ServerPlayer player,boolean explicit){
            if(library==null||!connected(player)||sessions.values().stream().anyMatch(f->f.player==player&&f.push))return;
            long now=System.currentTimeMillis();
            if(explicit)manual.put(player,new HashSet<>());
            var checked=manual.get(player);
            for(var e:library.list().current().values()){
                if(!e.distributable(now)||library.list().disabled().contains(e.ref().file())||!eligible(player,e)
                    ||(checked==null?library.received(e.key(),player.getUUID()):!checked.add(e.key())))continue;
                start(player,e,null,null);return;
            }
            manual.remove(player);
        }
        void handle(ServerPlayer p,Request r){
            if(library==null)return;
            long now=System.currentTimeMillis();
            if(r.op()==SYNC){
                if(!sync.blocked(p.getUUID(),now)){sync.put(p.getUUID(),now,10000);offer(p,true);}
                return;
            }
            if(r.op()==OPEN||r.op()==STYLE){
                if(controls.blocked(p.getUUID(),now)||inspecting.contains(p)||!p.isAlive()||p.isSpectator())return;
                controls.put(p.getUUID(),now,300);
                if(r.number()<0||r.number()>1)return;
                var hand=InteractionHand.values()[r.number()];
                var item=p.getItemInHand(hand);
                if(r.op()==STYLE){
                    if(Books.plain(item)&&r.revision()<=Cover.values().length)
                        p.setItemInHand(hand,Books.styled(item,r.revision()==0?null:Cover.values()[r.revision()-1]));
                    return;
                }
                UUID id=Books.id(item);
                if(id!=null){
                    var e=library.list().read(id,now);
                    if(e==null||!eligible(p,e)||!e.policy().accepts(Books.cover(item),e.ref().pages()))
                        send(p,notice(ERROR,NONE,"此册当前不可读"));
                    else start(p,e,hand,item);
                    return;
                }
                if(!Books.plain(item)||!Books.named(item))return;
                String title=item.getHoverName().getString(),key=p.getUUID()+"/"+title;
                if(!Shelf.safe(title)||failures.blocked(key,now))return;
                var cover=Books.cover(item)==null?Cover.BOOK:Books.cover(item);
                inspecting.add(p);
                var team=p.getTeam()==null?null:p.getTeam().getName();
                boolean operator=p.permissions().hasPermission(net.minecraft.server.permissions.Permissions.COMMANDS_GAMEMASTER)||server.isSingleplayerOwner(p.nameAndId());
                var who=p.getUUID();
                execute(()->library.bind(title,now,who,team,operator,cover),e->{
                    if(!inspecting.remove(p)||!connected(p)||!p.isAlive()||p.isSpectator()||p.getItemInHand(hand)!=item
                            ||!Books.plain(item)||!Books.named(item)||!title.equals(item.getHoverName().getString()))return;
                    if(e==null||library.list().read(e.key(),System.currentTimeMillis())!=e||!eligible(p,e)
                            ||!(p.permissions().hasPermission(net.minecraft.server.permissions.Permissions.COMMANDS_GAMEMASTER)||server.isSingleplayerOwner(p.nameAndId())||e.policy().allowBinding())){
                        failures.put(key,System.currentTimeMillis(),30000);
                        send(p,notice(UNAVAILABLE,NONE,"文件不存在或无装订权限，30 秒后可重试"));return;
                    }
                    if(!e.policy().accepts(cover,e.ref().pages())){
                        send(p,notice(ERROR,NONE,"载体不匹配，请改用允许的书型。多页默认使用档案簿"));return;
                    }
                    ItemStack out=Books.signed(item,cover,e,p.getGameProfile().name());
                    p.setItemInHand(hand,out);start(p,e,hand,out);
                });
                return;
            }
            Flow f=sessions.get(r.session());
            if(f==null||f.player!=p)return;
            if(r.op()==CLOSE){sessions.remove(f.session);return;}
            if(!f.valid()){f.end();return;}
            if(r.op()==ACK&&f.push){
                sessions.remove(f.session);
                execute(()->{library.acknowledge(f.edition.key(),p.getUUID());return true;},ok->{if(ok!=null)offer(p,false);});return;
            }
            f.request(r);
        }
        void start(ServerPlayer p,Edition e,InteractionHand hand,ItemStack item){
            boolean push=item==null;
            sessions.values().removeIf(f->f.player==p&&f.push==push);
            Flow f=new Flow(p,e,hand,item);
            sessions.put(f.session,f);
            var policy=e.policy();
            var meta=new Meta(library.world(),e.key(),e.family(),e.serial(),e.label(),e.ref().pages(),policy.confidential(),
                policy.savePdf(),policy.important(),policy.purgeClient()?policy.deadline(e.start()):0,push,library.event(e),
                policy.stopReading()?policy.deadline(e.start()):0);
            send(p,new Response(OFFER,f.session,0,0,0,"",new byte[0],meta));
        }
        void tick(){
            if(library==null)return;
            if(server.getTickCount()%1200==0&&!maintenance){
                maintenance=true;
                execute(()->{long now=System.currentTimeMillis();library.expire(now);return library.scheduled(now);},
                    changed->{maintenance=false;if(Boolean.TRUE.equals(changed))broadcast();});
            }
            if(sessions.isEmpty())return;
            var list=List.copyOf(sessions.values());
            for(var f:list){
                if(!f.valid()){
                    f.end();
                    if(f.push)offer(f.player,false);
                }
                else if(server.getTickCount()-f.activity>2400&&f.busyOrQueued())f.end();
                else f.pump();
            }
            int sent=0;Set<ServerPlayer> used=new HashSet<>();
            for(int pass=0;pass<2;pass++)for(int i=0;i<list.size()&&sent<4;i++){
                if(pass==1&&Gru.slow(server)&&server.getTickCount()%5!=0)break;
                var f=list.get((i+offset)%list.size());
                if(!sessions.containsKey(f.session)||f.background!=(pass==1)||f.data==null||!used.add(f.player))continue;
                f.part();sent++;
                if(pass==1)break;
            }
            offset=(offset+Math.max(1,sent))%list.size();
        }
        final class Flow {
            final UUID session=UUID.randomUUID();
            final ServerPlayer player;
            final Edition edition;
            final InteractionHand hand;
            final ItemStack item;
            final boolean push;
            final Object level;
            int revision,page,cursor,activity=server.getTickCount(),lastTurn=-100;
            boolean background,busy,missed;
            Request pending;
            byte[] data;
            Flow(ServerPlayer p,Edition e,InteractionHand h,ItemStack i){
                player=p;edition=e;hand=h;item=i;push=i==null;level=p.level();
            }
            boolean busyOrQueued(){return push||busy||pending!=null||data!=null;}
            boolean valid(){
                if(!connected(player)||!eligible(player,edition)||library.list().disabled().contains(edition.ref().file()))return false;
                long now=System.currentTimeMillis();
                if(push){
                    var latest=library.list().current().get(edition.ref().file());
                    return latest!=null&&latest.key().equals(edition.key())&&latest.distributable(now);
                }
                UUID key=Books.id(item);
                var resolved=key==null?null:library.list().read(key,now);
                return resolved!=null&&resolved.key().equals(edition.key())&&player.isAlive()&&!player.isSpectator()
                    &&player.level()==level&&player.getItemInHand(hand)==item
                    &&resolved.policy().accepts(Books.cover(item),resolved.ref().pages());
            }
            void end(){if(sessions.remove(session)!=null)send(player,notice(END,session,"阅读或接收条件已变化"));}
            void request(Request r){
                boolean bg=r.op()==GET,fall=r.op()==MISS;
                if(!bg&&!fall&&r.op()!=TURN||push&&!bg||r.number()<1||r.number()>(bg?edition.count():edition.ref().pages()))return;
                if(library.event(edition)&&bg)return;
                if(fall){
                    if(!library.event(edition)||missed||r.revision()!=revision||r.number()!=page)return;
                    missed=true;
                }else{
                    if(r.revision()<=revision)return;
                    missed=false;
                }
                data=null;revision=r.revision();page=r.number();activity=server.getTickCount();background=bg;
                pending=r;pump();
            }
            void pump(){
                if(busy||pending==null||server.getTickCount()-lastTurn<(background?1:3))return;
                // Bound queued conversions and live byte arrays. A reader may jump ahead of bulk jobs.
                long occupied=0;int jobs=0;
                for(var f:sessions.values()){
                    if(f.busy)jobs++;
                    if(f.data!=null)occupied+=f.data.length;
                }
                if(jobs>=(background?2:5)||occupied>(background?48L:80L)*1024*1024)return;
                var r=pending;pending=null;busy=true;lastTurn=server.getTickCount();
                execute(()->library.asset(edition,r.number(),r.op()==MISS),a->{
                    busy=false;
                    if(sessions.get(session)!=this)return;
                    if(!valid()){end();return;}
                    if(revision!=r.revision()||pending!=null){pump();return;}
                    if(a==null){end();return;}
                    byte[] key=new byte[0];
                    if(!background&&a.grant()!=null){
                        var grant=a.grant();
                        key=ByteBuffer.allocate(48).putLong(grant.id().getMostSignificantBits()).putLong(grant.id().getLeastSignificantBits()).put(grant.key()).array();
                    }
                    boolean hit=!a.hash().isEmpty()&&a.hash().equals(r.digest());
                    data=hit?null:a.data();cursor=0;activity=server.getTickCount();
                    send(player,new Response(HEADER,session,revision,page,data==null?0:data.length,a.hash(),key,null));
                    Arrays.fill(key,(byte)0);
                });
            }
            void part(){
                int next=Math.min(cursor+PageTransfer.PART_BYTES,data.length);
                send(player,new Response(PART,session,revision,page,cursor,"",Arrays.copyOfRange(data,cursor,next),null));
                cursor=next;activity=server.getTickCount();
                if(cursor==data.length)data=null;
            }
        }
    }
}
