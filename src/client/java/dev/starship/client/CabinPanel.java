package dev.starship.client;

import static dev.starship.client.ui.Console.*;
import static dev.starship.client.ui.ConsoleButton.Kind.*;

import dev.starship.cabin.CabinEntity;
import dev.starship.cabin.CabinPlan;
import dev.starship.cabin.NavMode;
import dev.starship.client.ui.Console;
import dev.starship.client.ui.ConsoleButton;
import dev.starship.client.ui.Glyph;
import dev.starship.client.ui.HullPlot;
import dev.starship.client.ui.Rect;
import dev.starship.client.ui.RoutePreview;
import java.util.List;
import java.util.Locale;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.network.chat.Component;

/** A non-pausing view of this crew session. Actions still go through the existing controllers. */
final class CabinPanel extends BridgeScreen {
    private static final List<String> TRIAL = List.of("orbit", "line", "stop", "course", "rig", "load");
    private record Tip(Component cap, Component action) {
        void draw(Console ui, Rect area, int keyWidth) {
            if (cap == null) {
                ui.left(action, area, WHITE);
                return;
            }
            var key = area.left(keyWidth).row(area.h() / 2 - 7, 14);
            ui.round(key, 4, 0xb1197da5, 0xb20b5885);
            ui.center(cap, key.inset(3, 0), 0xffb0faff);
            ui.left(action, area.after(keyWidth + 4), WHITE);
        }
    }

    private record Row(Glyph glyph, Component label, Tip first, Tip second) {
        void draw(Console ui, Rect line) {
            ui.disc(line.x() + 10, line.cy(), 8.5f, 0x90073160);
            ui.icon(glyph, line.x() + 10, line.cy(), 12, CYAN);
            ui.left(label, line.span(23, 29), CYAN);
            var body = line.after(56);
            // Match the key columns across rows, including the one full-width seat action.
            int keyWidth = Math.min(40, (body.w() - 6) * 22 / 100);
            if (second == null) {
                if (first.cap() != null) keyWidth = Math.max(keyWidth, Math.min(54, ui.font.width(first.cap()) + 6));
                first.draw(ui, body, keyWidth);
            } else {
                first.draw(ui, body.column(0, 2, 6), keyWidth);
                second.draw(ui, body.column(1, 2, 6), keyWidth);
            }
        }
    }
    private final NavigationScreen draft;
    private final int session;
    private HullPlot chart;
    private List<Row> guide = List.of();
    private boolean pilot;
    private NavMode mode;

    CabinPanel(CabinEntity ship) { this(ship, null); }

    CabinPanel(CabinEntity ship, NavigationScreen draft) {
        super(ship, switch (ship.plan()) {
            case DAYLIGHT -> Component.translatable("entity.starship.daylight");
            case GUNGNIR -> Component.translatable("entity.starship.gungnir");
            default -> text("title");
        });
        this.draft = draft;
        session = ship.session(Minecraft.getInstance().player);
    }

    private static Component text(String id, Object... args) {
        return Component.translatable("starship.g0.panel." + id, args);
    }

    private static Tip key(String action, Component cap) {
        return new Tip(cap, label("keys." + action));
    }

    private static Tip pair(String action, Component a, Component b) {
        String separator = a.getString().length() == 1 && b.getString().length() == 1 ? " / " : "/";
        return key(action, Component.empty().append(a).append(separator).append(b));
    }

    private static Row row(String id, Component value) {
        return row(id, new Tip(null, value), null);
    }

    private static Row row(String id, Tip first, Tip second) {
        return new Row(switch (id) {
            case "steer", "helm" -> Glyph.STEER;
            case "vertical" -> Glyph.ALTITUDE;
            case "view" -> Glyph.VIEW;
            case "seat" -> Glyph.SEAT;
            case "key" -> Glyph.KEY;
            case "build" -> Glyph.BUILD;
            case "lift" -> Glyph.LIFT;
            default -> Glyph.EXIT;
        }, label(id), first, second);
    }

    private List<Row> instructions() {
        var o = minecraft.options;
        var use = o.keyUse.getTranslatedKeyMessage();
        var jump = o.keyJump.getTranslatedKeyMessage();
        var shift = o.keyShift.getTranslatedKeyMessage();
        if (pilot) return List.of(
                row("steer", pair("thrust", o.keyUp.getTranslatedKeyMessage(), o.keyDown.getTranslatedKeyMessage()),
                        pair("turn", o.keyLeft.getTranslatedKeyMessage(), o.keyRight.getTranslatedKeyMessage())),
                row("vertical", pair("height", jump, ClientEvents.DOWN.getTranslatedKeyMessage()),
                        new Tip(ClientEvents.BRAKE.getTranslatedKeyMessage(), NavClient.text("short.brake"))),
                row("view", key("camera", o.keyTogglePerspective.getTranslatedKeyMessage()),
                        key("look", label("keys.mouse"))),
                row("seat", key("stand", shift), null));
        if (ship.plan() == CabinPlan.DAYLIGHT) return List.of(
                row("helm", GungnirHud.text("daylight.helm", use)),
                row("key", GungnirHud.text("daylight.key")),
                row("build", GungnirHud.text("daylight.build")),
                row("exit", GungnirHud.text("daylight.exit")));
        return List.of(row("helm", GungnirHud.text("bridge", use)), row("lift", key("up", jump), key("down", shift)),
                row("build", GungnirHud.text("build")), row("exit", GungnirHud.text("return")));
    }

    @Override protected void init() {
        pilot = ship.isPilot(minecraft.player);
        mode = ship.navigation();
        shell(null, pilot && !mode.jump());
        var actions = layout.actions();
        if (ship.plan().starship()) {
            guide = instructions();
            if (layout.wide()) chart = new HullPlot(layout.plot(), ship.plan());
            add(mode.canStop() ? "abort_nav" : "fast", actions.column(0, 3, 4),
                    mode.canStop() ? DANGER : REGULAR, mode.canStop() || pilot && mode == NavMode.MANUAL);
            add("navigate", actions.column(1, 3, 4), PRIMARY, pilot && !mode.jump());
            add("disembark", actions.column(2, 3, 4), DANGER, true);
        } else {
            for (int i = 0; i < TRIAL.size(); i++) {
                int step = (layout.main().h() - 35) / 2;
                add(TRIAL.get(i), fullRow(35 + i / 3 * step, step - 6).column(i % 3, 3, 5),
                        i == 2 ? DANGER : REGULAR, pilot);
            }
            add("status", actions.column(0, 3, 5), REGULAR, true);
            add("leave", actions.column(1, 3, 5), DANGER, true);
            add("resume", actions.column(2, 3, 5), PRIMARY, true);
        }
    }

    private Rect fullRow(int offset, int height) {
        return layout.header().row(layout.main().y() - layout.header().y() + offset, height);
    }

    private void add(String id, Rect r, ConsoleButton.Kind kind, boolean enabled) {
        var b = button(id, r, text(id), kind, ignored -> perform(id));
        b.icon(switch (id) {
            case "navigate" -> Glyph.COMPASS;
            case "fast" -> Glyph.CRUISE;
            case "disembark", "leave" -> Glyph.EXIT;
            case "abort_nav", "stop" -> Glyph.STOP;
            case "status" -> Glyph.INFO;
            case "orbit" -> Glyph.ORBIT;
            case "line" -> Glyph.RETURN;
            case "course" -> Glyph.PATH;
            case "rig" -> Glyph.CIRCUIT;
            case "load" -> Glyph.LOAD;
            default -> Glyph.BACK;
        });
        b.active = enabled;
        b.hint(enabled ? text(id + ".hint") : pilot ? NavClient.text("busy") : text("pilot_only"));
    }

    private boolean stillAboard() {
        return CabinClient.active() == ship && ship.session(minecraft.player) == session;
    }

    @Override void switchPage(Page page) {
        if (page == Page.SHIP || !stillAboard() || !ship.driving(minecraft.player)) return;
        if (draft != null && draft.reopen(page)) return;
        onClose();
        NavClient.open(minecraft, ship, page);
    }

    private void perform(String action) {
        if (action.equals("navigate")) {
            switchPage(Page.AHEAD);
            return;
        }
        boolean send = !action.equals("resume") && stillAboard();
        onClose();
        if (!send) return;
        switch (action) {
            case "abort_nav" -> NavClient.stop(ship);
            case "disembark" -> NavClient.disembark(ship);
            case "fast" -> NavClient.quick(ship);
            default -> minecraft.player.connection.sendCommand("starship g0 " + action);
        }
    }

    @Override public void tick() {
        if (!stillAboard()) onClose();
        else if (pilot != ship.isPilot(minecraft.player) || mode.canStop() != ship.navigation().canStop()
                || mode.jump() != ship.navigation().jump() || (mode == NavMode.MANUAL) != (ship.navigation() == NavMode.MANUAL))
            rebuildWidgets();
    }

    @Override public boolean keyPressed(int key, int scanCode, int modifiers) {
        if (CabinClient.PANEL.matches(key, scanCode)) {
            onClose();
            return true;
        }
        return super.keyPressed(key, scanCode, modifiers);
    }

    @Override public void renderBackground(GuiGraphics g, int mx, int my, float partial) {
        if (!stillAboard()) return;
        var ui = new Console(g, font);
        boolean g1 = ship.plan().starship();
        boolean plot = g1 && layout.wide();
        int heading = RoutePreview.heading(g1 ? ship.bow() : ship.heading() - 180);
        Component role = label(pilot ? "pilot" : "crew");
        if (g1 && !plot) role = Component.empty().append(GungnirHud.mode(ship)).append("   /   ").append(role);
        frame(ui, heading, role);
        var state = ship.motion(minecraft.player);
        var at = state.feet();
        var feet = text("feet", String.format(Locale.ROOT, "%.2f   %.2f   %.2f", at.x(), at.y(), at.z()));
        var location = g1 ? GungnirHud.deck(ship.plan(), at)
                : Component.translatable("starship.g0.state." + CabinEntity.activity(state));
        if (plot) chart.draw(ui, layout.plot(), at, location);
        var data = g1 ? layout.main().row(0, 23) : fullRow(0, 25);
        var tag = plot ? GungnirHud.mode(ship) : location;
        ui.round(data, 8, 0x78032c55);
        int tail = Math.min(font.width(tag) + 1, data.w() * 2 / 5);
        ui.icon(Glyph.PIN,data.x()+10,data.cy(),12,CYAN);
        ui.left(feet, data.after(20).left(data.w() - tail - 31), WHITE);
        ui.right(tag, data.inset(7, 0).end(tail), CYAN);
        if (g1) {
            var content = layout.main();
            int step = (content.h() - 28) / guide.size();
            for (int i = 0; i < guide.size(); i++) {
                var row = guide.get(i);
                var line = content.row(28 + i * step, step);
                if (i > 0) ui.fill(line.x()+22, line.y(), line.w()-22, .65f, 0x4858bcf2);
                row.draw(ui, line);
            }
        }
        ui.center(text("footer", CabinClient.PANEL.getTranslatedKeyMessage()), layout.footnote(), MUTED);
    }
}
