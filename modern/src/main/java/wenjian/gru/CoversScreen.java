package wenjian.gru;

import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.Button;
import net.minecraft.network.chat.Component;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.item.*;
import wenjian.gru.DocumentPolicy.Cover;
import static wenjian.gru.Protocol.*;

final class CoversScreen extends BookPanel {
    private final ClientTransfers.Connection link;
    private final InteractionHand hand;
    private final ItemStack current;
    CoversScreen(ClientTransfers.Connection link,InteractionHand hand,ItemStack item){
        super(Component.literal("书册装帧"));this.link=link;this.hand=hand;current=item.copy();
    }
    private void button(int x,int y,int w,String text,Runnable f){
        addRenderableWidget(Button.builder(Component.literal(text),b->f.run()).bounds(x,y,w,19).build());
    }
    private void choose(int choice){
        if(link.valid()&&ItemStack.matches(current,minecraft.player.getItemInHand(hand)))
            link.send(new Request(STYLE,NONE,choice,hand.ordinal(),""));
        onClose();
    }
    @Override protected void init(){
        int x=width/2-132,y=height/2-83;
        var selected=Books.cover(current);
        for(Cover c:Cover.values()){
            button(x+29+c.ordinal()%2*131,y+40+c.ordinal()/2*26,97,(selected==c?"✓  ":"")+c.title,()->choose(c.ordinal()+1));
        }
        button(x+9,y+133,76,"还原普通书",()->choose(0));
        button(x+93,y+133,78,"收件箱",link::inbox);
        button(x+179,y+133,76,"取消",this::onClose);
    }
    @Override public void extractRenderState(GuiGraphicsExtractor g,int mx,int my,float dt){
        extractBackground(g);
        int x=width/2-132,y=height/2-83;
        g.fill(x,y,x+264,y+164,0xff172632);g.fill(x,y,x+264,y+2,0xffd4ac6e);
        g.text(font,title,x+11,y+9,0xffffedc2);
        g.text(font,"用铁砧命名，再右键装订。装订后书型固定。",x+11,y+23,0xffc7d6dd);
        for(Cover c:Cover.values())g.item(Books.styled(current,c),x+8+c.ordinal()%2*131,y+41+c.ordinal()/2*26);
        g.centeredText(font,"单据、表单和证件限一页。多页优先使用档案簿。",width/2,y+119,0xffedd3a0);
        super.extractRenderState(g,mx,my,dt);
    }
    @Override public boolean isPauseScreen(){return false;}
}
