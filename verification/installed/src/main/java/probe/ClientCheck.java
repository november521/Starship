package probe;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import net.minecraft.client.Minecraft;
import net.minecraft.client.CameraType;
import net.minecraft.client.Screenshot;
import net.minecraft.client.gui.screens.TitleScreen;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.world.Difficulty;
import net.minecraft.world.level.GameRules;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.LevelSettings;
import net.minecraft.world.level.WorldDataConfiguration;
import net.minecraft.world.level.levelgen.WorldOptions;
import net.minecraft.world.level.levelgen.presets.WorldPresets;
import net.minecraft.world.entity.Entity;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.bus.api.EventPriority;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import net.neoforged.neoforge.client.event.RenderFrameEvent;

import static probe.InstalledCheck.*;

@EventBusSubscriber(modid = "starshipcheck", value = Dist.CLIENT)
public final class ClientCheck {
    static int tick, elapsed, captured;
    static boolean created;
    static String expectedWorld;
    static final boolean DECK = Boolean.getBoolean("probe.deck");
    static final boolean DECK_FLIGHT = Boolean.getBoolean("probe.deckFlight");
    private static final boolean DECK_MINING = Boolean.getBoolean("probe.deckMining");
    static final String demo = System.getProperty("probe.demo");
    static double x0, y0, z0;
    static String shot;
    static java.util.UUID deckId;

    /** Query the installed server's real inventories without a compile-time dependency on the test subject. */
    static void supplies(net.minecraft.server.level.ServerLevel level, boolean stopped) {
        var ship = level.getEntity(deckId);
        check(ship != null, "Missing server ship");
        try {
            var type = ship.getClass();
            check((boolean) type.getMethod("running").invoke(ship) != stopped, "Unexpected flight state");
            var blocks = (java.util.Map<?, ?>) type.getMethod("blocks").invoke(ship);
            var cell = blocks.keySet().iterator().next().getClass();
            var address = cell.getConstructor(int.class, int.class, int.class);
            var storage = type.getMethod("storage", cell);
            var chest = (net.minecraft.world.Container) level.getBlockEntity((net.minecraft.core.BlockPos)
                    storage.invoke(ship, address.newInstance(0, 1, -8)));
            check(chest != null && chest.countItem(net.minecraft.world.item.Items.IRON_PICKAXE) == 1
                    && chest.countItem(net.minecraft.world.item.Items.RAW_COPPER) == 24
                    && chest.countItem(net.minecraft.world.item.Items.STONE) == 32
                    && chest.countItem(net.minecraft.world.item.Items.TORCH) == 12, "Supplies did not survive import");
            int coal = 0;
            for (int x = -7; x <= -6; x++) {
                var fuel = (net.minecraft.world.Container) level.getBlockEntity((net.minecraft.core.BlockPos)
                        storage.invoke(ship, address.newInstance(x, 2, -15)));
                check(fuel != null, "Missing fuel container");
                coal += fuel.countItem(net.minecraft.world.item.Items.COAL);
            }
            check(coal == 4, "Wrong fuel count " + coal);
        } catch (ReflectiveOperationException ex) { throw new IllegalStateException(ex); }
    }

    private static void deck(Minecraft mc) throws IOException {
        var p = mc.player;
        tick++;
        if (tick == 80 || tick == 169) {
            var ships = mc.level.getEntitiesOfClass(Entity.class, p.getBoundingBox().inflate(50),
                    entity -> BuiltInRegistries.ENTITY_TYPE.getKey(entity.getType()).equals(CABIN));
            check(ships.size() == 1 && !p.isPassenger() && p.getGameProfile().getName().equals("DeckVisitor"),
                    "Wrong player or room");
            var ship = ships.getFirst();
            try {
                var type = ship.getClass();
                check((boolean) type.getMethod("isPilot", net.minecraft.world.entity.player.Player.class).invoke(ship, p)
                        && (boolean) type.getMethod("supported", net.minecraft.world.entity.player.Player.class).invoke(ship, p),
                        "Not the standing pilot");
                var states = ((java.util.Map<?, ?>) type.getMethod("blocks").invoke(ship)).values();
                check(states.size() > 2100 && states.size() < 2600, "Deck size " + states.size());
                var counts = new java.util.HashMap<String, Integer>();
                for (Object value : states) {
                    var state = (net.minecraft.world.level.block.state.BlockState) value;
                    counts.merge(BuiltInRegistries.BLOCK.getKey(state.getBlock()).getPath(), 1, Integer::sum);
                }
                java.util.Map.of("blue_ice", 72, "packed_ice", 32, "honey_block", 72, "soul_sand", 72,
                        "slime_block", 25, "ladder", 5, "chest", 2, "furnace", 1, "birch_sign", 6, "hopper", 3)
                        .forEach((block, count) -> check(count.equals(counts.get(block)), "Wrong count for " + block));
                if (tick == 80) {
                    deckId = ship.getUUID();
                    mc.options.hideGui = true;
                    x0 = ship.getX();
                    z0 = ship.getZ();
                    p.setYRot(ship.getYRot());
                    p.setXRot(13);
                    p.connection.sendCommand("starship g0 orbit");
                } else {
                    check(Math.hypot(ship.getX() - x0, ship.getZ() - z0) > 15, "Helm inactive");
                    var server = mc.getSingleplayerServer();
                    server.submit(() -> supplies(server.overworld(), false)).join();
                    if (!DECK_MINING) p.connection.sendCommand("starship g0 stop");
                }
            } catch (ReflectiveOperationException ex) { throw new IllegalStateException(ex); }
        }
        if (DeckResidentsCheck.ENABLED && tick >= 84 && tick <= 165) {
            var server = mc.getSingleplayerServer();
            server.submit(() -> DeckResidentsCheck.step(server.overworld(), tick)).join();
        }
        if (tick == 95) shot = "installed-deck";
        if (tick == 122) {
            p.setYRot(p.getYRot() + 180);
            if (DECK_MINING) p.connection.sendCommand("item replace entity @s weapon.mainhand with minecraft:stone 8");
        }
        if (tick == 145) shot = "installed-workshop";
        if (DECK_MINING && tick >= 169) DeckMining.tick(mc, tick - 169);
        int finish = DeckCargo.SEATS ? 496 : DeckCargo.ENABLED ? 378 : DECK_FLIGHT ? 310 : DECK_MINING ? 249 : 190;
        int expected = DeckCargo.SEATS ? 9 : DeckCargo.ENABLED ? 8 : DECK_FLIGHT ? 7 : DECK_MINING ? 6 : 2;
        if (tick >= finish && captured == expected) {
            var server = mc.getSingleplayerServer();
            server.submit(() -> supplies(server.overworld(), true)).join();
            Files.writeString(Path.of("result.txt"), "PASS installed JAR with deck lab, new profile, 24 raw copper, "
                    + "iron pickaxe, 32 stone, 12 torches, 4 coal, orbit and stop "
                    + (DeckResidentsCheck.ENABLED ? DeckResidentsCheck.report() : "")
                    + (DECK_MINING ? DeckMining.report() : "") + (DeckCargo.ENABLED ? DeckCargo.report() : "") + hash);
            mc.stop();
        }
    }

    @SubscribeEvent public static void frame(RenderFrameEvent.Post e) throws IOException {
        if (shot == null) return;
        var target = Minecraft.getInstance().getMainRenderTarget();
        if (target.width < 640 || target.height < 360) return; // Retry a minimized frame.
        try (var img = Screenshot.takeScreenshot(target)) {
            if (img.getWidth() != target.width || img.getHeight() != target.height) return;
            int first = img.getPixelRGBA(0, 0) & 0xffffff;
            for (int y = 0; y < img.getHeight(); y += 17) for (int x = 0; x < img.getWidth(); x += 17) {
                if ((img.getPixelRGBA(x, y) & 0xffffff) == first) continue;
                img.writeToFile(Path.of(shot + ".png"));
                if (DECK_MINING) DeckMining.frame(shot, img);
                captured++;
                shot = null;
                return;
            }
        }
    }

    @SubscribeEvent(priority = EventPriority.LOWEST) public static void after(ClientTickEvent.Post e) throws IOException {
        var mc = Minecraft.getInstance();
        if (elapsed == 0) org.lwjgl.glfw.GLFW.glfwHideWindow(mc.getWindow().getWindow());
        // A minimized Windows launch can report a 1x1 framebuffer even though the probe
        // requested 1280x720. Restore the hidden render target before taking any samples.
        var window = mc.getWindow();
        if (!created && (window.getWidth() <= 1 || window.getHeight() <= 1)) {
            window.setWidth(1280);
            window.setHeight(720);
            mc.resizeDisplay();
        }
        check(++elapsed < 2400, "timeout " + mc.screen + " captured=" + captured
                + " at " + window.getWidth() + "x" + window.getHeight());
        var options = mc.options;
        if (!created && mc.screen instanceof TitleScreen && mc.getOverlay() == null) {
            created = true;
            options.pauseOnLostFocus = false;
            if (demo != null) {
                check(demo.matches("HangarCheck-[0-9]+"), "wrong demo");
                mc.createWorldOpenFlows().openWorld(demo, () -> { throw new IllegalStateException("test save not opened"); });
                return;
            }
            String id = "JarProbe-" + System.currentTimeMillis();
            expectedWorld = id;
            var settings = new LevelSettings(id, GameType.CREATIVE, false, Difficulty.PEACEFUL, true,
                    new GameRules(), WorldDataConfiguration.DEFAULT);
            mc.createWorldOpenFlows().createFreshLevel(id, settings, new WorldOptions(7, false, false),
                    registries -> registries.registryOrThrow(Registries.WORLD_PRESET).getHolderOrThrow(WorldPresets.FLAT)
                            .value().createWorldDimensions(), mc.screen);
            return;
        }
        if (demo != null && created && mc.screen instanceof net.minecraft.client.gui.screens.BackupConfirmScreen prompt
                && prompt.getTitle().getString().equals(net.minecraft.network.chat.Component.translatable("selectWorld.backupQuestion.experimental").getString())) {
            String yes = net.minecraft.network.chat.Component.translatable("selectWorld.backupJoinConfirmButton").getString();
            for (var widget : prompt.children()) {
                if (widget instanceof net.minecraft.client.gui.components.Button b && b.active && b.getMessage().getString().equals(yes)) {
                    b.onPress();
                    return;
                }
            }
        }
        if (!created || mc.screen != null || mc.getOverlay() != null || mc.level == null || mc.player == null) return;
        var server = mc.getSingleplayerServer();
        check(server != null && (demo == null ? expectedWorld.equals(server.getWorldData().getLevelName())
                : Files.isSameFile(server.getWorldPath(net.minecraft.world.level.storage.LevelResource.ROOT),
                        Path.of("saves", demo))), "Unexpected test world");
        if (mc.mouseHandler.isMouseGrabbed()) mc.mouseHandler.releaseMouse();
        var p = mc.player;
        if (demo != null && DECK) {
            deck(mc);
            return;
        }
        if (demo != null) {
            if (++tick == 80) {
                var ships = mc.level.getEntitiesOfClass(Entity.class, p.getBoundingBox().inflate(60),
                        entity -> BuiltInRegistries.ENTITY_TYPE.getKey(entity.getType()).equals(CABIN));
                check(ships.size() == 1 && !p.isPassenger(), "missing ship");
                var ship = ships.getFirst();
                try {
                    var type = ship.getClass();
                    var map = (java.util.Map<?, ?>) type.getMethod("blocks").invoke(ship);
                    check(map.size() == 1156, "missing blocks " + map.size());
                    check((boolean) type.getMethod("contains", net.minecraft.world.entity.player.Player.class).invoke(ship, p), "not aboard");
                    check(type.getMethod("plan").invoke(ship).toString().equals("HANGAR"), "not hangar");
                } catch (ReflectiveOperationException ex) { throw new IllegalStateException(ex); }
                shot = "installed-hangar";
            }
            if (tick >= 90 && captured == 1) {
                Files.writeString(Path.of("result.txt"), "PASS installed JAR and extracted demo ZIP aboard hangar with 1156 blocks " + hash);
                mc.stop();
            }
            return;
        }
        var commands = p.connection;
        switch (++tick) {
            case 15 -> commands.sendCommand("tp @s -100 -55 80 179 0");
            case 30 -> commands.sendCommand("starship g0 spawn");
            case 50 -> {
                var ships = mc.level.getEntitiesOfClass(Entity.class, p.getBoundingBox().inflate(15),
                        entity -> BuiltInRegistries.ENTITY_TYPE.getKey(entity.getType()).equals(CABIN));
                check(ships.size() == 1 && !p.isPassenger(), "not freely aboard");
                var ship = ships.getFirst();
                p.setYRot(ship.getYRot());
                p.setXRot(0);
                x0 = p.getX(); y0 = p.getY(); z0 = p.getZ();
                commands.sendCommand("starship g0 rig");
            }
            case 63 -> commands.sendCommand("starship g0 load");
            case 75 -> commands.sendCommand("starship g0 orbit");
            case 80 -> commands.sendCommand("starship g0 help");
            case 90 -> shot = "installed-help";
            case 115 -> {
                options.hideGui = true;
                options.setCameraType(CameraType.THIRD_PERSON_BACK);
                options.keyUp.setDown(true);
                options.keySprint.setDown(true);
            }
            case 119 -> options.keyJump.setDown(true);
            case 122 -> {
                check(p.getY() > y0 + .8 && p.isSprinting() && !p.isPassenger(), "no sprint jump " + p.getY());
                options.keyJump.setDown(false);
                options.keySprint.setDown(false);
                options.keyUp.setDown(false);
                shot = "installed-jump";
            }
            case 150 -> {
                check(Math.abs(p.getY() - y0) < .001 && Math.hypot(x0 - p.getX(), z0 - p.getZ()) > 10, "landing or orbit");
                options.keyShift.setDown(true);
            }
            case 165 -> {
                check(p.getBbHeight() < 1.51 && p.getEyeHeight() < 1.4 && !p.getAbilities().flying, "crouch");
                options.keyShift.setDown(false);
                shot = "installed-crouch";
            }
            case 181 -> commands.sendCommand("starship g0 leave");
            case 210 -> {
                check(p.getAbilities().flying, "exit");
                check(hash != null, "no binary");
                check(captured == 3, "missing or blank client screenshots");
                Files.writeString(Path.of("result.txt"), "PASS installed JAR client, free boarding, rig, orbit, F5, sprint jump, crouch, exit " + hash);
                mc.stop();
            }
        }
    }
}
