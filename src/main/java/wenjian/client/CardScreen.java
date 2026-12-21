package wenjian.client;

import java.util.*;
import net.minecraft.client.*;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.client.event.*;
import net.neoforged.neoforge.network.PacketDistributor;
import org.lwjgl.glfw.GLFW;
import wenjian.CardWire;
import wenjian.api.CardFace;

/** Local presentation of a server-selected snapshot. No credential decisions live here. */
public final class CardScreen extends Screen {
    private static final KeyMapping ACCEPT=new KeyMapping("key.wenjian.accept_card",GLFW.GLFW_KEY_I,"key.categories.wenjian");
    private static CardWire.Notice invite;
    private static Object invitedConnection;
    private static int inviteTicks;
    private static CardScreen active;
    private static boolean installed;
    private final UUID session,reference;
    private boolean remembered;
    private final Object connection;
    private final CardFace face;
    private final String sender;
    private int remaining,scroll;
    private boolean back,closed;
    private ResourceLocation portraitId;
    private long turned;
    private CardScreen(CardWire.Notice n){super(Component.literal(n.face().title()));session=n.session();reference=n.reference();face=n.face();sender=n.sender();remaining=n.ticks();connection=Minecraft.getInstance().getConnection();if(!face.portrait().isBlank()){var id=ResourceLocation.tryParse(face.portrait());if(id!=null&&Minecraft.getInstance().getResourceManager().getResource(id).isPresent())portraitId=id;}}
    public static void install(IEventBus bus){
        if(installed)return;installed=true;
        bus.addListener((RegisterKeyMappingsEvent e)->e.register(ACCEPT));
        NeoForge.EVENT_BUS.addListener((ClientPlayerNetworkEvent.LoggingOut e)->reset());
        NeoForge.EVENT_BUS.addListener((ClientPlayerNetworkEvent.Clone e)->reset());
        NeoForge.EVENT_BUS.addListener((RenderGuiEvent.Post e)->{
            var mc=Minecraft.getInstance();
            if(invite==null || invitedConnection!=mc.getConnection() || mc.screen!=null || mc.options.hideGui)return;
            var g=e.getGuiGraphics();
            var prompt=invite.sender()+" 出示证件 · 按 "+ACCEPT.getTranslatedKeyMessage().getString()
                    +" 查看  "+((inviteTicks+19)/20)+" 秒";
            int mid=g.guiWidth()/2, half=Math.min(mid-2,mc.font.width(prompt)/2+8);
            g.fill(mid-half,24,mid+half,42,0xe2192d3b);
            g.drawCenteredString(mc.font,mc.font.plainSubstrByWidth(prompt,half*2-4),mid,29,0xffecf6ec);
        });
        NeoForge.EVENT_BUS.addListener((ClientTickEvent.Post e)->{
            var mc=Minecraft.getInstance();
            boolean clicked=false;while(ACCEPT.consumeClick())clicked=true;
            if(invite!=null){
                if(mc.getConnection()!=invitedConnection||--inviteTicks<=0){invite=null;}
                else if(clicked&&mc.screen==null){PacketDistributor.sendToServer(new CardWire.Answer(invite.session(),true));invite=null;}
            }
            if(active!=null&&(mc.getConnection()!=active.connection||mc.player==null||mc.level==null||(active.remaining>0&&--active.remaining==0)))active.onClose();
        });
    }
    private static void reset(){invite=null;if(active!=null){active.closed=true;if(Minecraft.getInstance().screen==active)Minecraft.getInstance().setScreen(null);active=null;}}
    public static void receive(CardWire.Notice n,Object origin){
        var mc=Minecraft.getInstance();if(origin!=mc.getConnection()||mc.player==null||mc.level==null)return;
        if(n.kind()==CardWire.INVITE){invite=n;invitedConnection=origin;inviteTicks=Math.clamp(n.ticks(),1,200);}
        else if(n.kind()==CardWire.OPEN&&n.face()!=null){if(active!=null)active.onClose();invite=null;if(mc.screen!=null){PacketDistributor.sendToServer(new CardWire.Answer(n.session(),false));return;}active=new CardScreen(n);mc.setScreen(active);}
        else if(n.kind()==CardWire.END){if(invite!=null&&invite.session().equals(n.session()))invite=null;if(active!=null&&active.session.equals(n.session())){active.closed=true;active.onClose();}}
    }
    @Override protected void init(){
        addRenderableWidget(Button.builder(Component.literal("翻面  ↔"),b->flip()).bounds(width/2-70,height-29,80,20).build());
        addRenderableWidget(Button.builder(Component.literal("收起"),b->onClose()).bounds(width/2+16,height-29,54,20).build());
    }
    private void flip(){if(System.currentTimeMillis()-turned<220)return;back=!back;scroll=0;turned=System.currentTimeMillis();}
    @Override public boolean keyPressed(int key,int scan,int mods){if(key==GLFW.GLFW_KEY_LEFT||key==GLFW.GLFW_KEY_RIGHT||key==GLFW.GLFW_KEY_PAGE_DOWN||key==GLFW.GLFW_KEY_PAGE_UP||key==GLFW.GLFW_KEY_SPACE){flip();return true;}return super.keyPressed(key,scan,mods);}
    @Override public boolean mouseScrolled(double x,double y,double dx,double dy){scroll=Math.max(0,scroll-(int)(dy*18));return true;}
    @Override public boolean isPauseScreen(){return false;}
    @Override public void removed(){retire();}
    private void retire(){if(!closed&&Minecraft.getInstance().getConnection()==connection)PacketDistributor.sendToServer(new CardWire.Answer(session,false));closed=true;if(active==this)active=null;}
    @Override public void onClose(){retire();if(Minecraft.getInstance().screen==this)super.onClose();}
    @Override public void renderBackground(GuiGraphics g,int mx,int my,float delta){} // keep card text sharp
    @Override public void render(GuiGraphics g,int mx,int my,float delta){
        if(closed||minecraft.getConnection()!=connection||minecraft.player==null||minecraft.level==null)return;
        g.fill(0,0,width,height,0xD0111820);
        int w=Math.min(380,width-24),h=Math.min(230,height-70),x=(width-w)/2,y=(height-h)/2-10;
        float t=Math.min(1,(System.currentTimeMillis()-turned)/220f);float scale=turned==0?1:0.14f+0.86f*Math.abs((float)Math.cos(t*Math.PI));
        g.pose().pushPose();g.pose().translate(width/2f,0,0);g.pose().scale(scale,1,1);g.pose().translate(-width/2f,0,0);
        boolean visibleBack=t<0.5f?!back:back;
        int accent=switch(face.style()){case "identity"->0xFF43B7AD;case "medical"->0xFFD66A79;case "vault"->0xFFCBAB65;case "process"->0xFF8F89BB;case "appointment"->0xFFB48365;case "pass"->0xFF86AA70;case "freight"->0xFFC3954F;case "licence"->0xFF679B9E;default->0xFF6B9DCB;};
        g.fill(x+3,y+5,x+w+3,y+h+5,0x70000000);g.fill(x,y,x+w,y+h,0xFFF0EEE6);g.fill(x,y,x+6,y+h,accent);g.fill(x+6,y,x+w,y+31,0xFF192D3B);
        g.drawString(font,font.plainSubstrByWidth(face.title(),w-105),x+16,y+11,0xFFF8F6EF,false);g.drawString(font,visibleBack?"02 / 背面":"01 / 正面",x+w-77,y+11,0xFFA6BAC8,false);
        g.enableScissor(x+10,y+36,x+w-8,y+h-23);
        int cy=y+42-scroll;
        if(!visibleBack){
            portrait(g,x+17,cy,accent);
            int nameEnd=text(g,face.name(),x+87,cy+3,w-104,0xFF172C39);
            cy=text(g,face.subtitle(),x+87,nameEnd+5,w-104,0xFF52616A)+6;
            cy=Math.max(cy,y+109-scroll);
            cy=text(g,"编号  "+face.number(),x+18,cy,w-36,0xFF263D49)+10;
            for(String s:face.front())cy=text(g,s,x+18,cy,w-36,0xFF263D49)+7;
        }else{for(String s:face.back())cy=text(g,s,x+18,cy,w-36,0xFF263D49)+12;}
        int max=Math.max(0,cy+scroll-(y+h-27));scroll=Math.min(scroll,max);
        g.disableScissor();g.fill(x+12,y+h-22,x+w-10,y+h-21,0xFFCCD0CA);
        g.drawString(font,font.plainSubstrByWidth(face.issuer(),w-88),x+17,y+h-14,0xFF65716F,false);
        g.drawString(font,"未核验",x+w-49,y+h-14,0xFF65716F,false);
        g.pose().popPose();
        if(mx>=x&&mx<x+w&&my>=y&&my<y+31)g.renderTooltip(font,Component.literal(face.title()),mx,my);
        else if(mx>=x&&mx<x+w&&my>=y+h-22&&my<y+h)g.renderTooltip(font,Component.literal(face.issuer()),mx,my);
        if(max>0)g.drawString(font,"↕",x+w-18,y+38,0xFF52616A,false);
        g.drawCenteredString(font,sender.isEmpty()?"证件 · 滚轮阅读 · ← → 翻面":sender+" 出示 · 滚轮阅读 · "+((remaining+19)/20)+" 秒",width/2,Math.max(5,y-17),0xFFBECBD3);
        super.render(g,mx,my,delta);
        if(!remembered && !closed && minecraft.screen==this && connection==minecraft.getConnection()){
            remembered=true;
            wenjian.api.ReadingTitles.displayed(reference,face.title());
        }
    }
    private int text(GuiGraphics g,String value,int x,int y,int width,int color){for(var line:font.split(Component.literal(value),Math.max(20,width))){g.drawString(font,line,x,y,color,false);y+=12;}return y;}
    private void portrait(GuiGraphics g,int x,int y,int accent){
        g.fill(x,y,x+57,y+63,0xFFDFE3DF);
        if(portraitId!=null){g.blit(portraitId,x+2,y+2,0,0,53,59,53,59);return;}
        g.fill(x+20,y+10,x+37,y+29,accent);g.fill(x+14,y+31,x+43,y+52,accent);g.fill(x+8,y+45,x+49,y+57,accent);
    }
}
