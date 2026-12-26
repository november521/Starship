package dev.starship.client;

import dev.starship.cabin.CabinEntity;
import dev.starship.cabin.NavIntent;
import dev.starship.cabin.NavIntent.Action;
import dev.starship.cabin.NavMode;
import dev.starship.cruise.CruiseCourse;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.minecraft.network.chat.Component;
import net.neoforged.neoforge.network.PacketDistributor;
import org.lwjgl.glfw.GLFW;

/** Input and local visibility only. No route, movement or chunk tickets are simulated here. */
final class NavClient {
    static final KeyMapping FAST = ClientEvents.key("fast_cruise", GLFW.GLFW_KEY_R);
    private static boolean braking;
    private static Plan pending;
    private static Arrival confirmed;
    private record Plan(CabinEntity ship, int session, int until, BridgeScreen.Page page) {}
    private record Arrival(java.util.UUID id, int epoch, int leg) {}

    static Component text(String id, Object... args) {
        return Component.translatable("starship.nav." + id, args);
    }

    private static void send(CabinEntity ship, Action action, int value) {
        PacketDistributor.sendToServer(NavIntent.of(ship, Minecraft.getInstance().player, action, value));
    }

    static void open(Minecraft mc, CabinEntity ship) {
        open(mc, ship, BridgeScreen.Page.AHEAD);
    }

    static void open(Minecraft mc, CabinEntity ship, BridgeScreen.Page page) {
        if (!ship.driving(mc.player)) {
            mc.player.displayClientMessage(text("seat"), true);
        } else if (ship.navigation().cruise()) {
            pending = new Plan(ship, ship.session(mc.player), mc.player.tickCount + 860, page);
            send(ship, Action.HOLD, 0);
        } else if (ship.navigation() != NavMode.MANUAL) {
            mc.player.displayClientMessage(text("stop_first", ClientEvents.BRAKE.getTranslatedKeyMessage()), true);
        } else {
            send(ship, Action.BOOK, 0);
            mc.setScreen(new NavigationScreen(ship, page));
        }
    }

    static void disembark(CabinEntity ship) {
        pending = null;
        send(ship, Action.DISEMBARK, 0);
    }

    static void stop(CabinEntity ship) {
        pending = null;
        if (ship.navigation().canStop()) send(ship, Action.STOP, 0);
    }

    static void quick(CabinEntity ship) {
        if (!ship.driving(Minecraft.getInstance().player)) {
            Minecraft.getInstance().player.displayClientMessage(text("seat"), true);
            return;
        }
        if (ship.navigation().cruise()) stop(ship);
        else if (!ship.navigation().jump()) send(ship, Action.CRUISE, ship.highReady() ? CruiseCourse.HIGH : CruiseCourse.FAST);
    }

    static void tick(Minecraft mc) {
        var ship = CabinClient.active();
        boolean aboard = ship != null && ship.plan().starship();
        boolean input = aboard && mc.screen == null && mc.isWindowActive();
        boolean brake = input && ClientEvents.BRAKE.isDown();
        while (ClientEvents.BRAKE.consumeClick()) brake |= input;
        if (brake && !braking) stop(ship);
        braking = brake;
        while (FAST.consumeClick()) {
            if (!input) continue;
            // Iris also defaults to R and polls its own queue at the end of the tick.
            // Consume just the duplicate press at the helm. Outside it, or after
            // either action is rebound, shader controls remain entirely unchanged.
            if (ship.driving(mc.player) && !FAST.isUnbound()) {
                for (var key : mc.options.keyMappings) {
                    if ("iris.keybind.reload".equals(key.getName()) && key.getKey().equals(FAST.getKey())
                            && key.getKeyModifier() == FAST.getKeyModifier()) {
                        key.consumeClick();
                        break;
                    }
                }
            }
            if (!brake) quick(ship);
        }
        if (pending != null) {
            if (brake || !input || pending.ship != ship || pending.session != ship.session(mc.player)
                    || !ship.driving(mc.player) || mc.player.tickCount > pending.until) pending = null;
            else if (ship.navigation() == NavMode.MANUAL) {
                var requested = pending.page;
                pending = null;
                open(mc, ship, requested);
            }
        }
        FlightGround.tick(mc, aboard ? ship : null);
        if (!aboard || mc.player.tickCount % 4 != 0) return;
        var mode = ship.navigation();
        if (mode == NavMode.HIGH) send(ship, Action.VIEW, FlightGround.limit(ship));
        else if (mode == NavMode.REJOIN) {
            if (TerrainView.highArrival(mc, ship)) send(ship, Action.READY, 0);
        } else if (mode.cruise() && mode != NavMode.CLIMB && mode != NavMode.ARRIVAL)
            send(ship, Action.VIEW, TerrainView.limit(mc, ship));
        if ((mode == NavMode.EXIT || mode == NavMode.SYNC) && TerrainView.ready(mc, ship)) {
            send(ship, Action.READY, 0);
            confirmed = new Arrival(ship.getUUID(), ship.epoch(), ship.leg());
        } else if (!mode.stream()) confirmed = null;
    }

    static boolean stream(CabinEntity ship) {
        if (!ship.navigation().stream() || CabinClient.active() != ship) return false;
        // Once the minimum tunnel time has elapsed, only crew still loading remain in subspace.
        if (ship.navigation() == NavMode.SYNC && confirmed != null && confirmed.epoch == ship.epoch()
                && confirmed.leg == ship.leg() && confirmed.id.equals(ship.getUUID())) return false;
        return Minecraft.getInstance().getCameraEntity() == Minecraft.getInstance().player;
    }

    private NavClient() {}
}
