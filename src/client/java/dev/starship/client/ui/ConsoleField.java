package dev.starship.client.ui;

import static dev.starship.client.ui.Console.*;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.network.chat.Component;

/** Keep the entire well clickable, including its padding. Text and mouse share the same inset. */
public final class ConsoleField extends EditBox {
    private static final int PAD = 5;

    public ConsoleField(Font font, Rect r, Component label) {
        super(font, r.x(), r.y(), r.w(), r.h(), label);
        setBordered(false);
        setTextShadow(false);
        setTextColor(WHITE);
        setHint(label.copy().withColor(DIM & 0xffffff));
    }

    @Override public int getInnerWidth() { return getWidth() - PAD * 2; }

    @Override public void onClick(double mouseX, double mouseY) {
        super.onClick(Math.max(getX(), mouseX - PAD), mouseY);
    }

    @Override public void renderWidget(GuiGraphics g, int mx, int my, float partial) {
        var r = new Rect(getX(), getY(), getWidth(), getHeight());
        var ui = new Console(g, Minecraft.getInstance().font);
        ui.round(r, 6, isFocused() ? CYAN : isHovered() ? MUTED : 0x9653b8e0);
        ui.round(r.inset(1,1), 5, 0xf201274e, 0xee033c68);
        if (isFocused()) ui.round(r.inset(6,0).row(r.h()-2, 1),1,CYAN);
        ui.flush();
        g.pose().pushPose();
        g.pose().translate(PAD, (r.h() - 8) / 2, 0);
        super.renderWidget(g, mx, my, partial);
        g.pose().popPose();
    }
}
