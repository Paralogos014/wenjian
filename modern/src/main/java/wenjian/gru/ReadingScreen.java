package wenjian.gru;

import com.mojang.blaze3d.platform.NativeImage;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.*;
import net.minecraft.client.renderer.texture.DynamicTexture;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import org.lwjgl.glfw.GLFW;
import wenjian.reader.PageViewport;

final class ReadingScreen extends BookPanel {
    private final ClientTransfers.Connection link;
    private final ClientTransfers.Connection.Download download;
    private final Inbox.Row local;
    private final int pages;
    private PageViewport view;
    private Identifier texture;
    private int page=1,w,h,seq;
    int progress;
    private boolean dragging,reported;
    private EditBox jump;
    private Button prev,next;
    ReadingScreen(ClientTransfers.Connection link,ClientTransfers.Connection.Download d,Inbox.Row row){
        super(Component.literal(row==null?d.meta.title():row.title()));
        this.link=link;download=d;local=row;pages=d==null?row.meta().pages():d.meta.pages();
    }
    private Button button(int x,int y,int w,String text,Runnable f){
        return addRenderableWidget(Button.builder(Component.literal(text),b->f.run()).bounds(x,y,w,18).build());
    }
    @Override protected void init(){
        int mid=width/2,y=height-24;
        button(width-175,5,43,"整页",()->view.fit());button(width-129,5,43,"适宽",()->view.fitWidth());
        button(width-83,5,22,"−",()->zoom(-1));button(width-58,5,22,"+",()->zoom(1));
        button(width-32,5,25,"×",this::onClose);
        if(pages>1){
            prev=button(mid-112,y,46,"上一页",()->turn(page-1));
            next=button(mid+66,y,46,"下一页",()->turn(page+1));
            jump=addRenderableWidget(new EditBox(font,mid-59,y+1,34,16,Component.literal("页码")));
            jump.setFilter(s->s.matches("[0-9]{0,3}"));jump.setValue(Integer.toString(page));
            button(mid+21,y,39,"前往",this::go);
            prev.active=page>1;next.active=page<pages;
        }
        if(view==null){view=new PageViewport(width-16,height-62,1,1,8);if(local!=null)turn(1);}
        else view.resize(width-16,height-62);
    }
    private void go(){if(jump!=null&&!jump.getValue().isBlank())turn(Integer.parseInt(jump.getValue()));}
    private void turn(int n){
        if(n<1||n>pages)return;
        if(local==null){download.turn(n);return;}
        waitFor(n);int id=++seq;
        link.io(()->ClientTransfers.Connection.decode(link.cache().picture(local.meta(),n,new byte[0])),image->{
            if(id!=seq||minecraft.screen!=this)image.close();else display(image);
        },()->{if(minecraft.screen==this){link.say("本地页不可读，请重新核对缺件");onClose();}});
    }
    void waitFor(int n){
        free();page=n;progress=0;
        if(jump!=null){jump.setValue(Integer.toString(n));prev.active=n>1;next.active=n<pages;}
    }
    void display(NativeImage image){
        if(minecraft.screen!=this){image.close();return;}
        free();w=image.getWidth();h=image.getHeight();view.page(w,h);
        texture=Identifier.parse("wenjian:dynamic/gru");
        minecraft.getTextureManager().register(texture,new DynamicTexture(()->"wenjian_gru",image));
    }
    private void free(){if(texture!=null){minecraft.getTextureManager().release(texture);texture=null;}}
    @Override public void removed(){free();seq++;if(download!=null)download.end(true);}
    @Override public boolean isPauseScreen(){return false;}
    @Override public void tick(){
        long now=System.currentTimeMillis();
        if(!link.valid()||local!=null&&(local.meta().expired(now)||!local.meta().readable(now)))onClose();
    }
    private void zoom(int step){view.wheel((width-16)/2.0,(height-62)/2.0,step);}
    @Override public boolean keyPressed(net.minecraft.client.input.KeyEvent event){
        int k=event.key();
        if(jump!=null&&jump.isFocused()&&k==GLFW.GLFW_KEY_ENTER){go();return true;}
        if(jump==null||!jump.isFocused()){
            if(k==GLFW.GLFW_KEY_PAGE_DOWN||k==GLFW.GLFW_KEY_RIGHT){turn(page+1);return true;}
            if(k==GLFW.GLFW_KEY_PAGE_UP||k==GLFW.GLFW_KEY_LEFT){turn(page-1);return true;}
            if(k==GLFW.GLFW_KEY_HOME){turn(1);return true;}if(k==GLFW.GLFW_KEY_END){turn(pages);return true;}
        }
        return super.keyPressed(event);
    }
    @Override public boolean mouseClicked(net.minecraft.client.input.MouseButtonEvent event,boolean doubleClick){
        int k=event.button();double x=event.x(),y=event.y();

        if(texture!=null&&y>=30&&y<height-32){
            if(k==1){if(view.zoom()>1)view.fit();else view.wheel(x-8,y-30,4);return true;}
            if(k==0){dragging=true;setFocused(null);return true;}
        }
        return super.mouseClicked(event,doubleClick);
    }
    @Override public boolean mouseReleased(net.minecraft.client.input.MouseButtonEvent event){
        dragging=false;return super.mouseReleased(event);}
    @Override public boolean mouseDragged(net.minecraft.client.input.MouseButtonEvent event,double dx,double dy){
        int k=event.button();double x=event.x(),y=event.y();

        if(dragging&&k==0){view.drag(dx,dy);return true;}return super.mouseDragged(event,dx,dy);
    }
    @Override boolean scrollPage(double x,double y,double delta){
        if(minecraft.hasShiftDown())view.drag(0,delta*24);else view.wheel(x-8,y-30,delta);
        return true;
    }
    @Override public void extractRenderState(GuiGraphicsExtractor g,int x,int y,float dt){
        g.fill(0,0,width,height,0xff161f27);g.fill(0,0,width,28,0xff263c49);
        g.text(font,font.plainSubstrByWidth(title.getString(),Math.max(0,width-190)),10,10,0xfff4e3c6);
        if(texture!=null){
            g.enableScissor(8,30,width-8,height-32);
            var pose=g.pose();pose.pushMatrix();pose.translate((float)(8+view.left()),(float)(30+view.top()));
            pose.scale((float)view.width()/w,(float)view.height()/h);
            g.blit(texture,0,0,w,h,0,1,0,1);
            pose.popMatrix();g.disableScissor();
            if(!reported){reported=true;DeskClient.displayed(local==null?download.meta:local.meta());}
        }else g.centeredText(font,progress==0?"正在取页…":"接收中  "+progress+"%",width/2,height/2,0xffead09c);
        if(pages>1)g.text(font,"/ "+pages,width/2-19,height-19,0xffcddce4);
        else g.centeredText(font,"滚轮缩放    ·    左键拖动    ·    右键放大或复原",width/2,height-19,0xffcddce4);
        super.extractRenderState(g,x,y,dt);
    }
}
