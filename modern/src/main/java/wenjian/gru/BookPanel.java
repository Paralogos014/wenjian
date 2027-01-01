package wenjian.gru;

import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;

abstract class BookPanel extends Screen {
    BookPanel(Component title){super(title);}
    // Panels opt into the full-screen background before drawing their paper.
    @Override public void extractBackground(GuiGraphicsExtractor g,int x,int y,float dt){}
    protected void extractBackground(GuiGraphicsExtractor g){super.extractBackground(g,0,0,0);}
    boolean scrollPage(double x,double y,double delta){return false;}
    @Override public boolean mouseScrolled(double x,double y,double horizontal,double vertical){
        return scrollPage(x,y,vertical)||super.mouseScrolled(x,y,horizontal,vertical);
    }
}
