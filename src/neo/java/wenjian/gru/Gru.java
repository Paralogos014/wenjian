package wenjian.gru;

import java.util.function.BiConsumer;
import java.util.function.Consumer;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.common.util.FakePlayer;
import net.neoforged.neoforge.event.RegisterCommandsEvent;
import net.neoforged.neoforge.event.entity.player.PlayerEvent;
import net.neoforged.neoforge.event.server.*;
import net.neoforged.neoforge.event.tick.ServerTickEvent;
import net.neoforged.neoforge.network.PacketDistributor;
import net.neoforged.neoforge.network.event.RegisterPayloadHandlersEvent;
import static wenjian.gru.Protocol.*;
import static wenjian.gru.Dispatch.*;

public final class Gru {
    private Gru(){}
    static BiConsumer<Response,Object> receive=(msg,origin)->{};
    static Consumer<InteractionHand> onUse=hand->{};
    public static void use(InteractionHand hand){onUse.accept(hand);}

    record Up(Request message) implements CustomPacketPayload {
        static final Type<Up> ID=new Type<>(ResourceLocation.fromNamespaceAndPath("wenjian","request_v4"));
        static final StreamCodec<RegistryFriendlyByteBuf,Up> CODEC=StreamCodec.of(
                (b,v)->v.message.write(b),b->new Up(Request.parse(b)));
        @Override public Type<Up> type(){return ID;}
    }
    record Down(Response message) implements CustomPacketPayload {
        // Netty may encode later, after Dispatch has wiped the short-lived page grant.
        Down {
            if(message.op()==HEADER&&message.data().length>0)
                message=new Response(HEADER,message.session(),message.revision(),message.page(),message.length(),
                        message.text(),message.data().clone(),null);
        }
        static final Type<Down> ID=new Type<>(ResourceLocation.fromNamespaceAndPath("wenjian","response_v4"));
        static final StreamCodec<RegistryFriendlyByteBuf,Down> CODEC=StreamCodec.of(
                (b,v)->v.message.write(b),b->new Down(Response.parse(b)));
        @Override public Type<Down> type(){return ID;}
    }
    public static void install(IEventBus bus,String version){
        bus.addListener((RegisterPayloadHandlersEvent event)->{
            var r=event.registrar(version);
            r.playToServer(Up.ID,Up.CODEC,(up,ctx)->{
                if(ctx.player() instanceof ServerPlayer p&&desk!=null&&desk.server==p.server
                        &&p.connection==ctx.listener()&&connected(p))desk.handle(p,up.message);
            });
            r.playToClient(Down.ID,Down.CODEC,(down,ctx)->receive.accept(down.message,ctx.listener()));
        });
        var events=NeoForge.EVENT_BUS;
        events.addListener((ServerStartedEvent e)->desk=new Desk(e.getServer()));
        events.addListener((ServerStoppingEvent e)->{if(desk!=null)desk.stop();desk=null;});
        events.addListener((ServerTickEvent.Post e)->{if(desk!=null)desk.tick();});
        events.addListener((PlayerEvent.PlayerLoggedInEvent e)->{
            if(desk!=null&&e.getEntity() instanceof ServerPlayer p)desk.offer(p,false);
        });
        events.addListener((PlayerEvent.PlayerLoggedOutEvent e)->{
            if(desk!=null&&e.getEntity() instanceof ServerPlayer p)desk.drop(p);
        });
        events.addListener((RegisterCommandsEvent e)->registerCommands(e.getDispatcher()));
    }
    static boolean slow(MinecraftServer server){return server.getAverageTickTimeNanos()>48_000_000L;}
    static boolean canSend(ServerPlayer p){return !(p instanceof FakePlayer)&&p.connection.hasChannel(Down.ID);}
    static void send(ServerPlayer p,Response message){
        if(connected(p))PacketDistributor.sendToPlayer(p,new Down(message));
    }
}
