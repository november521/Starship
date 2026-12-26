package dev.starship.smoke;

import dev.starship.client.CabinClient;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.components.Button;
import net.minecraft.network.chat.Component;

/** Use the registered key binding, actual buttons and normal command network path. */
final class PanelSmoke {
    private static float heading;

    private static void open(Minecraft mc) {
        var panel = Arrays.stream(mc.options.keyMappings).filter(key -> key.getName().equals("key.starship.panel"))
                .findFirst().orElseThrow();
        KeyMapping.click(panel.getKey());
    }

    private static void press(Minecraft mc, String key) {
        String label = Component.translatable("starship.g0.panel." + key).getString();
        if (mc.screen == null || mc.screen.isPauseScreen()) throw new IllegalStateException("Missing live panel");
        var control = mc.screen.children().stream().filter(child -> child instanceof Button)
                .map(Button.class::cast).filter(button -> button.getMessage().getString().equals(label))
                .findFirst().orElseThrow();
        if (!control.active) throw new IllegalStateException("Disabled " + key);
        control.onPress();
        if (mc.screen != null) throw new IllegalStateException("Stale screen " + key);
    }

    static void step(Minecraft mc, int tick) throws IOException {
        var ship = CabinClient.active();
        switch (tick) {
            case 15 -> mc.player.connection.sendCommand("tp @s 0 -60 0 0 0");
            case 35 -> mc.player.connection.sendCommand("starship g0 spawn");
            case 65, 110, 155, 185 -> open(mc);
            case 80 -> ClientSmoke.shot(mc, "panel");
            case 90 -> press(mc, "course");
            case 120 -> {
                if (ship == null || !ship.isPilot(mc.player) || ship.blocks().size() != 4)
                    throw new IllegalStateException("Course was not installed");
                heading = ship.heading();
                press(mc, "orbit");
            }
            case 165 -> {
                if (ship == null || Math.abs(ship.heading() - heading) < 5)
                    throw new IllegalStateException("Orbit failed");
                press(mc, "status");
            }
            case 195 -> press(mc, "leave");
            case 220 -> {
                if (ship != null || mc.screen != null) throw new IllegalStateException("Failed to leave");
                Files.writeString(Path.of("result.txt"), "PASS key, pilot, course, orbit, status, leave");
                mc.stop();
            }
        }
    }
}
