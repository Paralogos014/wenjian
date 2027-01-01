package wenjian;

import java.util.function.BiPredicate;
import wenjian.gru.Books;
import wenjian.gru.Gru;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.Registries;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.*;
import net.minecraft.world.item.*;
import net.minecraft.world.level.block.entity.BlockEntityType;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.fml.common.Mod;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.event.BuildCreativeModeTabContentsEvent;
import net.neoforged.neoforge.event.entity.player.PlayerInteractEvent;
import net.neoforged.neoforge.event.entity.player.PlayerEvent;
import net.neoforged.neoforge.event.server.*;
import net.neoforged.neoforge.event.tick.ServerTickEvent;
import net.neoforged.neoforge.registries.DeferredRegister;

@Mod("wenjian")
public final class Wenjian {
    static final DeferredRegister.Items ITEMS=DeferredRegister.createItems("wenjian");
    static final DeferredRegister.Blocks BLOCKS=DeferredRegister.createBlocks("wenjian");
    static final DeferredRegister<BlockEntityType<?>> ENTITIES=DeferredRegister.create(Registries.BLOCK_ENTITY_TYPE,"wenjian");
    static final net.neoforged.neoforge.registries.DeferredItem<Item> BINDER=ITEMS.registerSimpleItem("binder",props->props.stacksTo(1));
    static final net.neoforged.neoforge.registries.DeferredItem<Item> MODERN=ITEMS.registerSimpleItem("modern_book",props->props.stacksTo(1));
    static final net.neoforged.neoforge.registries.DeferredItem<Item> JOURNAL=ITEMS.registerSimpleItem("pocket_journal",props->props.stacksTo(1));
    static final net.neoforged.neoforge.registries.DeferredItem<Item> SCROLL=ITEMS.registerSimpleItem("bamboo_scroll",props->props.stacksTo(1));
    static final java.util.function.Supplier<PlacedBook> PLACED=BLOCKS.registerBlock("placed_book",PlacedBook::new,
            props->props.strength(.3f).noOcclusion().noLootTable().sound(net.minecraft.world.level.block.SoundType.WOOD));
    static final java.util.function.Supplier<BlockEntityType<PlacedBook.Copy>> COPY=ENTITIES.register("placed_book",
            ()->new BlockEntityType<>(PlacedBook.Copy::new,PLACED.get()));

    private static BiPredicate<ServerPlayer,BlockPos> nearby=(player,pos)->player.isWithinBlockInteractionRange(pos,0);
    public static void installLocalReach(BiPredicate<ServerPlayer,BlockPos> reach) { nearby=reach; }
    static boolean near(ServerPlayer p,BlockPos pos) { return p.level().hasChunkAt(pos)&&nearby.test(p,pos); }
    static ReadingDesk desk;
    static CardDesk cards;

    private static final boolean SERVER=Wenjian.class.getResource("dedicated.marker")!=null;
    private static final boolean CLIENT=Wenjian.class.getResource("client.marker")!=null;
    // The existing universal activity build keeps its registries. Side-specific builds opt in together.
    static final boolean LEGACY=(!SERVER&&!CLIENT)||Boolean.getBoolean("wenjian.legacy");
    static final String PROTOCOL=LEGACY?"5-activity":"5";

    public Wenjian(IEventBus bus,net.neoforged.api.distmarker.Dist dist) {
        boolean physicalClient=dist==net.neoforged.api.distmarker.Dist.CLIENT;
        if(SERVER&&physicalClient||CLIENT&&!physicalClient)
            throw new IllegalStateException("文件 0.6.0 安装端错误，请检查 client / server 分包");
        wenjian.gru.FieldNotebook.install(bus,PROTOCOL);
        wenjian.gru.Statements.install(bus);
        Gru.install(bus,PROTOCOL);
        if(LEGACY)registerActivity(bus);
        bus.addListener(Wire::register);
        var events=NeoForge.EVENT_BUS;
        events.addListener((ServerStartedEvent e)->{
            if(LEGACY){
                LegacyStore.importIfMissing(e.getServer(),Archive.TYPE,"books",64L << 20);
                desk=new ReadingDesk(e.getServer());
            }
            cards=new CardDesk();
        });
        events.addListener((ServerStoppingEvent e)->{if(desk!=null)desk.close();desk=null;cards=null;});
        events.addListener((ServerTickEvent.Post e)->{if(desk!=null)desk.tick();if(cards!=null)cards.tick();});
        events.addListener((PlayerEvent.PlayerLoggedOutEvent e)->invalidate(e.getEntity()));
        events.addListener((PlayerEvent.PlayerChangedDimensionEvent e)->invalidate(e.getEntity()));
        events.addListener((PlayerEvent.Clone e)->invalidate(e.getOriginal()));
        events.addListener(Wenjian::offer);
        events.addListener(Wenjian::open);
    }

    private static void registerActivity(IEventBus bus){
        ITEMS.register(bus); BLOCKS.register(bus); ENTITIES.register(bus);
        bus.addListener((BuildCreativeModeTabContentsEvent e)->{
            if(e.getTabKey()==CreativeModeTabs.TOOLS_AND_UTILITIES){
                e.accept(BINDER.get());e.accept(MODERN.get());e.accept(JOURNAL.get());e.accept(SCROLL.get());
            }
        });
        NeoForge.EVENT_BUS.addListener(Wenjian::surface);
    }

    private static void invalidate(net.minecraft.world.entity.player.Player player){
        if(player instanceof ServerPlayer p){
            if(desk!=null)desk.invalidate(p);
            if(cards!=null)cards.invalidate(p);
        }
    }

    static int style(ItemStack item) {
        if(!LEGACY||Books.cover(item)!=null)return -1;
        if(item.is(BINDER.get()))return 0;
        if(item.is(MODERN.get()))return 1;
        if(item.is(Items.BOOK))return 2;
        if(item.is(JOURNAL.get()))return 3;
        if(item.is(SCROLL.get()))return 4;
        return -1;
    }

    private static void offer(PlayerInteractEvent.EntityInteract e) {
        if(!(e.getTarget() instanceof net.minecraft.world.entity.player.Player) || e.getEntity()==e.getTarget()
                || e.getEntity().isSpectator() || !wenjian.api.CardViews.accepts(e.getItemStack()))return;
        if(cards!=null && e.getEntity() instanceof ServerPlayer owner && e.getTarget() instanceof ServerPlayer reader)
            cards.start(owner,reader,e.getHand());
        e.setCanceled(true);
        e.setCancellationResult(e.getLevel().isClientSide() ? InteractionResult.SUCCESS : InteractionResult.SUCCESS_SERVER);
    }

    private static void open(PlayerInteractEvent.RightClickItem e) {
        ItemStack held=e.getItemStack();
        if(e.getEntity().isSpectator())return;
        if(wenjian.api.CardViews.accepts(held)){
            if(cards!=null && e.getEntity() instanceof ServerPlayer owner)cards.start(owner,owner,e.getHand());
            handled(e);
            return;
        }
        if(useBook(held)){
            if(e.getLevel().isClientSide())Gru.use(e.getHand());
            handled(e);
            return;
        }
        if(style(held)<0)return;
        if(held.is(Items.BOOK)&&!held.has(net.minecraft.core.component.DataComponents.CUSTOM_NAME)&&Archive.id(held)==null)return;
        if(e.getEntity() instanceof ServerPlayer player&&desk!=null)desk.open(player,e.getHand(),null,held);
        handled(e);
    }

    public static boolean useBook(ItemStack stack){
        return Books.handles(stack)&&!(LEGACY&&stack.is(Items.BOOK)&&Books.cover(stack)==null
                &&stack.getHoverName().getString().toLowerCase(java.util.Locale.ROOT).endsWith(".txt"));
    }

    private static void surface(PlayerInteractEvent.RightClickBlock e) {
        var world=e.getLevel();
        var pos=e.getPos();
        var user=e.getEntity();
        if(user.isSpectator())return;
        if(world.getBlockState(pos).is(PLACED.get())) {
            if(user instanceof ServerPlayer player&&desk!=null&&near(player,pos)
                    &&world.getBlockEntity(pos) instanceof PlacedBook.Copy copy&&!copy.item.isEmpty()) {
                if(user.isShiftKeyDown()&&e.getItemStack().isEmpty()&&world.mayInteract(user,pos)&&user.mayBuild()) {
                    var breaking=net.neoforged.neoforge.common.CommonHooks.fireBlockBreak(world,
                            player.gameMode.getGameModeForPlayer(),player,pos,world.getBlockState(pos));
                    if(breaking.isCanceled()||copy.isRemoved()||!e.getItemStack().isEmpty()){
                        handled(e);return;
                    }
                    var item=copy.take();
                    if(world.removeBlock(pos,false))user.setItemInHand(e.getHand(),item);
                    else copy.put(item);
                } else desk.open(player,e.getHand(),copy,copy.item);
            }
            handled(e);
            return;
        }
        var stack=e.getItemStack();
        if(useBook(stack))return;
        int kind=style(stack);
        if(kind<0||!user.isShiftKeyDown()||e.getFace()!=net.minecraft.core.Direction.UP)return;
        if(user instanceof ServerPlayer p&&near(p,pos))PlacedBook.place(p,pos.above(),stack,kind);
        handled(e);
    }
    private static void handled(PlayerInteractEvent.RightClickItem event) {
        event.setCanceled(true);
        event.setCancellationResult(event.getLevel().isClientSide() ? InteractionResult.SUCCESS : InteractionResult.SUCCESS_SERVER);
    }
    private static void handled(PlayerInteractEvent.RightClickBlock event) {
        event.setCanceled(true);
        event.setCancellationResult(event.getLevel().isClientSide() ? InteractionResult.SUCCESS : InteractionResult.SUCCESS_SERVER);
    }
}
