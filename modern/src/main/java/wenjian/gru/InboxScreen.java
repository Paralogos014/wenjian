package wenjian.gru;

import java.util.List;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.Button;
import net.minecraft.network.chat.Component;
import static wenjian.gru.Protocol.*;

final class InboxScreen extends BookPanel {
    private final ClientTransfers.Connection link;
    private final List<Inbox.Row> rows;
    private int offset;
    InboxScreen(ClientTransfers.Connection link,List<Inbox.Row> rows){
        super(Component.literal("收件箱"));this.link=link;this.rows=rows;
    }
    private int size(){return Math.max(1,Math.min(10,(height-97)/24));}
    private void button(int x,int y,int w,String text,Runnable f){
        addRenderableWidget(Button.builder(Component.literal(text),b->f.run()).bounds(x,y,w,19).build());
    }
    @Override protected void init(){
        int mid=width/2,w=Math.min(360,width-20);
        for(int i=offset;i<Math.min(rows.size(),offset+size());i++){
            var row=rows.get(i);var m=row.meta();int y=40+(i-offset)*24;
            String name=font.plainSubstrByWidth(row.title(),w-144);
            boolean readable=m.readable(System.currentTimeMillis());
            button(mid-w/2,y,w-65,(m.important()?"★ ":"")+name+"   ·   "+(readable?m.pages()+" 页":"已到期"),()->{
                if(!m.readable(System.currentTimeMillis()))link.say("阅读期限已到");
                else if(m.secret())link.say("保密件请手持对应成书打开");
                else minecraft.setScreen(new ReadingScreen(link,null,row));
            });
            if(m.pdf()&&readable)button(mid+w/2-62,y,62,"原件目录",()->{
                if(m.readable(System.currentTimeMillis()))net.minecraft.util.Util.getPlatform().openFile(row.folder().toFile());
            });
        }
        if(offset>0)button(mid-140,height-30,38,"上一页",()->{offset=Math.max(0,offset-size());rebuildWidgets();});
        button(mid-98,height-30,55,"刷新",link::inbox);
        button(mid-39,height-30,78,"核对缺件",()->{link.send(new Request(SYNC,NONE,0,0,""));link.say("正在核对，稍后刷新收件箱");});
        button(mid+43,height-30,55,"关闭",this::onClose);
        if(offset+size()<rows.size())button(mid+102,height-30,38,"下一页",()->{offset+=size();rebuildWidgets();});
    }
    @Override public void extractRenderState(GuiGraphicsExtractor g,int mx,int my,float dt){
        g.fill(0,0,width,height,0xf2182733);
        g.centeredText(font,"收件箱   /   "+rows.size()+" 份",width/2,10,0xfff5daa6);
        g.centeredText(font,"公开件可直接查看，密件需持书。点击核对可补领已发布的资料。",width/2,24,0xffbed5dc);
        if(rows.isEmpty())g.centeredText(font,"尚未收到文件",width/2,height/2,0xffd2dae0);
        super.extractRenderState(g,mx,my,dt);
    }
    @Override public boolean isPauseScreen(){return false;}
}
