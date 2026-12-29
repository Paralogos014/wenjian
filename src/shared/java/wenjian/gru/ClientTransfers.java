package wenjian.gru;

import com.mojang.blaze3d.platform.NativeImage;
import java.io.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.util.*;
import java.util.concurrent.*;
import java.util.function.Consumer;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientPacketListener;
import net.minecraft.network.chat.Component;
import net.minecraft.world.*;
import wenjian.reader.*;
import static wenjian.gru.Protocol.*;

final class ClientTransfers {
    static Connection live;
    static void join(Minecraft mc, ClientPacketListener handler){
        if(live!=null)live.close();
        Connection c=new Connection(mc,handler);live=c;
        c.io(()->{
            if(java.nio.file.Files.isDirectory(c.root,java.nio.file.LinkOption.NOFOLLOW_LINKS))c.cache();
            return true;
        },ok->{},()->c.say("无法清理过期文件，请检查本机缓存"));
    }
    static void leave(ClientPacketListener handler){
        if(live!=null&&live.handler==handler){live.close();live=null;}
    }
    static void tick(){
        var c=live;
        if(c!=null&&c.valid()&&c.store!=null&&++c.ticks%1200==0)
            c.io(()->{c.store.purge(System.currentTimeMillis());return true;},ok->{},()->{});
    }
    static void use(InteractionHand h){
        if(live==null||!live.valid())return;
        var player=live.mc.player;
        var held=player.getItemInHand(h);
        boolean fresh=Books.plain(held);
        if(!fresh&&Books.id(held)==null)return;
        if(fresh&&(!Books.named(held)||player.isShiftKeyDown()))live.mc.setScreen(new CoversScreen(live,h,held));
        else live.use(h,fresh?held.getHoverName().getString():null);
    }
    static final class Connection {
        final Minecraft mc;
        final ClientPacketListener handler;
        final Cooldown<String> missing=new Cooldown<>(256);
        final Map<UUID,Download> transfers=new HashMap<>();
        final ThreadPoolExecutor disk=new ThreadPoolExecutor(1,1,0,TimeUnit.SECONDS,new ArrayBlockingQueue<>(24),
                r->{Thread t=new Thread(r,"Wenjian GRU cache");t.setDaemon(true);return t;});
        final Path root,legacy;
        volatile Inbox store;
        String attempted;
        long nextUse;
        int ticks;
        Connection(Minecraft mc,ClientPacketListener handler){
            this.mc=mc;this.handler=handler;
            legacy=mc.gameDirectory.toPath().resolve("wenjian-cache");
            String host=mc.getCurrentServer()!=null?mc.getCurrentServer().ip:mc.getSingleplayerServer()!=null
                    ?mc.getSingleplayerServer().getWorldPath(net.minecraft.world.level.storage.LevelResource.ROOT).toString():"local";
            root=legacy.resolve("gru").resolve(Storage.sha((host+"/"+mc.getUser().getName()+"/"+DeskClient.profile(mc)).getBytes(StandardCharsets.UTF_8)));
        }
        boolean valid(){return this==live&&mc.getConnection()==handler&&mc.player!=null&&mc.level!=null;}
        void send(Request r){if(valid())DeskClient.transmit(r);}
        void close(){disk.shutdownNow();transfers.clear();}
        void use(InteractionHand hand,String name){
            long now=System.currentTimeMillis();
            if(now<nextUse)return;
            if(name!=null&&missing.blocked(name,now)){say("暂未找到此文件，稍后再试");nextUse=now+1000;return;}
            attempted=name;nextUse=now+500;
            send(new Request(OPEN,NONE,0,hand.ordinal(),""));
        }
        void say(String s){if(valid())mc.player.displayClientMessage(Component.literal(s),true);}
        void receive(Response m){
            if(m.op()==ERROR||m.op()==UNAVAILABLE){
                if(attempted!=null&&m.op()==UNAVAILABLE)missing.put(attempted,System.currentTimeMillis(),30000);
                attempted=null;say(m.text());return;
            }
            if(m.op()==OFFER){
                if(!m.meta().push())attempted=null;
                for(var old:List.copyOf(transfers.values()))if(old.meta.push()==m.meta().push())old.end(false);
                var d=new Download(m.session(),m.meta());transfers.put(m.session(),d);
                if(!d.meta.push()){
                    d.screen=new ReadingScreen(this,d,null);
                    mc.setScreen(d.screen);
                }
                if(d.meta.event()||d.transientOnly()){d.ready=true;d.turn(1);return;}
                io(()->{cache().begin(d.meta);return true;},ok->{
                    if(!d.current())return;
                    d.ready=true;
                    if(d.meta.push())d.fill(1);else d.turn(1);
                },d::fail);
                return;
            }
            var d=transfers.get(m.session());
            if(d!=null){
                if(m.op()==END){d.end(false);say(m.text());}
                else d.accept(m);
            }
        }
        Inbox cache()throws IOException{if(store==null)store=new Inbox(root);return store;}
        <T> void io(Callable<T> task,Consumer<T> done,Runnable failed){
            try{disk.execute(()->{
                try{
                    T value=task.call();
                    mc.execute(()->{
                        if(valid())done.accept(value);
                        else if(value instanceof NativeImage img)img.close();
                    });
                }catch(Exception e){mc.execute(()->{if(valid())failed.run();});}
            });}catch(RejectedExecutionException busy){failed.run();}
        }
        void inbox(){io(()->cache().rows(),rows->mc.setScreen(new InboxScreen(this,rows)),()->say("无法读取收件箱"));}
        class Download {
            final UUID session;
            final Meta meta;
            boolean ready,foreground,fallback,finished;
            int revision,number,cursor;
            String checksum;
            byte[] incoming,ticket;
            ReadingScreen screen;
            Download(UUID session,Meta meta){this.session=session;this.meta=meta;}
            boolean current(){return valid()&&transfers.get(session)==this;}
            boolean transientOnly(){return !meta.push()&&meta.expired(System.currentTimeMillis());}
            void end(boolean notify){
                if(!transfers.remove(session,this))return;
                if(notify)send(new Request(CLOSE,session,0,0,""));
                if(ticket!=null)Arrays.fill(ticket,(byte)0);
                incoming=null;
                if(!notify&&screen!=null&&mc.screen==screen)mc.setScreen(null);
            }
            void fail(){if(current()){say("文件接收失败，请检查缓存空间或稍后重试");end(true);if(screen!=null&&mc.screen==screen)mc.setScreen(null);}}
            void turn(int page){
                if(!current()||!ready||meta.push()||page<1||page>meta.pages())return;
                screen.waitFor(page);
                int seq=++revision;
                if(meta.event()||transientOnly()){ask(seq,page,true,"");return;}
                io(()->store.digest(meta,page),hash->ask(seq,page,true,hash),this::fail);
            }
            void ask(int seq,int page,boolean show,String hash){
                if(!current()||seq!=revision)return;
                foreground=show;number=page;incoming=null;cursor=0;fallback=false;
                if(ticket!=null)Arrays.fill(ticket,(byte)0);
                ticket=null;
                send(new Request(show?TURN:GET,session,seq,page,hash));
            }
            void fill(int from){
                if(!current()||meta.event()||transientOnly()||finished)return;
                int seq=revision;
                io(()->store.missing(meta,from),next->{
                    if(!current()||revision!=seq)return;
                    if(next>0){ask(++revision,next,false,"");return;}
                    io(()->store.finish(meta),notify->{
                        if(!current())return;
                        finished=true;
                        if(notify)say("收到重要文件 · "+meta.title()+"  /wenjianbox");
                        if(meta.push()){send(new Request(ACK,session,revision,0,""));end(false);}
                    },this::fail);
                },this::fail);
            }
            void accept(Response m){
                if(!current()||m.revision()!=revision||m.page()!=number)return;
                if(m.op()==HEADER){
                    if(m.length()>Inbox.max(meta,number)||m.data().length!=(foreground&&meta.secret()&&!fallback?48:0)){fail();return;}
                    checksum=m.text();ticket=m.data();cursor=0;
                    incoming=m.length()==0?null:new byte[m.length()];
                    if(incoming==null)complete();
                }else if(m.op()==PART){
                    if(incoming==null||cursor!=m.length()||m.data().length==0||m.data().length>incoming.length-cursor){fail();return;}
                    System.arraycopy(m.data(),0,incoming,cursor,m.data().length);cursor+=m.data().length;
                    if(foreground)screen.progress=(int)(cursor*100L/incoming.length);
                    if(cursor==incoming.length)complete();
                }
            }
            void complete(){
                final int seq=revision,index=number;
                final byte[] data=incoming,key=ticket;incoming=null;ticket=null;
                final String digest=checksum;
                final boolean show=foreground,miss=fallback;
                io(()->{
                    try{
                        if(meta.event()){
                            var bytes=miss?data:PageSeals.read(legacy,key);
                            if(miss&&!Storage.sha(bytes).equals(digest))throw new IOException();
                            return decode(bytes);
                        }
                        if(transientOnly()&&data!=null){
                            if(!Storage.sha(data).equals(digest))throw new IOException();
                            return show?decode(Inbox.open(meta,data,key)):null;
                        }
                        if(data!=null)store.store(meta,index,data,digest);
                        return show?decode(store.picture(meta,index,key)):null;
                    }finally{Arrays.fill(key,(byte)0);}
                },img->{
                    if(!current()||seq!=revision){if(img!=null)img.close();return;}
                    if(show)screen.display(img);
                    fill(show?1:index+1);
                },()->{
                    if(!current()||seq!=revision)return;
                    if(meta.event()&&!miss){fallback=true;send(new Request(MISS,session,seq,index,""));}
                    else fail();
                });
            }
        }
        static NativeImage decode(byte[] bytes)throws IOException{
            if(!PageTransfer.withinLimits(bytes))throw new IOException();
            return NativeImage.read(new ByteArrayInputStream(bytes));
        }
    }
}
