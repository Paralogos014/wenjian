package wenjian.gru;

import net.minecraft.core.UUIDUtil;
import java.util.Map;
import java.util.UUID;
import java.util.WeakHashMap;
import net.minecraft.ChatFormatting;
import net.minecraft.core.component.DataComponents;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.entity.projectile.ProjectileUtil;
import net.minecraft.world.item.CreativeModeTabs;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.TooltipFlag;
import net.minecraft.world.item.component.CustomData;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.HitResult;
import net.neoforged.bus.api.EventPriority;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.event.BuildCreativeModeTabContentsEvent;
import net.neoforged.neoforge.event.entity.player.PlayerEvent;
import net.neoforged.neoforge.event.entity.player.PlayerInteractEvent;
import net.neoforged.neoforge.registries.DeferredItem;
import net.neoforged.neoforge.registries.DeferredRegister;

/** A signature authenticates the speaker, never the allegation. No free text or client-supplied identities. */
public final class Statements {
    public record Statement(UUID id, UUID author, UUID subject, boolean livestock, long issuedAt) {}

    private static final String KEY = "WenjianStatement";
    private static final DeferredRegister.Items ITEMS = DeferredRegister.createItems("wenjian");
    private static final DeferredItem<Sheet> SHEET = ITEMS.registerItem("statement", Sheet::new);
    private static final Map<ServerPlayer, Draft> DRAFTS = new WeakHashMap<>();

    private record Draft(ItemStack sheet, boolean livestock, UUID subject, String name, long start) {}

    private Statements() {}

    public static void install(IEventBus bus) {
        ITEMS.register(bus);
        bus.addListener((BuildCreativeModeTabContentsEvent event) -> {
            if (event.getTabKey() == CreativeModeTabs.TOOLS_AND_UTILITIES) event.accept(SHEET.get());
        });
        var game = NeoForge.EVENT_BUS;
        game.addListener((net.neoforged.neoforge.event.server.ServerStartedEvent e) ->
                wenjian.LegacyStore.importIfMissing(e.getServer(), StatementLedger.TYPE, "Issued", 4L << 20));
        game.addListener(EventPriority.LOWEST, false, PlayerInteractEvent.EntityInteract.class, Statements::point);
        game.addListener((PlayerEvent.PlayerLoggedOutEvent e) -> DRAFTS.remove(e.getEntity()));
        game.addListener((PlayerEvent.PlayerChangedDimensionEvent e) -> DRAFTS.remove(e.getEntity()));
    }

    private static long now(ServerPlayer p) { return p.level().getServer().overworld().getGameTime(); }

    private static Draft draft(ServerPlayer p, ItemStack sheet) {
        Draft draft = DRAFTS.get(p);
        long at = now(p);
        if (draft != null && draft.sheet == sheet && at >= draft.start && at - draft.start < 1200) return draft;
        return new Draft(sheet, false, null, "", at);
    }

    private static boolean valid(ItemStack sheet) {
        if (sheet == null || !sheet.is(SHEET.get()) || sheet.getCount() != 1) return false;
        for (var change : sheet.getComponentsPatch().entrySet()) {
            var type = change.getKey();
            if (change.getValue().isEmpty() || (type != DataComponents.CUSTOM_DATA
                    && type != DataComponents.CUSTOM_NAME && type != DataComponents.REPAIR_COST)) return false;
        }
        return true;
    }

    private static StatementLedger.Entry check(ServerPlayer p, ItemStack item) {
        if (p == null || !p.level().getServer().isSameThread() || !p.isAlive() || p.isSpectator()
                || (p.getMainHandItem() != item && p.getOffhandItem() != item) || !valid(item)) return null;
        CustomData data = item.get(DataComponents.CUSTOM_DATA);
        if (data == null || !data.contains(KEY)) return null;
        var tag = data.copyTag();
        if (tag.size() != 1) return null;
        UUID handle = tag.read(KEY, UUIDUtil.CODEC).orElse(null);
        return handle == null ? null : StatementLedger.get(p.level().getServer()).find(handle, now(p));
    }

    /** Only the actual in-hand copy is readable. Multiple physical copies resolve to one public ID. */
    public static Statement read(ServerPlayer presenter, ItemStack item) {
        var entry = check(presenter, item);
        return entry == null ? null : entry.statement();
    }

    private static void point(PlayerInteractEvent.EntityInteract event) {
        Player user = event.getEntity();
        ItemStack sheet = user.getItemInHand(event.getHand());
        if (!user.isShiftKeyDown() || !user.isAlive() || user.isSpectator() || !valid(sheet)
                || sheet.has(DataComponents.CUSTOM_DATA) || !(event.getTarget() instanceof Player target)) return;
        event.setCanceled(true);
        event.setCancellationResult(user.level().isClientSide() ? InteractionResult.SUCCESS : InteractionResult.SUCCESS_SERVER);
        if (!(user instanceof ServerPlayer actor)) return;
        if (!(target instanceof ServerPlayer other) || actor.getUUID().equals(other.getUUID())
                || !other.isAlive() || other.level() != actor.level() || other.isSpectator()
                || other.isInvisibleTo(actor) || actor.distanceToSqr(other) > 16
                || !actor.isWithinEntityInteractionRange(other, 0) || !actor.hasLineOfSight(other)
                || aimedAt(actor) != other) {
            actor.sendSystemMessage(Component.translatable("wenjian.statement.near"), true);
            return;
        }
        var next = new Draft(sheet, draft(actor, sheet).livestock, other.getUUID(),
                other.getGameProfile().name(), now(actor));
        preview(actor, next);
    }

    private static net.minecraft.world.entity.Entity aimedAt(ServerPlayer actor) {
        double range = Math.min(4, actor.entityInteractionRange());
        var start = actor.getEyePosition();
        var ray = actor.getViewVector(1).scale(range);
        var hit = ProjectileUtil.getEntityHitResult(actor, start, start.add(ray),
                actor.getBoundingBox().expandTowards(ray).inflate(1),
                e -> e.isPickable() && !e.isSpectator() && !e.isInvisibleTo(actor), range * range);
        return hit == null ? null : hit.getEntity();
    }

    private static Component claim(boolean livestock) {
        return Component.translatable(livestock ? "wenjian.statement.livestock" : "wenjian.statement.villager");
    }

    private static void preview(ServerPlayer actor, Draft draft) {
        DRAFTS.put(actor, draft);
        if (draft.subject == null) {
            actor.sendSystemMessage(Component.translatable("wenjian.statement.choose", claim(draft.livestock)), true);
        } else {
            actor.sendSystemMessage(Component.translatable("wenjian.statement.preview",
                    StatementLedger.label(draft.name, draft.subject), claim(draft.livestock)));
        }
    }

    private static void sign(ServerPlayer actor, Draft draft) {
        if (draft.subject == null) {
            actor.sendSystemMessage(Component.translatable("wenjian.statement.choose", claim(draft.livestock)), true);
            return;
        }
        if (aimedAt(actor) != null || actor.pick(Math.min(5, actor.blockInteractionRange()), 1, false).getType()
                != HitResult.Type.MISS) {
            actor.sendSystemMessage(Component.translatable("wenjian.statement.air"), true);
            return;
        }
        var result = StatementLedger.get(actor.level().getServer()).sign(actor.getUUID(), actor.getGameProfile().name(),
                draft.subject, draft.name, draft.livestock, now(actor));
        if (result.entry() == null) {
            actor.sendSystemMessage(Component.translatable(result.refusal()), true);
            return;
        }
        var tag = new CompoundTag();
        tag.store(KEY, UUIDUtil.CODEC, result.entry().handle());
        draft.sheet.set(DataComponents.CUSTOM_DATA, CustomData.of(tag));
        DRAFTS.remove(actor);
        describe(actor, result.entry());
    }

    private static void describe(ServerPlayer reader, StatementLedger.Entry entry) {
        var signed = entry.statement();
        long remaining = StatementLedger.LIFETIME - (now(reader) - signed.issuedAt());
        reader.sendSystemMessage(Component.translatable("wenjian.statement.read",
                StatementLedger.label(entry.authorName(), signed.author()),
                StatementLedger.label(entry.subjectName(), signed.subject()),
                claim(signed.livestock()), (remaining + 19) / 20));
    }

    private static final class Sheet extends Item {
        Sheet(Properties properties) { super(properties.stacksTo(1)); }

        @Override public InteractionResult use(Level level, Player player, InteractionHand hand) {
            ItemStack item = player.getItemInHand(hand);
            if (player.isSpectator() || !player.isAlive() || !valid(item)) return InteractionResult.FAIL;
            if (player instanceof ServerPlayer actor) {
                if (item.has(DataComponents.CUSTOM_DATA)) {
                    var entry = check(actor, item);
                    if (entry == null) actor.sendSystemMessage(Component.translatable("wenjian.statement.invalid"), true);
                    else describe(actor, entry);
                } else {
                    var draft = draft(actor, item);
                    if (actor.isShiftKeyDown()) sign(actor, draft);
                    else preview(actor, new Draft(item, !draft.livestock, draft.subject, draft.name, draft.start));
                }
            }
            return level.isClientSide() ? InteractionResult.SUCCESS : InteractionResult.SUCCESS_SERVER;
        }

        @Override public void appendHoverText(ItemStack item, TooltipContext type, net.minecraft.world.item.component.TooltipDisplay display, java.util.function.Consumer<Component> lines, TooltipFlag flag) {
            if (item.has(DataComponents.CUSTOM_DATA)) {
                lines.accept(Component.translatable("wenjian.statement.verify").withStyle(ChatFormatting.GOLD));
            } else {
                lines.accept(Component.translatable("wenjian.statement.mode").withStyle(ChatFormatting.DARK_GREEN));
                lines.accept(Component.translatable("wenjian.statement.point").withStyle(ChatFormatting.GRAY));
                lines.accept(Component.translatable("wenjian.statement.sign").withStyle(ChatFormatting.GRAY));
            }
        }
    }
}
