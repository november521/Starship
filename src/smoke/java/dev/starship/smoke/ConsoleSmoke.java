package dev.starship.smoke;

import static dev.starship.smoke.NavigationSmoke.*;

import com.mojang.blaze3d.platform.InputConstants;
import dev.starship.cabin.CabinEntity;
import dev.starship.cabin.NavMode;
import dev.starship.client.ui.ConsoleButton;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.Map;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.components.AbstractWidget;
import net.minecraft.client.gui.components.EditBox;
import org.lwjgl.glfw.GLFW;

/** Run via -Psmoke -Pg0=g5-ui[-small|-gungnir] in an isolated instance. */
final class ConsoleSmoke {
    private static int captures;
    private static int initialScale;
    private static final Map<KeyMapping, InputConstants.Key> bindings = new LinkedHashMap<>();

    private static EditBox input(Minecraft mc) {
        return mc.screen.children().stream().filter(EditBox.class::isInstance)
                .map(EditBox.class::cast).findFirst().orElseThrow();
    }

    private static void shot(Minecraft mc, String label) throws IOException {
        check(mc.options.hideGui == label.equals("hidden"), "unexpected F1 state in " + label);
        if (mc.screen != null) {
            var children = mc.screen.children().stream().filter(AbstractWidget.class::isInstance)
                    .map(AbstractWidget.class::cast).toList();
            var ids = new HashSet<String>();
            for (var a : children) {
                var r = a.getRectangle();
                check(r.left() >= 0 && r.right() <= mc.screen.width && r.top() >= 0 && r.bottom() <= mc.screen.height,
                        label + " outside " + r + " on " + mc.screen.width + "x" + mc.screen.height);
                if (a instanceof ConsoleButton b) check(ids.add(b.id()), "duplicate control " + b.id());
                check(!a.getMessage().getString().startsWith("starship."), "missing translation " + a.getMessage());
                for (var b : children) if (b != a)
                    check(r.intersection(b.getRectangle()) == null, label + " overlap " + r + " " + b.getRectangle());
            }
        }
        ClientSmoke.shot(mc, "ui-" + label);
        captures++;
    }

    static void crew(Minecraft mc, int age) throws IOException {
        if (age == 3) {
            mc.getToasts().clear();
            mc.gui.getChat().clearMessages(false);
            click(mc, "panel");
        }
        if (age == 8) {
            boolean small = "g5-ui-small".equals(System.getProperty("starship.g0"));
            check(mc.getWindow().getGuiScaledWidth() == (small ? 320 : 427)
                    && mc.getWindow().getGuiScaledHeight() == 240, "unexpected test dimensions");
            check(!press(mc, "navigate") && !press(mc, "fast") && !press(mc, "position")
                    && !press(mc, "points") && !press(mc, "ahead"), "crew control enabled");
            shot(mc, "crew");
        }
        if (age == 12) check(press(mc, "resume"), "resume");
        if (age == 18) shot(mc, "chair");
    }

    static void run(Minecraft mc, CabinEntity ship, int age) throws IOException {
        check(ship.driving(mc.player) && age < 300, "lost seat or timeout");
        switch (age) {
            case 2 -> {
                initialScale = mc.options.guiScale().get();
                shot(mc, "manual");
            }
            case 6 -> click(mc, "panel");
            case 11 -> shot(mc, "pilot");
            case 16 -> check(press(mc, "navigate"), "navigation shortcut");
            case 21 -> {
                check(input(mc).getValue().equals("4096"), "default distance");
                shot(mc, "ahead");
            }
            case 25 -> {
                var box = input(mc);
                check(mc.screen.mouseClicked(box.getX() + 1, box.getY() + 2, 0) && box.getCursorPosition() == 0,
                        "click in padding");
                check(mc.screen.charTyped('7', 0) && box.getValue().equals("74096"), "cursor offset");
                button(mc, "range.16384");
                check(box.getValue().equals("16384"), "preset");
                button(mc, "speed.32");
                button(mc, "speed.64");
                button(mc, "speed.256");
                button(mc, "auto");
            }
            case 30 -> shot(mc, "high");
            case 34 -> {
                button(mc, "position");
                check(mc.screen.getFocused() == null || mc.screen.children().contains(mc.screen.getFocused()), "orphaned focus");
                NavigationSmoke.input(mc, 0, "-29999900.5");
                NavigationSmoke.input(mc, 1, "29999900.5");
                check(!press(mc, "confirm") && !press(mc, "engage"), "invalid range");
            }
            case 39 -> shot(mc, "invalid");
            case 43 -> {
                NavigationSmoke.input(mc, 0, "-1000");
                NavigationSmoke.input(mc, 1, "-1500");
                mc.options.guiScale().set(2);
                mc.resizeDisplay();
            }
            case 50 -> {
                check(input(mc).getValue().equals("-1000"), "draft lost on resize");
                shot(mc, "course");
            }
            case 51 -> button(mc, "overview");
            case 56 -> shot(mc, "overview");
            case 60 -> {
                check(mc.screen != null && mc.screen.getClass().getSimpleName().equals("CabinPanel"), "overview");
                check(press(mc, "position"), "open coordinates through the rail");
                check(input(mc).getValue().equals("-1000"), "coordinates lost in overview");
            }
            case 62 -> button(mc, "points");
            case 66 -> {
                check(!press(mc, "delete") && !press(mc, "save"), "empty book");
                shot(mc, "empty");
            }
            case 69 -> {
                NavigationSmoke.input(mc, 0, "ABCDEFGHIJKLMNOPQRSTUVWX");
                button(mc, "save");
            }
            case 76 -> {
                check(ship.pilotBook().size() == 1, "save");
                button(mc, "delete");
            }
            case 80 -> {
                check(ship.pilotBook().size() == 1, "one click deleted a point");
                shot(mc, "delete");
            }
            case 81 -> {
                button(mc, "position");
                button(mc, "points");
                button(mc, "delete");
                check(ship.pilotBook().size() == 1, "delete confirmation survived a page change");
            }
            case 83 -> button(mc, "delete");
            case 90 -> {
                check(ship.pilotBook().isEmpty(), "confirmed delete");
                mc.options.guiScale().set(initialScale);
                mc.resizeDisplay();
                button(mc, "ahead");
                check(input(mc).getValue().equals("16384"), "distance lost on tab switch");
                button(mc, "speed.32");
                button(mc, "engage");
            }
            case 127 -> {
                check(ship.navigation().cruise() && ship.automatic() && ship.navigationValue() == 320, "automatic 32 m/s");
                shot(mc, "route");
                click(mc, "panel");
            }
            case 133 -> {
                shot(mc, "abort");
            }
            case 136 -> check(press(mc, "abort_nav"), "panel brake");
            case 147 -> {
                check(ship.navigation() == NavMode.MANUAL && mc.screen == null, "failed stop");
                click(mc, "panel");
            }
            case 150 -> check(press(mc, "position"), "open coordinates from a fresh overview");
            case 153 -> {
                check(mc.screen.children().stream().filter(EditBox.class::isInstance).count() == 2, "wrong editor");
                mc.screen.keyPressed(GLFW.GLFW_KEY_TAB, 0, 0);
                check(mc.screen.getFocused() != null, "keyboard focus");
                check(mc.screen.keyPressed(GLFW.GLFW_KEY_ESCAPE, 0, 0) && mc.screen == null, "ESC");
                for (var key : mc.options.keyMappings) {
                    if (!key.getName().startsWith("key.starship.")) continue;
                    bindings.put(key, key.getKey());
                    int code = switch (key.getName()) {
                        case "key.starship.panel" -> GLFW.GLFW_KEY_PRINT_SCREEN;
                        case "key.starship.cruise" -> GLFW.GLFW_KEY_SCROLL_LOCK;
                        case "key.starship.fast_cruise" -> GLFW.GLFW_KEY_PAGE_DOWN;
                        case "key.starship.brake" -> GLFW.GLFW_KEY_CAPS_LOCK;
                        default -> GLFW.GLFW_KEY_PAGE_UP;
                    };
                    key.setKey(InputConstants.Type.KEYSYM.getOrCreate(code));
                }
                KeyMapping.resetMapping();
            }
            case 158 -> shot(mc, "rebound");
            case 162 -> {
                bindings.forEach(KeyMapping::setKey);
                bindings.clear();
                KeyMapping.resetMapping();
                mc.options.hideGui = true;
            }
            case 166 -> {
                check(mc.options.hideGui, "the harness reset F1 before capturing");
                shot(mc, "hidden");
            }
            case 170 -> {
                mc.options.hideGui = false;
                tickets(mc, true);
                cargo(ship);
                Files.writeString(Path.of("result.txt"), "PASS " + ship.plan() + " GUI " + mc.options.languageCode
                        + " " + mc.getWindow().getGuiScaledWidth() + "x" + mc.getWindow().getGuiScaledHeight() + " "
                        + captures + " views, bounds, focus, permissions, presets, resize, mark, autopilot, panel brake, rebind, F1");
                mc.stop();
            }
        }
    }

    private ConsoleSmoke() {}
}
