package dev.starship.client.ui;

import static dev.starship.client.ui.Console.*;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.Tooltip;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.MutableComponent;

/** Retain vanilla focus navigation, narration, tooltips, key activation and clicks. */
public final class ConsoleButton extends Button {
    public enum Kind { REGULAR, SPEED, PRIMARY, JUMP, DANGER, TOGGLE, PAGE, ICON, CLOSE }
    private final String id;
    private final Kind kind;
    private boolean selected;
    private Glyph mark;

    public ConsoleButton(String id, Rect area, Component label, Kind kind, OnPress press) {
        super(area.x(), area.y(), area.w(), area.h(), label, press, DEFAULT_NARRATION);
        this.id = id;
        this.kind = kind;
    }

    public ConsoleButton icon(Glyph glyph) { mark = glyph; return this; }
    public String id() { return id; }
    public void select(boolean value) { selected = value; }
    public void hint(Component message) { setTooltip(Tooltip.create(message)); }

    @Override protected MutableComponent createNarrationMessage() {
        var message = super.createNarrationMessage();
        return selected ? message.append("  ").append(Component.translatable("starship.ui.selected")) : message;
    }

    @Override protected void renderWidget(GuiGraphics g, int mouseX, int mouseY, float partial) {
        var ui = new Console(g, Minecraft.getInstance().font);
        var r = new Rect(getX(), getY(), getWidth(), getHeight());
        boolean hot = active && (isHovered() || isFocused() && Minecraft.getInstance().getLastInputType().isKeyboard());
        if (kind == Kind.PAGE) {
            page(ui, r, hot);
            return;
        }
        if (kind == Kind.CLOSE) {
            ui.disc(r.cx(), r.cy(), 9, hot ? WHITE : 0xa675c4e7);
            ui.disc(r.cx(), r.cy(), 8, hot ? 0xff137db1 : 0xcc074876);
            ui.icon(Glyph.CLOSE, r.cx(), r.cy(), 12, WHITE);
            ui.flush();
            return;
        }
        boolean emphasis = kind == Kind.PRIMARY || kind == Kind.JUMP;
        boolean lit = active && (kind == Kind.PRIMARY || kind == Kind.SPEED && selected);
        boolean toggle = kind == Kind.TOGGLE;
        boolean critical = kind == Kind.DANGER;
        float radius = emphasis || critical || toggle ? 11 : kind == Kind.SPEED ? 9 : 7;
        int accent = critical ? AMBER : kind == Kind.JUMP ? VIOLET : CYAN;
        int edge = !active ? 0x355dbbdb : hot || lit ? WHITE : critical ? 0xb2ffb960
                : kind == Kind.JUMP ? 0xcfa4cfff : kind == Kind.SPEED ? 0x618fdcff : 0x706dcbff;
        int face = !active ? 0xc0144062 : lit ? 0xff8ffff4 : kind == Kind.JUMP ? 0xf55579d7
                : critical ? 0xe3374663 : toggle && selected ? 0xeb087791 : 0xde125e99;
        int shadow = !active ? 0xbe0a3559 : lit ? 0xff41dafa : kind == Kind.JUMP ? 0xff344aa6
                : critical ? 0xf42e334d : toggle && selected ? 0xe5095478 : 0xdb083e71;
        if (hot || lit) ui.glow(r.cx(), r.cy(), r.w()*1.45f, r.h()*2, Glow.BUTTON);
        ui.round(r, radius, edge);
        ui.round(r.inset(1, 1), radius - 1, face, shadow);
        if (hot) ui.round(r.inset(1, 1), radius - 1, 0x40ffffff);
        if (hot && isFocused()) ui.round(r.row(r.h()-3,2).inset(6,0),1,lit?INK:WHITE);
        int ink = !active ? DIM : lit ? INK : critical ? 0xffffcd83 : WHITE;
        var label = r.inset(3,0);
        if (kind == Kind.ICON) {
            ui.icon(mark, r.cx(), r.cy(), 13, ink);
            ui.flush();
            return;
        }
        if (kind == Kind.SPEED) {
            ui.digits(getMessage().getString(), label, ink, 7.7f, .5f);
            ui.flush();
            return;
        }
        if (toggle) {
            var track = new Rect(r.x()+5, r.cy()-4, 15, 8);
            ui.round(track,4, selected ? 0xff55f1dc : 0xff072d54);
            ui.disc(track.x() + (selected ? 11 : 4), track.cy(), 3, selected ? INK : MUTED);
            label = label.after(19);
        } else if (mark != null) {
            int size = Math.min(14, r.h()-6);
            int clearance = label.w() - size - 3;
            if (clearance >= ui.font.width(getMessage())*.83f) {
                int lead = Math.max(1, (clearance - ui.font.width(getMessage()))/2);
                ui.icon(mark, label.x()+lead+size*.5f, label.cy(), size, ink);
                label = label.after(lead + size + 3);
                ui.left(getMessage(), label, ink);
                return;
            }
        }
        ui.center(getMessage(), label, ink);
    }

    private void page(Console ui, Rect r, boolean hot) {
        int x = r.cx(), y = r.cy()-5;
        float radius = Math.min(13, Math.min(r.w()*.36f, (r.h()-16)*.5f));
        if (selected || hot) ui.glow(x,y,r.w()*1.7f,r.w()*1.55f,selected ? Glow.ACTIVE : Glow.BACKDROP);
        int outer = selected ? 0xffeeffff : hot ? CYAN : active ? 0xc555c3ec : 0x676fabcb;
        ui.disc(x, y, radius, outer);
        ui.disc(x, y, radius-(selected?1.45f:.85f), selected ? 0xff76f3ff : hot ? 0xf41480bb : 0xf407477a);
        ui.icon(mark, x, y, radius*1.26f, selected ? INK : active ? WHITE : DIM);
        if (selected) ui.disc(x+radius*.79f, y-radius*.76f, 2.15f, AMBER);
        ui.center(getMessage(), r.row(r.h()/2+8, 12).inset(1,0), selected ? WHITE : active ? MUTED : DIM);
    }
}
