package dev.starship.client;

import com.mojang.blaze3d.platform.InputConstants;
import dev.starship.Starship;
import dev.starship.core.controls.Keys;
import dev.starship.network.ShipProtocol.Controls;
import dev.starship.network.ShipProtocol.Edit;
import dev.starship.ship.ShipEntity;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.minecraft.world.InteractionHand;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import net.neoforged.neoforge.client.event.EntityRenderersEvent;
import net.neoforged.neoforge.client.event.InputEvent;
import net.neoforged.neoforge.client.event.RegisterKeyMappingsEvent;
import net.neoforged.neoforge.network.PacketDistributor;
import org.lwjgl.glfw.GLFW;

@EventBusSubscriber(modid = Starship.ID, value = Dist.CLIENT)
public final class ClientEvents {
    private static final KeyMapping DOWN = key("descend", GLFW.GLFW_KEY_X);
    static final KeyMapping BRAKE = key("brake", GLFW.GLFW_KEY_B);
    private static int previous = -1;

    static KeyMapping key(String name, int code) {
        return new KeyMapping("key.starship." + name, InputConstants.Type.KEYSYM, code, "key.categories.starship");
    }

    @SubscribeEvent
    public static void register(EntityRenderersEvent.RegisterRenderers event) {
        event.registerEntityRenderer(Starship.DAYLIGHT.get(), DaylightRenderer::new);
    }

    @SubscribeEvent
    public static void keys(RegisterKeyMappingsEvent event) {
        event.register(DOWN);
        event.register(BRAKE);
    }

    @SubscribeEvent
    public static void click(InputEvent.InteractionKeyMappingTriggered event) {
        var player = Minecraft.getInstance().player;
        if (player == null || !(player.getVehicle() instanceof ShipEntity ship)) return;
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
        int keys = 0;
        if (mc.screen == null && mc.isWindowActive()) {
            var options = mc.options;
            if (options.keyUp.isDown()) keys |= Keys.FORWARD;
            if (options.keyDown.isDown()) keys |= Keys.BACK;
            if (options.keyLeft.isDown()) keys |= Keys.LEFT;
            if (options.keyRight.isDown()) keys |= Keys.RIGHT;
            if (options.keyJump.isDown()) keys |= Keys.UP;
            if (DOWN.isDown()) keys |= Keys.DOWN;
            if (BRAKE.isDown()) keys |= Keys.BRAKE;
        }
        if (keys != previous || (keys != 0 && mc.player.tickCount % Keys.HEARTBEAT_TICKS == 0)) {
            PacketDistributor.sendToServer(new Controls(keys));
            previous = keys;
        }
    }

    private ClientEvents() {}
}
