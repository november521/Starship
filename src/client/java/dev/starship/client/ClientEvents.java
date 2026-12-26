package dev.starship.client;

import com.mojang.blaze3d.platform.InputConstants;
import dev.starship.Starship;
import dev.starship.client.ui.Console;
import dev.starship.client.ui.FlightStrip;
import dev.starship.client.ui.Rect;
import dev.starship.core.controls.Keys;
import dev.starship.network.ShipProtocol.Controls;
import dev.starship.network.ShipProtocol.Edit;
import dev.starship.ship.ShipEntity;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.minecraft.network.chat.Component;
import net.minecraft.world.InteractionHand;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import net.neoforged.neoforge.client.event.EntityRenderersEvent;
import net.neoforged.neoforge.client.event.InputEvent;
import net.neoforged.neoforge.client.event.RegisterKeyMappingsEvent;
import net.neoforged.neoforge.client.event.RenderGuiEvent;
import net.neoforged.neoforge.network.PacketDistributor;
import org.lwjgl.glfw.GLFW;

@EventBusSubscriber(modid = Starship.ID, value = Dist.CLIENT)
public final class ClientEvents {
    static final KeyMapping DOWN = key("descend", GLFW.GLFW_KEY_X);
    static final KeyMapping BRAKE = key("brake", GLFW.GLFW_KEY_B);
    private static int previous = -1;

    static KeyMapping key(String name, int code) {
        return new KeyMapping("key.starship." + name, InputConstants.Type.KEYSYM, code, "key.categories.starship");
    }

    @SubscribeEvent
    public static void register(EntityRenderersEvent.RegisterRenderers event) {
        event.registerEntityRenderer(Starship.CABIN.get(), CabinRenderer::new);
        event.registerEntityRenderer(Starship.DAYLIGHT.get(), ctx -> new ShipRenderer(ctx, "daylight"));
        event.registerEntityRenderer(Starship.GUNGNIR.get(), ctx -> new ShipRenderer(ctx, "gungnir"));
    }

    @SubscribeEvent
    public static void keys(RegisterKeyMappingsEvent event) {
        event.register(DOWN);
        event.register(BRAKE);
    }

    @SubscribeEvent
    public static void click(InputEvent.InteractionKeyMappingTriggered event) {
        var player = Minecraft.getInstance().player;
        if (player == null) return;
        var cabin = CabinClient.active();
        if (cabin != null && cabin.driving(player)) {
            event.setCanceled(true);
            event.setSwingHand(false);
            return;
        }
        if (!(player.getVehicle() instanceof ShipEntity ship)) return;
        if (ship.isPilot(player) && ship.cruiseStatus() == null) return;
        if (!event.isUseItem() && !event.isAttack()) return;
        event.setCanceled(true);
        event.setSwingHand(false);
        if (!ship.isPilot(player) && event.getHand() == InteractionHand.MAIN_HAND) {
            PacketDistributor.sendToServer(new Edit(event.isUseItem()));
        }
    }

    @SubscribeEvent
    public static void tick(ClientTickEvent.Post event) {
        var mc = Minecraft.getInstance();
        if (mc.player == null || !(mc.player.getVehicle() instanceof ShipEntity)) {
            previous = -1;
            return;
        }
        int keys = mc.screen == null && mc.isWindowActive() ? flightKeys(mc) : 0;
        if (keys != previous || (keys != 0 && mc.player.tickCount % Keys.HEARTBEAT_TICKS == 0)) {
            PacketDistributor.sendToServer(new Controls(keys));
            previous = keys;
        }
    }

    static int flightKeys(Minecraft mc) {
        int keys = 0;
        var options = mc.options;
        if (options.keyUp.isDown()) keys |= Keys.FORWARD;
        if (options.keyDown.isDown()) keys |= Keys.BACK;
        if (options.keyLeft.isDown()) keys |= Keys.LEFT;
        if (options.keyRight.isDown()) keys |= Keys.RIGHT;
        if (options.keyJump.isDown()) keys |= Keys.UP;
        if (DOWN.isDown()) keys |= Keys.DOWN;
        if (BRAKE.isDown()) keys |= Keys.BRAKE;
        return keys;
    }

    /** Keep deck instructions contextual and respect rebound controls. */
    @SubscribeEvent
    public static void cabin(RenderGuiEvent.Post event) {
        var mc = Minecraft.getInstance();
        var rider = mc.player;
        if (mc.options.hideGui || rider == null || !(rider.getVehicle() instanceof ShipEntity ship)
                || ship.isPilot(rider) || ship.spec().decks().size() == 1 || mc.screen != null) return;
        var spec = ship.spec();
        var feet = ship.cabinPosition(rider);
        int index = spec.levelAt(feet.y());
        if (index < 0) return;
        var deck = spec.decks().get(index);
        var title = Component.literal("0" + (index + 1) + "  ")
                .append(Component.translatable("starship.deck." + (index + 1)));
        var detail = Component.empty();
        if (spec.onLift(feet)) {
            if (index > 0) {
                detail.append(Component.translatable("starship.deck.up", mc.options.keyJump.getTranslatedKeyMessage()));
            }
            if (index + 1 < spec.decks().size()) {
                if (index > 0) detail.append("   ");
                detail.append(Component.translatable("starship.deck.down", DOWN.getTranslatedKeyMessage()));
            }
        } else if (feet.z() >= deck.buildArea().minZ() && feet.z() <= deck.buildArea().maxZ()) {
            detail.append(Component.translatable("starship.deck.edit"));
        } else return;
        var gui = event.getGuiGraphics();
        var ui = new Console(gui, mc.font);
        int w = Math.min(gui.guiWidth() - 16, Math.max(mc.font.width(title), mc.font.width(detail)) + 20);
        var box = new Rect((gui.guiWidth() - w) / 2, ship.cruiseStatus() == null ? 6 : 58, w, 31);
        FlightStrip.glass(ui, box, Console.CYAN);
        ui.center(title, box.inset(7, 0).row(2, 14), Console.CYAN);
        ui.center(detail, box.inset(7, 0).row(15, 14), Console.WHITE);
    }

    private ClientEvents() {}
}
