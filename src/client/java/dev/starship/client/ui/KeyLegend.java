package dev.starship.client.ui;

import static dev.starship.client.ui.Console.*;

import com.mojang.blaze3d.platform.InputConstants;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.gui.Font;
import net.minecraft.locale.Language;
import net.minecraft.network.chat.Component;
import net.neoforged.neoforge.client.settings.KeyModifier;

/** Keep key names paired with their actions. Reflow only when the font, bindings or available width change. */
public final class KeyLegend {
    public static final class Binding {
        private final KeyMapping mapping;
        private final Component label;
        private InputConstants.Key key;
        private KeyModifier modifier;
        private Component cap;
        private int capWidth, textWidth;

        public Binding(KeyMapping mapping, Component label) {
            this.mapping = mapping;
            this.label = label;
        }

        private boolean changed() {
            return key != mapping.getKey() || modifier != mapping.getKeyModifier();
        }

        private int measure(Font font) {
            key = mapping.getKey();
            modifier = mapping.getKeyModifier();
            cap = mapping.getTranslatedKeyMessage();
            capWidth = font.width(cap) + 5;
            textWidth = font.width(label);
            return capWidth + textWidth + 3;
        }
    }

    private record Row(int start, int end, int content, Component condensed) {}

    private final Binding[] items;
    private Font font;
    private Language language;
    private int available, stripWidth;
    private Row first, second;

    public KeyLegend(Binding... items) { this.items = items; }

    private boolean changed(Font current, int space) {
        if (font != current || language != Language.getInstance() || space != available) return true;
        for (var item : items) if (item.changed()) return true;
        return false;
    }

    /** Balance by measured pixel width, keep order and never break inside a key/action pair. */
    static int wrapAfter(int[] widths, int space) {
        int total = 0;
        for (int width : widths) total += width + 5;
        if (total + 5 <= space || widths.length < 2) return widths.length;
        int best = 1, peak = total, left = 0;
        for (int i = 1; i < widths.length; i++) {
            left += widths[i - 1] + 5;
            int widest = Math.max(left, total - left);
            if (widest < peak) {
                peak = widest;
                best = i;
            }
        }
        return best;
    }

    private void layout(Font current, int minimum, int space) {
        font = current;
        language = Language.getInstance();
        available = space;
        int[] widths = new int[items.length];
        for (int i = 0; i < items.length; i++) widths[i] = items[i].measure(font);
        int split = wrapAfter(widths, space);
        stripWidth = minimum;
        first = row(widths, 0, split);
        second = split == items.length ? null : row(widths, split, items.length);
    }

    private Row row(int[] widths, int start, int end) {
        int content = 0;
        for (int i = start; i < end; i++) content += widths[i];
        int desired = content + (end - start + 1) * 5;
        stripWidth = Math.min(available, Math.max(stripWidth, desired));
        if (desired <= available) return new Row(start, end, content, null);
        // A resource pack or modifier combination can be wider than even a whole row.
        var fallback = Component.empty();
        for (int i = start; i < end; i++) {
            if (i != start) fallback.append("  ");
            fallback.append(items[i].cap.copy().withColor(CYAN & 0xffffff)).append(" ").append(items[i].label);
        }
        return new Row(start, end, content, fallback);
    }

    public void draw(Console ui, Rect bar, int width) {
        int space = Math.min(width - 12, bar.w() + 64);
        if (changed(ui.font, space)) layout(ui.font, bar.w() - 18, space);
        int y = bar.bottom() + 2;
        var strip = new Rect(bar.cx() - stripWidth / 2, y, stripWidth, second == null ? 17 : 34);
        ui.round(strip, 8, 0xe1073356, 0xdd031e3b);
        drawRow(ui, strip.row(0, 17), first);
        if (second != null) drawRow(ui, strip.row(17, 17), second);
    }

    private void drawRow(Console ui, Rect area, Row row) {
        if (row.condensed != null) {
            ui.center(row.condensed, area.inset(7, 0), WHITE);
            return;
        }
        int gaps = row.end - row.start + 1;
        // Batch the key backgrounds before drawing any text.
        for (int pass = 0; pass < 2; pass++) {
            int start = area.x();
            for (int i = row.start; i < row.end; i++) {
                var item = items[i];
                int x = start + (area.w() - row.content) * (i - row.start + 1) / gaps;
                if (pass == 0) ui.round(new Rect(x, area.y()+2, item.capWidth, 13), 4, 0xc4106587);
                else {
                    ui.center(item.cap, new Rect(x, area.y(), item.capWidth, 17), CYAN);
                    ui.left(item.label, new Rect(x + item.capWidth + 3, area.y(), item.textWidth, 17), WHITE);
                }
                start += item.capWidth + 3 + item.textWidth;
            }
        }
    }
}
