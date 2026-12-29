package wenjian.gru;

import java.util.EnumMap;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.renderer.block.model.ItemOverrides;
import net.minecraft.client.resources.model.*;
import net.minecraft.commands.Commands;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.item.ItemStack;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.neoforge.client.event.*;
import net.neoforged.neoforge.client.model.BakedModelWrapper;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.event.entity.player.ItemTooltipEvent;
import net.neoforged.neoforge.network.PacketDistributor;
import wenjian.gru.DocumentPolicy.Cover;
import static wenjian.gru.Protocol.*;
import static wenjian.gru.ClientTransfers.*;

public final class DeskClient {
    private DeskClient(){}
    static void transmit(Request r){PacketDistributor.sendToServer(new Gru.Up(r));}
    static String profile(Minecraft mc){return String.valueOf(mc.getUser().getProfileId());}
    static void tickField(EditBox field){} // 1.21 no longer ticks EditBox
    static void displayed(Meta meta){wenjian.api.ReadingTitles.displayed(meta.key(),meta.title());}

    public static void install(IEventBus bus){
        bus.addListener((ModelEvent.RegisterAdditional e)->{for(var c:Cover.values())e.register(model(c));});
        bus.addListener(DeskClient::bake);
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
            Minecraft.getInstance().tell(()->{if(live!=null&&live.valid())live.inbox();});
            return 1;
        })));
        events.addListener((ItemTooltipEvent e)->{
            var stack=e.getItemStack();
            var cover=Books.cover(stack);
            if(cover!=null)e.getToolTip().add(Component.literal(cover.title+(Books.blank(stack)?" · 铁砧命名后右键装订":" · 已装订"))
                    .withStyle(net.minecraft.ChatFormatting.GRAY));
        });
    }
    private static ModelResourceLocation model(Cover c){
        return ModelResourceLocation.standalone(ResourceLocation.fromNamespaceAndPath("wenjian","item/"+c.model));
    }
    private static void bake(ModelEvent.ModifyBakingResult event){
        var models=event.getModels();
        var covers=new EnumMap<Cover,BakedModel>(Cover.class);
        for(var c:Cover.values())covers.put(c,models.get(model(c)));
        for(String path:new String[]{"book","written_book"}){
            models.computeIfPresent(ModelResourceLocation.vanilla(path,"inventory"),(key,original)->new BakedModelWrapper<>(original){
                private final ItemOverrides overrides=new ItemOverrides(){
                    @Override public BakedModel resolve(BakedModel model,ItemStack stack,ClientLevel level,LivingEntity entity,int seed){
                        var cover=Books.cover(stack);
                        if(cover!=null&&covers.get(cover)!=null)return covers.get(cover);
                        return original.getOverrides().resolve(original,stack,level,entity,seed);
                    }
                };
                @Override public ItemOverrides getOverrides(){return overrides;}
            });
        }
    }
}
