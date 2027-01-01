package wenjian.gru;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.WeakHashMap;
import java.util.function.BiConsumer;
import net.minecraft.ChatFormatting;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.chat.Component;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.Identifier;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.CreativeModeTabs;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.TooltipFlag;
import net.minecraft.world.level.Level;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.neoforge.event.BuildCreativeModeTabContentsEvent;
import net.neoforged.neoforge.network.PacketDistributor;
import net.neoforged.neoforge.network.event.RegisterPayloadHandlersEvent;
import net.neoforged.neoforge.network.registration.NetworkRegistry;
import net.neoforged.neoforge.registries.DeferredItem;
import net.neoforged.neoforge.registries.DeferredRegister;

/** The item grants access to the holder's own journal. No entries ever go onto its stack. */
public final class FieldNotebook {
    private static final String KEY = "wenjian:field_notebook";
    private static final DeferredRegister.Items ITEMS = DeferredRegister.createItems("wenjian");
    private static final DeferredItem<Book> BOOK = ITEMS.registerItem("field_notebook", Book::new);
    private static final Map<ServerPlayer, Long> LAST_OPEN = new WeakHashMap<>();
    private static BiConsumer<Pages, Object> screen = (pages, origin) -> {};

    private FieldNotebook() {}

    public static void install(IEventBus bus, String protocol) {
        ITEMS.register(bus);
        bus.addListener((BuildCreativeModeTabContentsEvent event) -> {
            if (event.getTabKey() == CreativeModeTabs.TOOLS_AND_UTILITIES) event.accept(BOOK.get());
        });
        bus.addListener((RegisterPayloadHandlersEvent event) -> event.registrar(protocol)
                .playToClient(Pages.ID, Pages.CODEC, (pages, ctx) ->
                        ctx.enqueueWork(() -> screen.accept(pages, ctx.listener()))));
    }

    public static void client(BiConsumer<Pages, Object> display) { screen = display; }

    public static boolean holding(Player player) { return player.isHolding(BOOK.get()); }

    private static CompoundTag journal(ServerPlayer player) {
        return player.getPersistentData().getCompoundOrEmpty(Player.PERSISTED_NBT_TAG).getCompoundOrEmpty(KEY);
    }

    private static void save(ServerPlayer player, CompoundTag journal) {
        var data = player.getPersistentData();
        var kept = data.getCompoundOrEmpty(Player.PERSISTED_NBT_TAG);
        kept.put(KEY, journal);
        data.put(Player.PERSISTED_NBT_TAG, kept);
    }

    public static boolean recording(ServerPlayer player) {
        if (player == null || !player.level().getServer().isSameThread() || !player.isAlive() || player.isSpectator()
                || journal(player).getBooleanOr("Paused", false)) return false;
        if (player.getOffhandItem().is(BOOK.get())) return true;
        for (ItemStack stack : player.getInventory().getNonEquipmentItems()) if (stack.is(BOOK.get())) return true;
        return false;
    }

    public static int size(ServerPlayer player) { return FieldNotes.read(journal(player)).size(); }

    /** Server-side integrations submit their own observed facts only. There is no write payload. */
    public static boolean record(ServerPlayer player, String kind, String title, String body) {
        if (!recording(player)) return false;
        FieldNotes.Note note = FieldNotes.Note.of(kind, title, body);
        CompoundTag journal = journal(player);
        if (!FieldNotes.add(journal, note)) return false;
        save(player, journal);
        FieldObservations.added(player, note);
        return true;
    }

    public record Page(String title, String body) {
        public Page {
            if (!FieldNotes.text(title, 40) || !FieldNotes.text(body, 140))
                throw new IllegalArgumentException("Invalid notebook entry");
        }
        @Override public String toString() { return "Page[private]"; }
    }

    public record Pages(boolean automatic, List<Page> pages) implements CustomPacketPayload {
        public Pages {
            if (pages.size() > FieldNotes.LIMIT) throw new IllegalArgumentException("Too many notebook entries");
            pages = List.copyOf(pages);
        }
        static final Type<Pages> ID = new Type<>(Identifier.parse("wenjian:field_notebook"));
        static final StreamCodec<RegistryFriendlyByteBuf, Pages> CODEC = StreamCodec.of((buf, msg) -> {
            buf.writeBoolean(msg.automatic);
            buf.writeByte(msg.pages.size());
            for (Page page : msg.pages) {
                buf.writeUtf(page.title, 40);
                buf.writeUtf(page.body, 140);
            }
        }, buf -> {
            boolean automatic = buf.readBoolean();
            int count = buf.readUnsignedByte();
            if (count > FieldNotes.LIMIT) throw new IllegalArgumentException("Too many notebook entries");
            List<Page> pages = new ArrayList<>(count);
            for (int i = 0; i < count; i++) pages.add(new Page(buf.readUtf(40), buf.readUtf(140)));
            return new Pages(automatic, pages);
        });
        @Override public Type<Pages> type() { return ID; }
        @Override public String toString() { return "Pages[private]"; }
    }

    private static void open(ServerPlayer player, CompoundTag journal) {
        if (player.connection == null || !NetworkRegistry.hasChannel(player.connection, Pages.ID.id())) return;
        long now = player.level().getGameTime();
        Long previous = LAST_OPEN.get(player);
        if (previous != null && now >= previous && now - previous < 10) return;
        LAST_OPEN.put(player, now);
        var notes = FieldNotes.read(journal);
        var pages = notes.stream().map(n -> new Page(n.title(), n.body())).toList();
        PacketDistributor.sendToPlayer(player, new Pages(!journal.getBooleanOr("Paused", false), pages));
        FieldObservations.replay(player, notes);
    }

    private static final class Book extends Item {
        Book(Properties properties) { super(properties.stacksTo(1)); }

        @Override
        public InteractionResult use(Level level, Player player, InteractionHand hand) {
            ItemStack held = player.getItemInHand(hand);
            if (!held.is(this) || player.isSpectator() || !player.isAlive()) return InteractionResult.FAIL;
            if (player instanceof ServerPlayer owner) {
                var data = journal(owner);
                if (owner.isShiftKeyDown()) {
                    boolean pause = !data.getBooleanOr("Paused", false);
                    data.putBoolean("Paused", pause);
                    save(owner, data);
                    owner.sendSystemMessage(Component.translatable(
                            pause ? "wenjian.field.paused" : "wenjian.field.active"), true);
                    owner.getCooldowns().addCooldown(held, 10);
                } else open(owner, data);
            }
            return level.isClientSide() ? InteractionResult.SUCCESS : InteractionResult.SUCCESS_SERVER;
        }

        @Override
        public void appendHoverText(ItemStack stack, TooltipContext type, net.minecraft.world.item.component.TooltipDisplay display, java.util.function.Consumer<Component> lines, TooltipFlag flag) {
            lines.accept(Component.translatable("wenjian.field.hint").withStyle(ChatFormatting.GRAY));
            lines.accept(Component.translatable("wenjian.field.controls").withStyle(ChatFormatting.GRAY));
        }
    }
}
