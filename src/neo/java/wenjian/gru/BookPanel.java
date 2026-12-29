package wenjian.gru;

import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;

abstract class BookPanel extends Screen {
    BookPanel(Component title){super(title);}
    // 1.21 calls the four-argument background from Screen.render, after these panels have painted.
    @Override public void renderBackground(GuiGraphics g,int x,int y,float dt){}
    protected void renderBackground(GuiGraphics g){super.renderBackground(g,0,0,0);}
    boolean scrollPage(double x,double y,double delta){return false;}
    @Override public boolean mouseScrolled(double x,double y,double horizontal,double vertical){
        return scrollPage(x,y,vertical)||super.mouseScrolled(x,y,horizontal,vertical);
    }
}
