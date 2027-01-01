package wenjian.gru;

import java.util.EnumMap;
import net.minecraft.client.renderer.item.ItemModel;
import net.minecraft.resources.Identifier;
import wenjian.gru.DocumentPolicy.Cover;
import net.minecraft.client.Minecraft;
import net.minecraft.commands.Commands;
import net.minecraft.network.chat.Component;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.neoforge.client.event.*;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.event.entity.player.ItemTooltipEvent;
import net.neoforged.neoforge.client.network.ClientPacketDistributor;
import static wenjian.gru.Protocol.*;
import static wenjian.gru.ClientTransfers.*;

public final class DeskClient {
    private DeskClient(){}
    static void transmit(Request r){ClientPacketDistributor.sendToServer(new Gru.Up(r));}
    static String profile(Minecraft mc){return String.valueOf(mc.getUser().getProfileId());}
    static void displayed(Meta meta){wenjian.api.ReadingTitles.displayed(meta.key(),meta.title());}

    public static void install(IEventBus bus){
        bus.addListener(DeskClient::covers);
        Gru.onUse=ClientTransfers::use;
        Gru.receive=(msg,origin)->{if(live!=null&&live.handler==origin&&live.valid())live.receive(msg);};
        var events=NeoForge.EVENT_BUS;
        events.addListener((ClientPlayerNetworkEvent.LoggingIn e)->join(Minecraft.getInstance(),e.getPlayer().connection));
        events.addListener((ClientPlayerNetworkEvent.LoggingOut e)->{
            if(live!=null&&(e.getConnection()==null||live.handler.getConnection()==e.getConnection()))leave(live.handler);
        });
        events.addListener((ClientTickEvent.Post e)->tick());
        // Air clicks can be consumed before vanilla emits its use packet, including during miss cooldown.
        // Block and entity interaction still gets vanilla priority.
        events.addListener((InputEvent.InteractionKeyMappingTriggered e)->{
            if(!e.isUseItem()||live==null||!live.valid()||live.mc.player.isSpectator())return;
            var hit=live.mc.hitResult;
            if(hit==null||hit.getType()!=net.minecraft.world.phys.HitResult.Type.MISS)return;
            var item=live.mc.player.getItemInHand(e.getHand());
            if(!wenjian.Wenjian.useBook(item)||wenjian.api.CardViews.accepts(item))return;
            e.setSwingHand(false);
            e.setCanceled(true);
            use(e.getHand());
        });
        events.addListener((RegisterClientCommandsEvent e)->e.getDispatcher().register(Commands.literal("wenjianbox").executes(ctx->{
            Minecraft.getInstance().execute(()->{if(live!=null&&live.valid())live.inbox();});
            return 1;
        })));
        events.addListener((ItemTooltipEvent e)->{
            var stack=e.getItemStack();
            var cover=Books.cover(stack);
            if(cover!=null)e.getToolTip().add(Component.literal(cover.title+(Books.blank(stack)?" · 铁砧命名后右键装订":" · 已装订"))
                    .withStyle(net.minecraft.ChatFormatting.GRAY));
        });
    }

    // Preserve the original book components, including stacks migrated from 1.21.1.
    // Unmarked books keep the model chosen by vanilla or another resource pack.
    private static void covers(ModelEvent.ModifyBakingResult event) {
        var models=event.getBakingResult().itemStackModels();
        var covers=new EnumMap<Cover,ItemModel>(Cover.class);
        for(var cover:Cover.values()){
            var model=models.get(Identifier.fromNamespaceAndPath("wenjian",cover.model));
            if(model!=null)covers.put(cover,model);
        }
        for(var id:java.util.List.of("book","written_book")){
            models.computeIfPresent(Identifier.withDefaultNamespace(id),(name,original)->
                    (output,stack,resolver,display,level,owner,seed)->{
                        var cover=Books.cover(stack);
                        ItemModel selected=cover==null?original:covers.getOrDefault(cover,original);
                        selected.update(output,stack,resolver,display,level,owner,seed);
                    });
        }
    }
}
