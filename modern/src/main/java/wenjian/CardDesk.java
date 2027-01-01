package wenjian;

import java.util.*;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.phys.HitResult;
import net.neoforged.neoforge.network.PacketDistributor;
import wenjian.api.CardFace;
import wenjian.api.CardViews;
import static wenjian.CardWire.*;

/** Main-thread custody checks. One presentation per participant, no roster scan or chunk tickets. */
final class CardDesk {
    private final Map<UUID,View> participants=new HashMap<>();
    private final Set<View> views=new HashSet<>();
    private static boolean present(ServerPlayer p){
        return p.isAlive()&&!p.isRemoved()&&!p.isSpectator()&&!p.hasDisconnected()
            &&p.connection.isAcceptingMessages()&&p.level().getServer().getPlayerList().getPlayer(p.getUUID())==p;
    }
    // Both endpoints are player eyes in world space, including on rotated ship interiors.
    private static boolean visible(ServerPlayer from,ServerPlayer to){
        if(from.level()!=to.level())return false;
        var a=from.getEyePosition();
        var b=to.getEyePosition();
        return a.distanceToSqr(b)<=9 && from.level().clip(new ClipContext(a,b,ClipContext.Block.COLLIDER,
                ClipContext.Fluid.NONE,from)).getType()==HitResult.Type.MISS;
    }
    private static void hint(ServerPlayer p,String s){p.sendSystemMessage(Component.literal(s),true);}

    private static final class View {
        final ServerPlayer owner,reader;
        final net.minecraft.server.level.ServerLevel world;
        final InteractionHand hand;
        final ItemStack original,printed;
        final Presentation lease;
        final CardFace face;
        final UUID reference;
        View(ServerPlayer owner,ServerPlayer reader,InteractionHand hand,CardFace face){
            this.owner=owner;this.reader=reader;this.hand=hand;this.world=owner.level();
            this.original=owner.getItemInHand(hand);this.printed=original.copy();
            this.face=face;
            // Do not expose item data or the credential as a notebook key. Renaming an item
            // only changes its cover, not its signed custom data.
            var data=printed.get(net.minecraft.core.component.DataComponents.CUSTOM_DATA);
            reference=ReadingMark.reference("card/"+face.style(),data==null?face.number():data.copyTag().toString());
            lease=new Presentation(reader.getUUID(),owner!=reader,owner.level().getServer().getTickCount());
        }
        boolean physical(){
            return present(owner)&&owner.level()==world&&owner.getItemInHand(hand)==original&&original.getCount()==1
                &&ItemStack.isSameItemSameComponents(original,printed)
                &&(!lease.shared || present(reader)&&visible(owner,reader));
        }
        boolean live(){return lease.live(owner.level().getServer().getTickCount(),physical());}
        void send(int kind){
            int ticks=kind==INVITE?Presentation.INVITE_TICKS:kind==OPEN&&lease.shared?Presentation.VIEW_TICKS:0;
            String sender=lease.shared&&kind!=END?owner.getGameProfile().name():"";
            PacketDistributor.sendToPlayer(reader,new Notice(lease.session,kind,sender,ticks,
                kind==OPEN?face:null,kind==OPEN?reference:null));
        }
    }
    void start(ServerPlayer owner,ServerPlayer reader,InteractionHand hand){
        if(!present(owner)||!present(reader))return;
        if(reader!=owner&&!visible(owner,reader)){hint(owner,"请靠近到 3 格内，确保视线无遮挡");return;}
        if(participants.containsKey(owner.getUUID())||participants.containsKey(reader.getUUID())){
            hint(owner,"已有证件正在出示或查看");return;
        }
        CardFace face=CardViews.print(owner,owner.getItemInHand(hand));
        if(face==null){hint(owner,"这张证件没有可读的证面");return;}
        var view=new View(owner,reader,hand,face);
        views.add(view);
        participants.put(owner.getUUID(),view);
        participants.put(reader.getUUID(),view);
        view.send(view.lease.shared?INVITE:OPEN);
        if(view.lease.shared)hint(owner,"已邀请对方查看 · 换手或收起即可停止出示");
    }
    void reply(ServerPlayer p,Answer request){
        var view=participants.get(p.getUUID());
        if(view==null||view.reader!=p||!view.lease.session.equals(request.session()))return;
        if(view.lease.answer(p.getUUID(),request.session(),request.accept(),p.level().getServer().getTickCount(),view.physical())){
            view.send(OPEN);
            hint(view.owner,"对方正在查看证件");
        }else if(!view.live())end(view);
    }
    void invalidate(ServerPlayer p){
        var view=participants.get(p.getUUID());
        if(view!=null&&(view.owner==p||view.reader==p))end(view);
    }
    void tick(){
        if(views.isEmpty())return;
        for(var view:List.copyOf(views))if(!view.live())end(view);
    }
    private void end(View view){
        views.remove(view);
        participants.remove(view.owner.getUUID(),view);
        participants.remove(view.reader.getUUID(),view);
        if(view.reader.connection.isAcceptingMessages())view.send(END);
        if(view.lease.shared&&present(view.owner))hint(view.owner,"出示已结束");
    }
}
