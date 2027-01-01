package wenjian.client;

import java.util.ArrayList;
import java.util.List;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.screens.inventory.BookViewScreen;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.Style;
import wenjian.gru.FieldNotebook;

/** Plain read-only pages in the vanilla reader. This never constructs a shareable written-book stack. */
public final class FieldPages {
    private FieldPages() {}

    public static void open(FieldNotebook.Pages snapshot, Object origin) {
        Minecraft client = Minecraft.getInstance();
        if (client.getConnection() != origin || client.player == null || !FieldNotebook.holding(client.player)) return;
        List<Component> pages = new ArrayList<>();
        int total = snapshot.pages().size();
        String status = snapshot.automatic() ? "wenjian.field.mode_on" : "wenjian.field.mode_off";
        if (total == 0) {
            append(client.font, pages, Component.translatable(status), Component.translatable(
                    "item.wenjian.field_notebook").getString(), Component.translatable("wenjian.field.empty").getString());
        }
        for (int i = 0; i < total; i++) {
            var entry = snapshot.pages().get(i);
            Component heading = Component.translatable(status).append("  " + (i + 1) + "/" + total);
            append(client.font, pages, heading, entry.title(), entry.body());
        }
        client.setScreen(new Reader(new BookViewScreen.BookAccess(List.copyOf(pages))));
    }

    /** Separate from vanilla books so optional clients can offer a shortcut without scraping the pages. */
    public static final class Reader extends BookViewScreen {
        private Reader(BookAccess pages) { super(pages); }
    }

    private static void append(Font font, List<Component> pages, Component header, String title, String body) {
        // BookViewScreen shows 14 lines of width 114. Measure real glyphs, including CJK resource packs.
        List<Component> lines = new ArrayList<>();
        for (var line : font.getSplitter().splitLines(header.getString(), 110, Style.EMPTY))
            lines.add(Component.literal(line.getString()).withColor(0x205C45));
        for (var line : font.getSplitter().splitLines(title, 110, Style.EMPTY))
            lines.add(Component.literal(line.getString()).withColor(0x243C77));
        lines.add(Component.empty());
        for (var line : font.getSplitter().splitLines(body, 110, Style.EMPTY))
            lines.add(Component.literal(line.getString()));
        for (int offset = 0; offset < lines.size(); offset += 13) {
            var page = Component.empty();
            for (int i = offset; i < Math.min(lines.size(), offset + 13); i++) {
                if (i > offset) page.append("\n");
                page.append(lines.get(i));
            }
            pages.add(page);
        }
    }
}
