package dev.starship.client;

import dev.starship.Starship;
import dev.starship.cruise.Voyage;
import dev.starship.network.CruiseProtocol;
import dev.starship.ship.ShipEntity;
import java.util.UUID;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen;
import net.minecraft.client.gui.screens.inventory.CreativeModeInventoryScreen;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import net.neoforged.neoforge.client.event.RegisterKeyMappingsEvent;
import net.neoforged.neoforge.client.event.RenderGuiEvent;
import net.neoforged.neoforge.client.event.ScreenEvent;
import net.neoforged.neoforge.network.PacketDistributor;
import org.lwjgl.glfw.GLFW;

@EventBusSubscriber(modid = Starship.ID, value = Dist.CLIENT)
public final class CruiseClient {
    static final KeyMapping CRUISE = ClientEvents.key("cruise", GLFW.GLFW_KEY_G);
    private static UUID confirmed;

    @SubscribeEvent
    public static void keys(RegisterKeyMappingsEvent event) {
        event.register(CRUISE);
        event.register(NavClient.FAST);
    }

    @SubscribeEvent
    public static void tick(ClientTickEvent.Post event) {
        var mc = Minecraft.getInstance();
        var player = mc.player;
        NavClient.tick(mc);
        while (CRUISE.consumeClick()) {
            var shipboard = CabinClient.active();
            if (mc.screen == null && mc.isWindowActive() && shipboard != null && shipboard.plan().starship()) {
                NavClient.open(mc, shipboard);
                continue;
            }
            if (mc.screen == null && mc.isWindowActive() && player != null
                    && player.getVehicle() instanceof ShipEntity ship && ship.isPilot(player)
                    && ship.cruiseStatus() == null) player.connection.sendCommand("starship cruise");
        }
        if (player == null || !(player.getVehicle() instanceof ShipEntity ship)) return;
        var status = ship.cruiseStatus();
        if (status == null || status.phase() != Voyage.Phase.SYNCING || status.id().equals(confirmed)) return;
        if (Math.abs(ship.getX() - status.x()) > 1 || Math.abs(ship.getZ() - status.z()) > 1) return;
        var area = status.footprint();
        for (int i = 0; i < area.size(); i++) {
            if (ship.level().getChunkSource().getChunkNow(area.x(i), area.z(i)) == null) return;
        }
        PacketDistributor.sendToServer(new CruiseProtocol.Ready(status.id()));
        confirmed = status.id();
    }

    @SubscribeEvent
    public static void instruments(RenderGuiEvent.Post event) {
        var mc = Minecraft.getInstance();
        if (mc.options.hideGui || mc.screen != null || mc.player == null || !(mc.player.getVehicle() instanceof ShipEntity ship)) return;
        var status = ship.cruiseStatus();
        if (status != null) CruiseHud.draw(event.getGuiGraphics(), mc.font, status, ship.isPilot(mc.player));
    }

    // Vanilla inventory screens consume key mappings. Preserve text entry and handled
    // keys, but leave the same emergency brake available at a chest or furnace.
    @SubscribeEvent
    public static void brake(ScreenEvent.KeyPressed.Post event) {
        var screen = event.getScreen();
        if (!(screen instanceof AbstractContainerScreen<?> || screen instanceof CabinPanel)
                || screen instanceof CreativeModeInventoryScreen || screen.getFocused() instanceof EditBox
                || !ClientEvents.BRAKE.matches(event.getKeyCode(), event.getScanCode())) return;
        var ship = CabinClient.active();
        if (ship == null || !ship.navigation().canStop()) return;
        NavClient.stop(ship);
        event.setCanceled(true);
    }

    private CruiseClient() {}
}
