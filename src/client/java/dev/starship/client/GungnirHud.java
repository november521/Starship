package dev.starship.client;

import static dev.starship.client.ui.Console.*;

import dev.starship.Starship;
import dev.starship.cabin.CabinEntity;
import dev.starship.cabin.CabinPlan;
import dev.starship.cabin.GungnirDeck;
import dev.starship.cabin.NavMode;
import dev.starship.client.ui.Console;
import dev.starship.client.ui.FlightStrip;
import dev.starship.client.ui.Glyph;
import dev.starship.client.ui.KeyLegend;
import dev.starship.client.ui.KeyLegend.Binding;
import dev.starship.client.ui.Rect;
import dev.starship.client.ui.RoutePreview;
import dev.starship.core.geometry.Point;
import dev.starship.cruise.CruiseCourse;
import dev.starship.cruise.JumpSequence;
import dev.starship.platform.ShipAccess;
import java.util.Locale;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.network.chat.Component;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.RenderGuiEvent;
import net.neoforged.neoforge.client.event.RenderHandEvent;

/** Shared G1 instrumentation. The UI reads the replicated leg, never advances it. */
@EventBusSubscriber(modid = Starship.ID, value = Dist.CLIENT)
public final class GungnirHud {
    static Component text(String key, Object... args) { return Component.translatable("starship.g1." + key, args); }

    static Component deck(CabinPlan plan, Point feet) {
        if (plan == CabinPlan.DAYLIGHT) return text(feet.z() >= 10 ? "daylight.bridge" : "daylight.cabin");
        int d = GungnirDeck.room(feet) + 1;
        return d == 0 ? Component.empty() : Component.literal("D" + d + "  ").append(Component.translatable("starship.deck." + d));
    }

    static Component mode(CabinEntity ship) {
        var mode = ship.navigation();
        var label = NavClient.text(mode == NavMode.HIGH && ship.navigationValue() == 0 ? "mapping"
                : "mode." + mode.name().toLowerCase(Locale.ROOT));
        return ship.automatic() ? Component.empty().append(NavClient.text("auto")).append("  ").append(label) : label;
    }

    @SubscribeEvent public static void hands(RenderHandEvent event) {
        var ship = CabinClient.active();
        if (ship != null && ship.driving(Minecraft.getInstance().player)) event.setCanceled(true);
    }

    @SubscribeEvent public static void render(RenderGuiEvent.Post event) {
        var mc = Minecraft.getInstance();
        if (mc.options.hideGui || mc.screen != null || mc.player == null) return;
        var ship = CabinClient.active();
        if (ship == null || !ship.plan().starship()) return;
        var g = event.getGuiGraphics();
        var ui = new Console(g, mc.font);
        var bar = FlightStrip.top(g.guiWidth());
        var p = mc.player;
        boolean pilot = ship.driving(p);
        if (pilot) instruments(ui, ship, bar);
        if (ship.navigation() != NavMode.MANUAL) route(ui, ship, bar, pilot, g.guiWidth());
        else if (pilot) shortcuts(ui, mc, bar, g.guiWidth());
        if (!pilot) contextual(ui, g, mc, ship);
    }

    private static void contextual(Console ui, GuiGraphics g, Minecraft mc, CabinEntity ship) {
        var p = mc.player;
        int y = g.guiHeight() / 2 + 17;
        boolean large = ship.plan() == CabinPlan.GUNGNIR;
        Point feet = ship.feet(p);
        var o = mc.options;
        if (large && GungnirDeck.exit(feet)) {
            FlightStrip.prompt(ui, text("drop", o.keyShift.getTranslatedKeyMessage()), g.guiWidth(), y, AMBER, Glyph.EXIT);
        } else if (ship.helm(CabinClient.hovered(ship)) && !p.isSecondaryUseActive()) {
            boolean key = ShipAccess.hasFlightKey(p);
            var hint = key ? text("chair", o.keyUse.getTranslatedKeyMessage()) : text("key_required");
            FlightStrip.prompt(ui, hint, g.guiWidth(), y, key ? CYAN : AMBER, key ? Glyph.SEAT : Glyph.LOCK);
        } else if (large) {
            int lift = GungnirDeck.lift(feet);
            if (lift < 0) return;
            var hint = Component.empty().append(deck(ship.plan(), feet));
            if (lift > 0) hint.append("   ").append(Component.translatable("starship.deck.up", o.keyJump.getTranslatedKeyMessage()));
            if (lift < 3) hint.append("   ").append(Component.translatable("starship.deck.down", o.keyShift.getTranslatedKeyMessage()));
            FlightStrip.prompt(ui, hint, g.guiWidth(), y, CYAN, Glyph.LIFT);
        }
    }

    private static void instruments(Console ui, CabinEntity ship, Rect bar) {
        var mode = ship.navigation();
        var meter = FlightGround.motion();
        int speed = mode.cruise() ? Math.round(ship.navigationValue() * .1f)
                : mode == NavMode.MANUAL ? meter.forward() : 0;
        int climb = mode == NavMode.CLIMB ? CruiseCourse.ASCENT : mode == NavMode.MANUAL ? meter.lift() : 0;
        FlightStrip.instruments(ui, bar, RoutePreview.heading(ship.bow()), speed, ship.getY(), climb, text("speed"));
    }

    private static KeyLegend legend;

    private static void shortcuts(Console ui, Minecraft mc, Rect bar, int width) {
        if (legend == null) legend = new KeyLegend(
                new Binding(NavClient.FAST, NavClient.text("short.cruise")),
                new Binding(CruiseClient.CRUISE, NavClient.text("short.navigate")),
                new Binding(ClientEvents.BRAKE, NavClient.text("short.brake")),
                new Binding(mc.options.keyShift, NavClient.text("short.stand")),
                new Binding(CabinClient.PANEL, NavClient.text("short.help")));
        legend.draw(ui, bar, width);
    }

    private static void route(Console ui, CabinEntity ship, Rect bar, boolean pilot, int width) {
        var state = ship.navigation();
        var label = mode(ship);
        var detail = Component.empty();
        if (state == NavMode.CLIMB) detail.append("Y " + (int)ship.cruiseAltitude());
        if (state.overflight()) {
            var at = ship.navigationPose();
            detail.append("X " + Math.round(at.x()) + "  Z " + Math.round(at.z()));
        }
        int ticks = ship.navigationValue();
        if (state == NavMode.CHARGE) detail.append(RoutePreview.decimal(ticks / 20.0) + " s");
        if (ship.navigationRange() > 0) {
            if (!detail.getSiblings().isEmpty()) detail.append("   ");
            detail.append(state.jump() ? Component.literal(ship.navigationRange() + " m")
                    : NavClient.text("remaining", Integer.toString(ship.navigationRange())));
        } else if (state == NavMode.CRUISE && ship.navigationRange() < 0) {
            detail.append(NavClient.text("open_course"));
        }
        var stop = state.canStop() ? NavClient.text("brake", ClientEvents.BRAKE.getTranslatedKeyMessage()) : Component.empty();
        int accent = switch (state) {
            case BRAKING, TERRAIN, VIEW, STOPPING -> AMBER;
            default -> state.jump() ? VIOLET : CYAN;
        };
        int span = Math.min(width - 12, state.cruise() ? 282 : bar.w() - 12);
        var row = new Rect(bar.cx() - span / 2, pilot ? bar.bottom() + 2 : bar.y(), span, 17);
        if (state == NavMode.CHARGE) ui.progress(row.row(17, 2), 1f - ticks / (float)JumpSequence.CHARGE, VIOLET);
        FlightStrip.status(ui, row, label, detail, stop, accent);
        if (state.cruise()) {
            float f = Minecraft.getInstance().gameRenderer.getMainCamera().getPartialTickTime();
            FlightStrip.course(ui, row, FlightGround.progress(ship, f), accent);
        }
    }

    private GungnirHud() {}
}
