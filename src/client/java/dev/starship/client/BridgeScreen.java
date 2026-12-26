package dev.starship.client;

import dev.starship.cabin.CabinEntity;
import dev.starship.cabin.NavIntent.Target;
import dev.starship.client.ui.Console;
import dev.starship.client.ui.ConsoleButton;
import dev.starship.client.ui.ConsoleLayout;
import dev.starship.client.ui.Glyph;
import dev.starship.client.ui.Rect;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;

/** Common shell for the live ship overview and the three course editors. */
abstract class BridgeScreen extends Screen {
    enum Page {
        SHIP("overview", Glyph.SHIP, null),
        AHEAD("ahead", Glyph.COMPASS, Target.AHEAD),
        COORDINATES("position", Glyph.TARGET, Target.POSITION),
        WAYPOINTS("points", Glyph.MARK, Target.MARK);

        private static final Page[] ALL = values();
        final String id;
        final Glyph icon;
        final Target target;
        Page(String id, Glyph icon, Target target) { this.id = id; this.icon = icon; this.target = target; }
    }

    final CabinEntity ship;
    ConsoleLayout layout;

    BridgeScreen(CabinEntity ship, Component title) {
        super(title);
        this.ship = ship;
    }

    static Component label(String id) { return Component.translatable("starship.ui." + id); }

    final ConsoleButton button(String id, Rect r, Component label, ConsoleButton.Kind kind, Button.OnPress action) {
        return addRenderableWidget(new ConsoleButton(id, r, label, kind, action));
    }

    final void shell(Target editor, boolean canPlan) {
        layout = ConsoleLayout.fit(width, height, ship.plan().starship());
        if (!ship.plan().starship()) return;
        var close = button(editor == null ? "resume" : "close", layout.close(), label("close"),
                ConsoleButton.Kind.CLOSE, ignored -> onClose());
        close.hint(label("close"));
        for (var p : Page.ALL) {
            var control = button(p.id, layout.tab(p.ordinal(), Page.ALL.length), label("page." + p.id),
                    ConsoleButton.Kind.PAGE, ignored -> switchPage(p));
            boolean selected = p.target == editor;
            control.icon(p.icon);
            control.active = !selected && (canPlan || p == Page.SHIP);
            control.select(selected);
            if (!selected) {
                if (!control.active) control.hint(ship.isPilot(minecraft.player) ? NavClient.text("busy")
                        : Component.translatable("starship.g0.panel.pilot_only"));
                else if (p == Page.SHIP) control.hint(label("page.overview"));
                else if (ship.navigation().cruise()) control.hint(label("hold"));
                else control.hint(NavClient.text(p.id));
            }
        }
    }

    abstract void switchPage(Page page);

    final void frame(Console ui, int heading, Component role) {
        String model = switch (ship.plan()) {
            case GUNGNIR -> "GUNGNIR";
            case DAYLIGHT -> "DAYLIGHT";
            default -> "";
        };
        ui.frame(layout, width, height, title, model.equalsIgnoreCase(title.getString()) ? "" : model, role, heading);
    }

    @Override public boolean isPauseScreen() { return false; }

    @Override public boolean mouseClicked(double mx, double my, int mouseButton) {
        boolean handled = super.mouseClicked(mx, my, mouseButton);
        // Vanilla can focus a button after its action has already rebuilt the screen.
        if (handled && getFocused() != null && !children().contains(getFocused())) {
            setDragging(false);
            clearFocus();
        }
        return handled;
    }
}
