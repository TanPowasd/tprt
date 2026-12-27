package org.mylove.tprt.client;

import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.FormattedText;
import org.junit.jupiter.api.Test;
import org.mylove.tprt.client.TprtDestinyHud.Category;
import org.mylove.tprt.client.TprtDestinyHud.StatusEntry;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

import static org.junit.jupiter.api.Assertions.*;

/** Run the compiled overlay with Minecraft UI types. Intercept draw calls before they need an OpenGL context. */
class HudDrawingTest {
    private static final int ACCENT = 0xff113355;
    private static final int FLASH = 0x6e113355;

    private static final class Metrics extends Font {
        int scale = 4;
        Metrics() { super(ignored -> null, false); }
        @Override public int width(String s) { return scale * s.length(); }
        @Override public int width(FormattedText s) { return width(s.getString()); }
    }

    private record Label(String text, int x, int y, int color) {}

    private static final class Surface extends GuiGraphics {
        final List<Integer> colors = new ArrayList<>();
        final List<Label> labels = new ArrayList<>();
        Surface() { super(null, null); }
        @Override public void fill(int x1, int y1, int x2, int y2, int color) { colors.add(color); }
        @Override public int drawString(Font font, Component title, int x, int y, int color, boolean shadow) {
            return drawString(font, title.getString(), x, y, color, shadow);
        }
        @Override public int drawString(Font font, String title, int x, int y, int color, boolean shadow) {
            labels.add(new Label(title, x, y, color));
            return x + font.width(title);
        }
        void reset() { colors.clear(); labels.clear(); }
    }

    private static StatusEntry row(int id, int seconds) {
        return new StatusEntry("row-" + id, Category.BUFF, Component.literal("buff " + id), null, seconds, .5f, ACCENT);
    }

    @Test void hiddenRowsKeepTheirOriginalFlashTimeAndReactivationResetsIt() {
        var draw = new DestinyHudRenderer();
        var g = new Surface();
        var font = new Metrics();
        var rows = new ArrayList<StatusEntry>();
        for (int n = 0; n < 10; n++) rows.add(row(n, 0));
        draw.renderLeftStatusFeed(g, font, rows, 100, 240);
        assertEquals(8, g.labels.size());
        assertEquals(8, g.colors.stream().filter(c -> c == FLASH).count());
        g.reset();
        rows.subList(0, 2).clear();
        draw.renderLeftStatusFeed(g, font, rows, 108, 240);
        assertEquals("buff 9", g.labels.get(7).text);
        assertFalse(g.colors.contains(FLASH));
        g.reset();
        draw.clear();
        draw.renderLeftStatusFeed(g, font, rows, 109, 240);
        assertEquals(8, g.colors.stream().filter(c -> c == FLASH).count());
    }

    @Test void widthsRemainLiveAndTimersKeepFormattingAndUrgency() {
        var draw = new DestinyHudRenderer();
        var font = new Metrics();
        var g = new Surface();
        var rows = List.of(row(3, 3));
        for (int i : new int[]{4, 6}) {
            font.scale = i;
            g.reset();
            draw.renderLeftStatusFeed(g, font, rows, 24, 360);
            String label = String.format(Locale.getDefault(Locale.Category.FORMAT), "%d:%02d", 0, 3);
            assertEquals(new Label(label, 10 + 118 - label.length() * i - 4, 187, 0xffff4d6d), g.labels.get(1));
        }
        g.reset();
        draw.renderLeftStatusFeed(g, font, rows, 28, 360);
        assertEquals(0xffffb3c1, g.labels.get(1).color);
        g.reset();
        draw.renderLeftStatusFeed(g, font, List.of(row(3, 60)), 29, 360);
        assertEquals(String.format("%d:%02d", 1, 0), g.labels.get(1).text);
    }

    @Test void aCachedTimerReformatsWhenTheNumberLocaleChanges() {
        var prev = Locale.getDefault(Locale.Category.FORMAT);
        var draw = new DestinyHudRenderer();
        var font = new Metrics();
        var g = new Surface();
        var rows = List.of(row(5, 62));
        try {
            for (Locale locale : List.of(Locale.US, Locale.forLanguageTag("ar-EG"), Locale.US)) {
                Locale.setDefault(Locale.Category.FORMAT, locale);
                g.reset();
                draw.renderLeftStatusFeed(g, font, rows, 100, 240);
                assertEquals(String.format(locale, "%d:%02d", 1, 2), g.labels.get(1).text);
            }
        } finally {
            Locale.setDefault(Locale.Category.FORMAT, prev);
        }
    }
}
