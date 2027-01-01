package wenjian.client;

import com.mojang.blaze3d.platform.NativeImage;
import java.io.*;
import java.util.*;
import java.util.concurrent.*;
import net.neoforged.neoforge.client.event.ClientPlayerNetworkEvent;
import net.neoforged.neoforge.common.NeoForge;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.*;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.renderer.texture.DynamicTexture;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import net.neoforged.neoforge.client.network.ClientPacketDistributor;
import org.lwjgl.glfw.GLFW;
import wenjian.reader.*;
import static wenjian.Wire.*;

/** One private page on the GPU. Zoom/pan and all toolbar interactions are entirely local. */
public final class ReaderScreen extends Screen {
    private static final int TOP=29,BOTTOM=33,MARGIN=9;
    private static ReaderScreen active;
    // Disk reads, AEAD and PNG decoding must never block the rendering thread.
    private static final ThreadPoolExecutor DECODER=new ThreadPoolExecutor(0,1,20L,TimeUnit.SECONDS,
            new ArrayBlockingQueue<>(2),Thread.ofPlatform().daemon().name("Wenjian page decoder").factory());
    private final UUID session;
    private UUID memory;
    private final String publicTitle;
    private final net.minecraft.client.multiplayer.ClientPacketListener connection;
    private final net.minecraft.client.multiplayer.ClientLevel world;
    private final net.minecraft.client.player.LocalPlayer player;
    private volatile boolean retired;
    private volatile long decoding;
    private boolean ticketSeen;
    private final int count;
    private final boolean editable;
    private final PageTransfer.Receiver wire=new PageTransfer.Receiver();
    private long revision;
    private int page=1, signUntil;
    private boolean loaded,ended,wide,drag,started;
    private Identifier texture;
    private int pixelsWide,pixelsHigh;
    private PageViewport view;
    private String leaf="";
    private List<String> lines=List.of();
    private MultiLineEditBox editor;
    private EditBox jump;
    private Button back,next,sign,save;
    private int received,total,waiting;

    private ReaderScreen(Output msg){
        this(msg,wenjian.ReadingMark.caption(msg));
    }
    private ReaderScreen(Output msg,wenjian.ReadingMark.Caption caption){
        super(Component.literal(caption.display()));
        var mc=Minecraft.getInstance();
        connection=mc.getConnection();world=mc.level;player=mc.player;
        memory=wenjian.ReadingMark.read(msg.data());
        publicTitle=caption.name();
        session=msg.session();count=msg.total();editable=msg.offset()==1;
        page=Math.clamp(msg.page(),1,count);
    }
    public static void install(){
        NeoForge.EVENT_BUS.addListener((ClientPlayerNetworkEvent.LoggingOut e)->reset());
        NeoForge.EVENT_BUS.addListener((ClientPlayerNetworkEvent.Clone e)->reset());
    }
    private static void reset(){
        if(active!=null)active.retire();
    }
    private boolean sameConnection(Minecraft mc){
        return !retired && connection==mc.getConnection() && world==mc.level && player==mc.player;
    }
    public static void receive(Output msg,Object origin) {
        var mc=Minecraft.getInstance();
        try {
            if(origin!=mc.getConnection()||mc.player==null||mc.level==null)return;
            if(msg.op()==OPEN&&msg.total()>=1&&msg.total()<=512) {
                reset();
                var reader=new ReaderScreen(msg);
                active=reader;
                mc.setScreen(reader);
                if(mc.screen!=reader)reader.retire();
            } else if(active!=null&&active.session.equals(msg.session())&&active.sameConnection(mc))active.accept(msg);
        } finally {
            if(msg.op()==TICKET)Arrays.fill(msg.data(),(byte)0);
        }
    }
    private void accept(Output m){
        if(m.op()==END){
            retire();
            if(!m.text().isBlank()&&minecraft.player!=null)minecraft.player.sendOverlayMessage(Component.literal(m.text()));
            if(minecraft.screen==this)onClose();return;
        }
        if(m.revision()!=revision||m.page()!=page||loaded)return;
        if(m.op()==TICKET){
            if(ticketSeen||editable||minecraft.hasSingleplayerServer()||m.data().length!=PageSeals.TICKET_BYTES)return;
            ticketSeen=true;
            decode(m.data().clone(),true);return;
        }
        if(m.op()==IMAGE){
            var bytes=wire.receive(new PageTransfer.Chunk(new PageTransfer.Request(session,revision,page),m.offset(),m.total(),m.data()));
            received=m.offset()+m.data().length;total=m.total();waiting=0;
            if(bytes==null)return;
            decode(bytes,false);return;
        } else if(m.op()==TEXT){
            leaf=m.text();
            if(editable){editor.setValue(leaf);editor.visible=true;}
            lines=Arrays.asList(leaf.split("\n",-1));
            pixelsWide=340; pixelsHigh=Math.max(186,32+lines.size()*12);
            for(String s:lines)pixelsWide=Math.max(pixelsWide,font.width(s)+34);
        } else return;
        shown();
    }

    private void decode(byte[] input,boolean fromCache){
        final long request=revision;
        final int wanted=page;
        final var mc=minecraft;
        final var folder=mc.gameDirectory.toPath().resolve("wenjian-cache");
        decoding=request;
        try {
            DECODER.execute(()->{
                NativeImage decoded=null;
                try {
                    if(retired||decoding!=request)return;
                    var png=fromCache?PageSeals.read(folder,input):input;
                    if(retired||decoding!=request)return;
                    decoded=NativeImage.read(new ByteArrayInputStream(png));
                } catch(IOException|RuntimeException ignored) {
                    // Missing, outdated or corrupt cache. The host still decides whether to stream.
                } finally {if(fromCache)Arrays.fill(input,(byte)0);}
                NativeImage ready=decoded;
                mc.execute(()->{
                    if(!sameConnection(mc)||active!=this||request!=revision||wanted!=page||loaded){
                        if(ready!=null)ready.close();
                        return;
                    }
                    if(ready==null){failed(fromCache);return;}
                    pixelsWide=ready.getWidth();pixelsHigh=ready.getHeight();
                    var pixels=new DynamicTexture(()->"wenjian_page",ready);
                    texture=Identifier.parse("wenjian:dynamic/page");
                    mc.getTextureManager().register(texture,pixels);
                    shown();
                });
            });
        } catch(RejectedExecutionException busy){
            if(fromCache)Arrays.fill(input,(byte)0);
            failed(fromCache);
        }
    }
    private void failed(boolean fromCache){
        if(fromCache){
            ClientPacketDistributor.sendToServer(new Input(session,revision,MISS,page,""));
            waiting=0;
        } else waiting=201;
    }
    private void shown(){
        view.page(pixelsWide,pixelsHigh);
        if(wide)view.fitWidth();
        loaded=true;
        refresh();
    }

    private int paneW(){return Math.max(1,width-MARGIN*2);}
    private int paneH(){return Math.max(1,height-TOP-BOTTOM);}
    private Button button(String label,int x,int y,int w,Runnable fn){
        return addRenderableWidget(Button.builder(Component.literal(label),b->fn.run()).bounds(x,y,w,18).build());
    }
    @Override protected void init(){
        if(view==null)view=new PageViewport(paneW(),paneH(),1,1,8);
        else view.resize(paneW(),paneH());
        int y=height-25;
        int mid=width/2;
        back=button("◀",mid-89,y,24,()->turn(page-1));
        next=button("▶",mid+65,y,24,()->turn(page+1));
        jump=addRenderableWidget(new EditBox(font,mid-55,y+1,33,16,Component.literal("页码")));
        jump.setMaxLength(3);
        jump.setFilter(v->v.matches("[0-9]*"));
        jump.setValue(Integer.toString(page));
        button("前往",mid+21,y,39,this::go);
        if(width>=270){
            button("首页",mid-133,y,39,()->turn(1));
            button("末页",mid+94,y,39,()->turn(count));
        }
        button("×",width-29,5,21,this::onClose);
        if(editable) {
            String draft=editor==null?leaf:editor.getValue();
            editor=addRenderableWidget(MultiLineEditBox.builder().setX(MARGIN+7).setY(TOP+6)
                    .setPlaceholder(Component.literal("记录见闻…")).build(font,paneW()-14,paneH()-19,Component.literal("袖珍手记")));
            editor.setCharacterLimit(128);editor.setValue(draft);editor.visible=loaded;
            save=button("保存",width-147,5,43,()->save(false));
            sign=button("签名封存",width-100,5,67,this::seal);
            signUntil=0;
            editor.setValueListener(value->{signUntil=0;sign.setMessage(Component.literal("签名封存"));});
        } else {
            button("整页",width-175,5,44,()->{wide=false;view.fit();});
            button("适宽",width-127,5,44,()->{wide=true;view.fitWidth();});
            button("−",width-79,5,21,()->zoom(-1));
            button("+",width-55,5,21,()->zoom(1));
        }
        refresh();
        if(!started){started=true;turn(page);}
    }
    private void refresh(){
        back.active=page>1;next.active=page<count;
        if(editable){sign.active=loaded;save.active=loaded;}
    }
    private void go(){
        if(!jump.getValue().isEmpty())turn(Math.clamp(Integer.parseInt(jump.getValue()),1,count));
        setFocused(null);
    }
    private void seal(){
        if(signUntil>minecraft.gui.getGuiTicks())save(true);
        else {signUntil=minecraft.gui.getGuiTicks()+80;sign.setMessage(Component.literal("确认只读"));}
    }
    @Override public void tick(){
        if(!sameConnection(minecraft)){
            retire();
            if(minecraft.screen==this)onClose();
            return;
        }
        if(!loaded)waiting++;
        if(editable&&signUntil!=0&&signUntil<=minecraft.gui.getGuiTicks()){
            signUntil=0;sign.setMessage(Component.literal("签名封存"));
        }
    }
    private void zoom(int n){view.wheel(paneW()*.5,paneH()*.5,n);}
    private void save(boolean seal){
        if(!editable||!loaded||ended)return;
        String text=editor.getValue();
        if(!seal&&text.equals(leaf))return;
        ClientPacketDistributor.sendToServer(new Input(session,++revision,seal?SIGN:SAVE,page,text));
        leaf=text;
        if(seal){loaded=false;refresh();}
    }
    private void turn(int target){
        if(target<1||target>count||ended)return;
        if(editable&&loaded)save(false);
        signUntil=0;if(sign!=null)sign.setMessage(Component.literal("签名封存"));
        page=target;loaded=false;received=total=waiting=0;
        decoding=0;ticketSeen=false;leaf="";lines=List.of();
        if(editor!=null)editor.visible=false;
        jump.setValue(Integer.toString(page));release();refresh();
        wire.expect(new PageTransfer.Request(session,++revision,page));
        ClientPacketDistributor.sendToServer(new Input(session,revision,TURN,page,""));
    }
    private void release(){
        if(texture!=null){minecraft.getTextureManager().release(texture);texture=null;}
    }
    private void retire(){
        retired=true;ended=true;loaded=false;
        if(active==this)active=null;
        decoding=0;leaf="";lines=List.of();
        if(editor!=null){editor.setValue("");editor.visible=false;}
        release();wire.close();
    }
    @Override public void removed(){
        try{
            if(sameConnection(minecraft)){
                save(false);ClientPacketDistributor.sendToServer(new Input(session,++revision,EXIT,page,""));
            }
        }finally{retire();super.removed();}
    }
    @Override public boolean isPauseScreen(){return false;}
    private boolean paper(double x,double y){return x>=MARGIN&&x<width-MARGIN&&y>=TOP&&y<height-BOTTOM;}
    @Override public boolean mouseClicked(net.minecraft.client.input.MouseButtonEvent event,boolean doubleClick){
        int key=event.button();double x=event.x(),y=event.y();

        if(!editable&&loaded&&key==1&&paper(x,y)){
            if(view.zoom()>1){wide=false;view.fit();}else view.wheel(x-MARGIN,y-TOP,4);
            return true;
        }
        if(!editable&&loaded&&key==0&&paper(x,y)){
            drag=true;setFocused(null);return true;
        }
        return super.mouseClicked(event,doubleClick);
    }
    @Override public boolean mouseReleased(net.minecraft.client.input.MouseButtonEvent event){

        drag=false;return super.mouseReleased(event);
    }
    @Override public boolean mouseDragged(net.minecraft.client.input.MouseButtonEvent event,double dx,double dy){
        int key=event.button();double x=event.x(),y=event.y();

        if(drag&&key==0){view.drag(dx,dy);return true;}
        return super.mouseDragged(event,dx,dy);
    }
    @Override public boolean mouseScrolled(double x,double y,double sx,double sy){
        if(!editable&&paper(x,y)){
            if(minecraft.hasShiftDown())view.drag(0,sy*22);
            else view.wheel(x-MARGIN,y-TOP,sy);
            return true;
        }
        return super.mouseScrolled(x,y,sx,sy);
    }
    @Override public boolean keyPressed(net.minecraft.client.input.KeyEvent event){
        int key=event.key();
        if(jump.isFocused()&&(key==GLFW.GLFW_KEY_ENTER||key==GLFW.GLFW_KEY_KP_ENTER)){go();return true;}
        if(key==GLFW.GLFW_KEY_PAGE_DOWN){turn(page+1);return true;}
        if(key==GLFW.GLFW_KEY_PAGE_UP){turn(page-1);return true;}
        if(!editable&&!jump.isFocused()){
            if(key==GLFW.GLFW_KEY_LEFT){turn(page-1);return true;}
            if(key==GLFW.GLFW_KEY_RIGHT){turn(page+1);return true;}
            if(key==GLFW.GLFW_KEY_HOME){turn(1);return true;}
            if(key==GLFW.GLFW_KEY_END){turn(count);return true;}
        }
        return super.keyPressed(event);
    }
    // Screen.render draws its own blurred background before the widgets. Our page
    // has already been drawn by that point and must stay sharp.
    @Override public void extractBackground(GuiGraphicsExtractor g,int mx,int my,float partial){}
    @Override public void extractRenderState(GuiGraphicsExtractor g,int mx,int my,float partial){
        if(!sameConnection(minecraft)){retire();return;}
        g.fill(0,0,width,height,0xff171e24);
        g.fill(0,0,width,27,0xff29343b);
        g.fill(9,8,12,20,0xffedb75c);
        g.text(font,font.plainSubstrByWidth(title.getString(),Math.max(10,width-244)),17,10,0xfff5ead2,false);
        if(!editable&&width>=285)g.text(font,Math.round(view.zoom()*100)+"%",width-216,10,0xffbad0ce,false);
        g.text(font,"/ "+count,width/2-17,height-20,0xffe6e0d6,false);
        if(!loaded) {
            String status=total==0?"正在取页…":"正在接收 "+Math.min(100,100L*received/total)+"%";
            if(waiting>200)status="等候响应 · 点击「前往」重新取页";
            g.centeredText(font,status,width/2,height/2-5,0xffebc776);
        } else if(!editable){
            g.enableScissor(MARGIN,TOP,width-MARGIN,height-BOTTOM);
            var pose=g.pose();pose.pushMatrix();
            pose.translate((float)(MARGIN+view.left()),(float)(TOP+view.top()));
            float scale=(float)(view.width()/pixelsWide);
            pose.scale(scale,scale);
            if(texture!=null)g.blit(texture,0,0,pixelsWide,pixelsHigh,0,1,0,1);
            else{
                g.fill(0,0,pixelsWide,pixelsHigh,0xfff9f0d9);
                g.fill(10,0,11,pixelsHigh,0xffbb806c);
                for(int i=0;i<lines.size();i++)g.text(font,lines.get(i),17,14+i*12,0xff252d32,false);
            }
            pose.popMatrix();g.disableScissor();
            if(memory!=null && active==this && minecraft.screen==this && sameConnection(minecraft)
                    && (texture!=null || !leaf.isBlank())){
                var once=memory;memory=null;
                wenjian.api.ReadingTitles.displayed(once,publicTitle);
            }
        }
        if(width>=550) {
            String help=editable?"翻页、退出自动保存":"拖动平移 · 滚轮缩放";
            g.text(font,help,11,height-20,0xffadc0c3,false);
        }
        super.extractRenderState(g,mx,my,partial);
    }
}
