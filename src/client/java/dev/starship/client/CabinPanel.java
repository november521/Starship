package dev.starship.client;

import dev.starship.cabin.CabinEntity;
import java.util.Locale;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.Tooltip;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;
import net.minecraft.util.Mth;

/** A shortcut to the existing server commands. The panel does not pause or own the simulation. */
final class CabinPanel extends Screen {
    private static final int WIDTH = 260, HEIGHT = 158, LIGHT = 0xff9aeff4, WHITE = 0xffedf7ff;
    private final CabinEntity ship;
    private final int session;
    private boolean pilot;

    CabinPanel(CabinEntity ship) {
        super(text("title"));
        this.ship = ship;
        session = ship.session(Minecraft.getInstance().player);
    }

    private static Component text(String key, Object... args) {
        return Component.translatable("starship.g0.panel." + key, args);
    }

    @Override protected void init() {
        pilot = ship.isPilot(minecraft.player);
        add("orbit", 0, 0, true);
        add("line", 1, 0, true);
        add("stop", 2, 0, true);
        add("course", 0, 1, true);
        add("rig", 1, 1, true);
        add("load", 2, 1, true);
        add("status", 0, 2, false);
        add("leave", 1, 2, false);
        add("resume", 2, 2, false);
    }

    private void add(String action, int col, int row, boolean pilotOnly) {
        var button = new Control((width - WIDTH) / 2 + 11 + 81 * col, (height - HEIGHT) / 2 + 53 + row * 26,
                text(action), ignored -> perform(action));
        button.active = !pilotOnly || pilot;
        button.setTooltip(Tooltip.create(button.active ? text(action + ".hint") : text("pilot_only")));
        addRenderableWidget(button);
    }

    private boolean stillAboard() {
        return CabinClient.active() == ship && ship.session(minecraft.player) == session;
    }

    private void perform(String action) {
        boolean send = !action.equals("resume") && stillAboard();
        onClose();
        if (send) minecraft.player.connection.sendCommand("starship g0 " + action);
    }

    @Override public void tick() {
        if (!stillAboard()) onClose();
        else if (pilot != ship.isPilot(minecraft.player)) rebuildWidgets();
    }

    @Override public boolean isPauseScreen() { return false; }

    @Override public boolean keyPressed(int key, int scanCode, int modifiers) {
        if (CabinClient.PANEL.matches(key, scanCode)) {
            onClose();
            return true;
        }
        return super.keyPressed(key, scanCode, modifiers);
    }

    @Override public void renderBackground(GuiGraphics g, int mx, int my, float partial) {
        if (!stillAboard()) return;
        int x = (width - WIDTH) / 2, y = (height - HEIGHT) / 2;
        g.fill(0, 0, width, height, 0x5005111a);
        g.fill(x, y, x + WIDTH, y + HEIGHT, 0xf20d1b28);
        g.fill(x, y, x + WIDTH, y + 2, LIGHT);
        g.fill(x + 11, y + 44, x + WIDTH - 11, y + 45, 0xff345261);
        g.drawString(font, title, x + 12, y + 12, WHITE, false);
        int heading = Math.floorMod(Mth.floor(ship.heading() + .5f), 360);
        var role = text(pilot ? "pilot" : "crew", String.format(Locale.ROOT, "%03d", heading));
        g.drawString(font, role, x + WIDTH - 12 - font.width(role), y + 12, LIGHT, false);
        var state = ship.motion(minecraft.player);
        var at = state.feet();
        var feet = text("feet", String.format(Locale.ROOT, "%.2f   %.2f   %.2f", at.x(), at.y(), at.z()));
        g.drawString(font, feet, x + 12, y + 29, 0xffb7cdd9, false);
        var pose = Component.translatable("starship.g0.state." + CabinEntity.activity(state));
        g.drawString(font, pose, x + WIDTH - 12 - font.width(pose), y + 29, WHITE, false);
        g.drawCenteredString(font, text("footer", CabinClient.PANEL.getTranslatedKeyMessage()), width / 2, y + 139, 0xffb7cdd9);
    }

    /** Keep vanilla keyboard focus, tooltip, activation and narration. */
    private static final class Control extends Button {
        Control(int x, int y, Component title, OnPress action) {
            super(x, y, 76, 21, title, action, DEFAULT_NARRATION);
        }

        @Override protected void renderWidget(GuiGraphics g, int mx, int my, float partial) {
            int x = getX(), y = getY();
            boolean focused = active && isHoveredOrFocused();
            g.fill(x, y, x + getWidth(), y + getHeight(), focused ? LIGHT : active ? 0xff263f51 : 0xff162835);
            renderScrollingString(g, Minecraft.getInstance().font, 4, focused ? 0xff0e2130 : active ? WHITE : 0xff8399a6);
        }
    }
}
