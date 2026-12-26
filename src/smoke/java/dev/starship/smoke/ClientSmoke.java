package dev.starship.smoke;

import dev.starship.Starship;
import dev.starship.core.controls.Keys;
import dev.starship.core.geometry.Cell;
import dev.starship.core.geometry.Pose;
import dev.starship.cruise.Voyage;
import dev.starship.network.ShipProtocol.Controls;
import dev.starship.network.ShipProtocol.Edit;
import dev.starship.platform.ArrivalTickets;
import dev.starship.ship.ShipEntity;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.UUID;
import net.minecraft.client.Minecraft;
import net.minecraft.client.Screenshot;
import net.minecraft.client.gui.screens.TitleScreen;
import net.minecraft.client.gui.screens.BackupConfirmScreen;
import net.minecraft.client.gui.components.Button;
import net.minecraft.network.chat.Component;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.Registries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.Difficulty;
import net.minecraft.world.level.GameRules;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.LevelSettings;
import net.minecraft.world.level.WorldDataConfiguration;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.levelgen.WorldOptions;
import net.minecraft.world.level.levelgen.presets.WorldPresets;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import net.neoforged.neoforge.client.event.RenderFrameEvent;
import net.neoforged.neoforge.network.PacketDistributor;
import org.lwjgl.opengl.GL11;
import org.lwjgl.opengl.GL30;
import org.lwjgl.system.MemoryUtil;

/** Opt-in integration test. Operates only the fresh level created by this test. */
@EventBusSubscriber(modid = Starship.ID, value = Dist.CLIENT)
public final class ClientSmoke {
    private static int tick;
    private static int elapsed;
    private static String testWorld;
    private static Pose takeoff;
    private static double walkStart;
    private static ShipEntity ship;
    private static Pose departure;
    private static UUID vessel;
    private static int arrivalWait;

    private static String pendingShot;

    static void shot(Minecraft mc, String name) throws IOException {
        if (!System.getProperty("starship.g0", "").isEmpty()) {
            pendingShot = name;
            return;
        }
        capture(mc, name);
    }

    @SubscribeEvent public static void afterRender(RenderFrameEvent.Post event) throws IOException {
        if ("walkthrough".equals(System.getProperty("starship.g0"))) WalkthroughSmoke.render(Minecraft.getInstance());
        if ("course".equals(System.getProperty("starship.g0"))) CourseSmoke.render(Minecraft.getInstance());
        if ("motion".equals(System.getProperty("starship.g0"))) MotionSmoke.render(Minecraft.getInstance());
        if ("g1-transit".equals(System.getProperty("starship.g0"))) GungnirTransitSmoke.render(Minecraft.getInstance());
        if ("g5-terrain".equals(System.getProperty("starship.g0"))) NavigationTerrain.frame(Minecraft.getInstance());
        if (System.getProperty("starship.g0", "").startsWith("g51")) HighFlightSmoke.frame(Minecraft.getInstance());
        if (System.getProperty("starship.g0", "").startsWith("g1-light")) CrewLightSmoke.frame();
        if (CrewClient.enabled()) CrewClient.frame(Minecraft.getInstance());
        if (pendingShot != null) {
            if (pendingShot.startsWith("release-") && DescentSmoke.recording())
                DescentSmoke.saveLater(Minecraft.getInstance(), pendingShot);
            else capture(Minecraft.getInstance(), pendingShot);
            pendingShot = null;
        }
    }

    static void capture(Minecraft mc, String name) throws IOException {
        var target = mc.getMainRenderTarget();
        try (var image = Screenshot.takeScreenshot(target)) {
            if (blank(image)) {
                // Some drivers return an empty texture read when two development windows overlap.
                // Read the actual color attachment instead and restore OpenGL state immediately.
                int previous = GL11.glGetInteger(GL30.GL_READ_FRAMEBUFFER_BINDING);
                var pixels = MemoryUtil.memAllocInt(target.width * target.height);
                try {
                    GL30.glBindFramebuffer(GL30.GL_READ_FRAMEBUFFER, target.frameBufferId);
                    GL11.glReadPixels(0, 0, target.width, target.height, GL11.GL_RGBA, GL11.GL_UNSIGNED_BYTE, pixels);
                    for (int y = 0; y < target.height; y++) {
                        for (int x = 0; x < target.width; x++) {
                            image.setPixelRGBA(x, target.height - 1 - y, pixels.get(y * target.width + x) | 0xff000000);
                        }
                    }
                } finally {
                    GL30.glBindFramebuffer(GL30.GL_READ_FRAMEBUFFER, previous);
                    MemoryUtil.memFree(pixels);
                }
                if (blank(image)) {
                    System.out.println("No visible frame for " + name);
                    return;
                }
            }
            image.writeToFile(Path.of(name + ".png"));
        }
    }

    private static boolean blank(com.mojang.blaze3d.platform.NativeImage image) {
        for (int y = 0; y < image.getHeight(); y += 37)
            for (int x = 0; x < image.getWidth(); x += 37)
                if ((image.getPixelRGBA(x, y) & 0xffffff) != 0) return false;
        return true;
    }

    private static void check(boolean condition, String message) {
        if (!condition) throw new IllegalStateException("SMOKE FAILED at tick " + tick + ": " + message);
    }

    private static void verifyPersistence(ServerLevel level, UUID id) {
        var entity = (ShipEntity) level.getEntity(id);
        check(entity != null && !entity.decorations().isEmpty(), "server decoration");
        var tag = entity.saveWithoutId(new CompoundTag());
        check(tag.getInt("StarshipFormat") == 1 && tag.getCompound("Decor").size() == 1, "format 1");
        var copy = Starship.DAYLIGHT.get().create(level);
        check(copy != null, "new ship");
        copy.load(tag);
        check(copy.decorations().equals(entity.decorations()) && copy.parked() && !copy.readOnly(), "NBT");
        check(copy.getPassengers().isEmpty(), "stale session");
        check(copy.pose().equals(entity.pose()), "ship pose");
        check(!copy.canSpawn(), "overlapping ship allowed");
        copy.setPos(copy.getX(), level.getMinBuildHeight(), copy.getZ());
        check(!copy.canSpawn(), "below-world spawn allowed");
        tag.putInt("StarshipFormat", 99);
        tag.putString("StarshipExtension", "future");
        copy.load(tag);
        check(copy.readOnly() && copy.decorations().isEmpty(), "unknown version");
        var preserved = copy.saveWithoutId(new CompoundTag());
        check(preserved.getInt("StarshipFormat") == 99
                && preserved.getString("StarshipExtension").equals("future")
                && preserved.getCompound("Decor").equals(tag.getCompound("Decor")), "preservation");
        System.out.println("DAYLIGHT NBT PASS");
    }

    private static int travel;
    private static int stops;
    private static int walkTicks;
    private static final Cell[] TARGETS = {new Cell(1, -7, -23), new Cell(1, -12, -11), new Cell(1, -19, -26)};

    /** Visit all decks on the normal vehicle. Exercise server rays, not injected decoration data. */
    private static void tour(Minecraft mc) throws IOException {
        var player = mc.player;
        var position = ship.cabinPosition(player);
        String status = " stop " + stops + " phase " + travel + " at " + position;
        check(player.getVehicle() == ship && ship.parked(), "lost transfer" + status);
        int level = stops < 3 ? stops + 1 : 5 - stops;
        int active = stops < 3 ? Keys.DOWN : Keys.UP;
        if (travel <= 14) {
            if (travel == 0) {
                check(ship.spec().onLift(position), "missed lift" + status);
                player.setXRot(9);
                player.setYRot(ship.getYRot());
            }
            PacketDistributor.sendToServer(new Controls(active));
        } else if (travel == 15) {
            PacketDistributor.sendToServer(new Controls(0));
        } else if (travel == 25) {
            var deck = ship.spec().decks().get(level);
            check(Math.abs(player.getY() - ship.getY() - deck.floor()) < .05, "floor" + status);
            check(deck.entry().equals(position), "arrival" + status);
            if (stops >= 3) {
                stops++;
                travel = 0;
                if (stops == 6) System.out.println("FOUR DECK TOUR PASS " + ship.decorations().keySet());
                return;
            }
            mc.gui.getChat().clearMessages(false);
            mc.options.hideGui = false;
        } else if (travel == 33) {
            shot(mc, "gungnir-pad-" + (level + 1));
            mc.options.hideGui = true;
        } else if (travel == 34 || travel == 102) {
            boolean returning = travel == 102;
            double goal = returning ? -16.3 : switch (stops) {
                case 0 -> -19.63;
                case 1 -> -13.36;
                default -> -22.27;
            };
            double delta = goal - position.z();
            int key = Math.abs(delta) < .22 ? 0 : delta > 0 ? Keys.FORWARD : Keys.BACK;
            PacketDistributor.sendToServer(new Controls(key));
            if (key != 0) {
                check(++walkTicks < 83, "walk" + status + " to " + goal);
                return;
            }
            walkTicks = 0;
        } else if (travel == 44) {
            var target = TARGETS[stops];
            double dx = target.x() - position.x(), dz = target.z() + .5 - position.z();
            player.setYRot(ship.getYRot() + (float) Math.toDegrees(Math.atan2(-dx, dz)));
            player.setXRot((float) Math.toDegrees(Math.atan2(player.getEyeHeight(), Math.hypot(dx, dz))));
            mc.options.hideGui = false;
        } else if (travel == 57) {
            shot(mc, "gungnir-before-placement-" + (level + 1));
            mc.options.hideGui = true;
            PacketDistributor.sendToServer(new Edit(true));
        } else if (travel == 73) {
            check(ship.decorations().containsKey(TARGETS[stops]), "missing decor" + status + ship.decorations());
            shot(mc, "gungnir-decor-" + (level + 1));
            if (stops == 2) {
                player.setYRot(ship.getYRot() + 180);
                player.setXRot(75);
            }
        } else if (travel == 87) {
            if (stops == 2) shot(mc, "gungnir-glass");
            player.setYRot(ship.getYRot());
            player.setXRot(5);
        } else if (travel == 114) {
            check(ship.spec().onLift(position), "walk back" + status);
            stops++;
            travel = 0;
            return;
        }
        travel++;
    }

    private static void fourDeckSave(ServerLevel world, UUID id) {
        var entity = (ShipEntity) world.getEntity(id);
        var copy = Starship.GUNGNIR.get().create(world);
        check(entity != null && copy != null, "ship save instances");
        var tag = entity.saveWithoutId(new CompoundTag());
        copy.load(tag);
        check(copy.decorations().size() == 4 && copy.decorations().equals(entity.decorations()), "four deck NBT");
        check(!copy.readOnly() && copy.parked() && copy.getPassengers().isEmpty(), "invalid live state after load");
        System.out.println("GUNGNIR NBT PASS");
    }

    private static void createWorld(Minecraft mc) {
        mc.options.pauseOnLostFocus = false;
        mc.options.renderDistance().set(System.getProperty("starship.g0", "").contains("-shade-") ? 12 : 10);
        mc.options.hideGui = true;
        testWorld = ("decklab".equals(System.getProperty("starship.g0"))
                ? "Starship - Deck Lab " : "FlightTest-") + System.currentTimeMillis();
        var settings = new LevelSettings(testWorld, GameType.CREATIVE, false, Difficulty.PEACEFUL,
                !System.getProperty("starship.g0", "").startsWith("g1-daylight"), new GameRules(), WorldDataConfiguration.DEFAULT);
        mc.createWorldOpenFlows().createFreshLevel(testWorld, settings, new WorldOptions(7, false, false),
                registries -> registries.registryOrThrow(Registries.WORLD_PRESET).getHolderOrThrow(
                        ("formation".equals(System.getProperty("starship.g0"))
                                || "g5-terrain".equals(System.getProperty("starship.g0"))
                                || System.getProperty("starship.g0", "").startsWith("g51")) ? WorldPresets.NORMAL : WorldPresets.FLAT)
                        .value().createWorldDimensions(), mc.screen);
    }

    private static boolean hidden;

    @SubscribeEvent public static void before(ClientTickEvent.Pre event) {
        if (System.getProperty("starship.g0", "").startsWith("g51")) HighFlightSmoke.pumpKeys(Minecraft.getInstance());
        if (MiningSmoke.held()) MiningSmoke.syntheticFocus(Minecraft.getInstance(), true);
    }

    @SubscribeEvent(priority = net.neoforged.bus.api.EventPriority.LOWEST)
    public static void after(ClientTickEvent.Post event) throws IOException {
        if (!Boolean.getBoolean("starship.smoke")) return;
        var mc = Minecraft.getInstance();
        if (!hidden && !Boolean.getBoolean("starship.showSmoke")) {
            org.lwjgl.glfw.GLFW.glfwHideWindow(mc.getWindow().getWindow());
            hidden = true;
        }
        if (MiningSmoke.held()) MiningSmoke.syntheticFocus(mc, false);
        // Automated input owns the camera only in this isolated Gradle test instance.
        if (mc.screen == null && mc.mouseHandler.isMouseGrabbed()) mc.mouseHandler.releaseMouse();
        boolean cabinTest = !System.getProperty("starship.g0", "").isEmpty();
        String scenario = System.getProperty("starship.g0", "");
        // A hidden Win32 window can start with a zero-sized framebuffer. Minecraft clamps it to 1x1.
        // Restore only the isolated test surface before the first screen, keeping all bounds checks.
        var window = mc.getWindow();
        if (hidden && scenario.startsWith("g5") && (window.getWidth() == 1 || window.getHeight() == 1)) {
            int width = scenario.equals("g5-ui-small") ? 960 : 1280;
            window.setWindowed(width, 720);
            if (window.getWidth() == 1 || window.getHeight() == 1) {
                window.setWidth(width);
                window.setHeight(720);
                mc.resizeDisplay();
            }
            System.out.println("Restored hidden test framebuffer " + window.getWidth() + "x" + window.getHeight());
        }
        boolean dock = scenario.startsWith("dock");
        boolean residentReload = scenario.equals("residents-reload");
        boolean seatReload = scenario.equals("seats-reload");
        boolean fluidReload = scenario.equals("fluids-reload");
        boolean cargoReload = scenario.equals("cargo-reload");
        boolean daylightReload = scenario.equals("g1-daylight-reload");
        boolean navigation = scenario.equals("g5") || scenario.startsWith("g5-") || scenario.startsWith("g51");
        boolean navReload = (scenario.startsWith("g51") && scenario.endsWith("-reload")) || scenario.equals("g5-reload") || scenario.equals("g5-stress-reload");
        boolean g1Reload = scenario.equals("g1-reload") || daylightReload || navReload;
        boolean dockReload = scenario.equals("dock-rejoin");
        boolean hangar = scenario.equals("hangar") || scenario.equals("hangar-reload");
        boolean hangarReload = scenario.equals("hangar-reload");
        boolean freedom = scenario.startsWith("freedom") || scenario.startsWith("unlisted");
        boolean freedomReload = freedom && scenario.endsWith("-reload");
        boolean machineReload = "machines-reload".equals(System.getProperty("starship.g0"));
        if (CrewClient.enabled()) {
            CrewClient.step(mc);
            return;
        }
        if ("observer".equals(System.getProperty("starship.g0"))) {
            PairSmoke.observer(mc);
            return;
        }
        check(++elapsed < (cabinTest ? 48000 : 3400), "timed out " + mc.screen);
        if (testWorld == null && mc.screen instanceof TitleScreen && mc.getOverlay() == null) {
            if (g1Reload || residentReload || seatReload || fluidReload || cargoReload || dockReload || hangarReload || freedomReload || machineReload || scenario.equals("reload")) {
                testWorld = navReload ? NavigationSmoke.reopen(mc) : daylightReload ? DaylightSmoke.reopen(mc) : g1Reload ? GungnirSmoke.reopen(mc) : residentReload ? ResidentSmoke.reopen(mc) : seatReload ? SeatSmoke.reopen(mc) : fluidReload ? FluidSmoke.reopen(mc) : cargoReload ? CargoSmoke.reopen(mc) : dockReload ? DockSmoke.reopen(mc) : hangarReload ? HangarSmoke.reopen(mc) : freedomReload ? FreedomSmoke.reopen(mc)
                        : machineReload ? MachineSmoke.reopen(mc) : CabinSmoke.reopen(mc);
                return;
            }
            createWorld(mc);
            return;
        }
        var p = mc.player;
        if ((g1Reload || residentReload || seatReload || fluidReload || cargoReload || dockReload || hangarReload || freedomReload || machineReload || scenario.equals("reload")) && testWorld != null && p == null) {
            check(elapsed < 1500, "test reload timed out on " + mc.screen);
            if (elapsed % 100 == 0) System.out.println("G0 reload screen " + mc.screen);
            // Only the fresh, named fixture in build/smoke. Exercise vanilla's non-destructive backup path.
            if (mc.screen instanceof BackupConfirmScreen prompt && testWorld.matches("FlightTest-[0-9]+")
                    && prompt.getTitle().getString().equals(Component.translatable("selectWorld.backupQuestion.experimental").getString())) {
                String backup = Component.translatable("selectWorld.backupJoinConfirmButton").getString();
                for (var child : prompt.children()) {
                    if (child instanceof Button button && button.active && button.getMessage().getString().equals(backup)) {
                        System.out.println("G0 backing up test fixture before reload " + testWorld);
                        button.onPress();
                        return;
                    }
                }
            }
        }
        boolean panel = "panel".equals(scenario) || "g1".equals(scenario) || "g1-iris".equals(scenario)
                || scenario.startsWith("g1-daylight");
        if (testWorld == null || p == null || mc.level == null || mc.getOverlay() != null
                || (mc.screen != null && !(panel && mc.screen.getClass().getSimpleName().equals("CabinPanel"))
                && !(navigation && scenario.endsWith("-impact") && mc.screen instanceof net.minecraft.client.gui.screens.DeathScreen)
                && !(navigation && (mc.screen.getClass().getSimpleName().equals("NavigationScreen")
                || mc.screen.getClass().getSimpleName().equals("CabinPanel")))
                && !(cabinTest && mc.screen instanceof net.minecraft.client.gui.screens.inventory.AbstractContainerScreen))) return;
        var server = mc.getSingleplayerServer();
        check(server != null && testWorld.equals(server.getWorldData().getLevelName()), "unexpected world");

        if (cabinTest) {
            if (scenario.startsWith("g1-light")) {
                try {
                    CrewLightSmoke.step(mc, ++tick, scenario);
                } catch (RuntimeException failure) {
                    failure.printStackTrace();
                    Files.writeString(Path.of("result.txt"), "FAIL " + failure);
                    mc.stop();
                }
                return;
            }
            if (navigation) {
                try {
                    NavigationSmoke.step(mc, ++tick, scenario, testWorld);
                } catch (RuntimeException failure) {
                    if (!scenario.startsWith("g51")) throw failure;
                    failure.printStackTrace();
                    Files.writeString(Path.of("result.txt"), "FAIL " + failure);
                    mc.stop();
                }
                return;
            }
            if (scenario.startsWith("g1-daylight")) {
                DaylightSmoke.step(mc, ++tick, daylightReload, testWorld);
                return;
            }
            if (scenario.equals("g1-transit")) {
                GungnirTransitSmoke.step(mc, ++tick);
                return;
            }
            if (scenario.equals("g1-rain") || scenario.equals("g1-rain-iris")) {
                GungnirRainSmoke.step(mc, ++tick);
                return;
            }
            if (scenario.equals("g1") || scenario.equals("g1-iris") || g1Reload) {
                GungnirSmoke.step(mc, ++tick, g1Reload, testWorld);
                return;
            }
            if ("decklab".equals(scenario)) {
                DeckLab.step(mc, ++tick);
                return;
            }
            if ("lifecycle".equals(scenario)) {
                LifecycleSmoke.step(mc, ++tick);
                return;
            }
            if ("return".equals(scenario)) {
                ReturnSmoke.step(mc, ++tick);
                return;
            }
            if ("footing".equals(scenario)) {
                FootingSmoke.step(mc, ++tick);
                return;
            }
            if ("catchup".equals(scenario)) {
                CatchupSmoke.step(mc, ++tick);
                return;
            }
            if ("formation".equals(scenario)) {
                FormationSmoke.step(mc, ++tick);
                return;
            }
            if ("pool".equals(scenario)) {
                PoolSmoke.step(mc, ++tick);
                return;
            }
            if ("fluids".equals(scenario) || fluidReload) {
                FluidSmoke.step(mc, ++tick, fluidReload, testWorld);
                return;
            }
            if ("mechanics".equals(scenario)) {
                MechanicalSmoke.step(mc, ++tick);
                return;
            }
            if ("cargo".equals(scenario) || cargoReload) {
                CargoSmoke.step(mc, cargoReload);
                return;
            }
            if ("passage".equals(scenario)) {
                PassageSmoke.step(mc, ++tick);
                return;
            }
            if ("crowd".equals(scenario)) {
                CrowdSmoke.step(mc, ++tick);
                return;
            }
            if ("residents".equals(scenario) || residentReload) {
                ResidentSmoke.step(mc, ++tick, residentReload, testWorld);
                return;
            }
            if ("spill".equals(scenario)) {
                SpillSmoke.step(mc, ++tick);
                return;
            }
            if ("seats".equals(scenario) || seatReload) {
                SeatSmoke.step(mc, ++tick, seatReload);
                return;
            }
            if ("mining".equals(scenario) || "modmining".equals(scenario)) {
                MiningSmoke.step(mc, ++tick, scenario.equals("modmining"));
                return;
            }
            if (dock) {
                DockSmoke.step(mc, ++tick, scenario);
                return;
            }
            if (hangar) {
                HangarSmoke.step(mc, ++tick, hangarReload);
                return;
            }
            if (freedom) {
                FreedomSmoke.step(mc, ++tick, scenario.startsWith("unlisted"), freedomReload);
                return;
            }
            if (panel) {
                PanelSmoke.step(mc, ++tick);
                return;
            }
            if ("pace".equals(System.getProperty("starship.g0"))) {
                PaceSmoke.step(mc, ++tick);
                return;
            }
            if ("power".equals(System.getProperty("starship.g0"))) {
                PowerSmoke.step(mc, ++tick);
                return;
            }
            if (machineReload) {
                MachineSmoke.restored(mc, ++tick);
                return;
            }
            if ("machines".equals(System.getProperty("starship.g0"))) {
                MachineSmoke.step(mc, ++tick);
                return;
            }
            if ("workshop".equals(System.getProperty("starship.g0"))) {
                WorkshopSmoke.step(mc, ++tick);
                return;
            }
            if ("walkthrough".equals(System.getProperty("starship.g0"))) {
                WalkthroughSmoke.step(mc, ++tick);
                return;
            }
            if ("course".equals(System.getProperty("starship.g0"))) {
                CourseSmoke.step(mc, ++tick);
                return;
            }
            if ("controls".equals(scenario)) {
                ControlsSmoke.step(mc, ++tick);
                return;
            }
            if ("motion".equals(System.getProperty("starship.g0"))) {
                MotionSmoke.step(mc, ++tick);
                return;
            }
            if ("edges".equals(System.getProperty("starship.g0"))) {
                EdgeSmoke.step(mc, ++tick);
                return;
            }
            if ("host".equals(System.getProperty("starship.g0"))) {
                PairSmoke.host(mc);
                return;
            }
            if ("reload".equals(System.getProperty("starship.g0"))) {
                CabinSmoke.restored(mc, ++tick);
                return;
            }
            if ("profile".equals(System.getProperty("starship.g0"))) {
                ProfileSmoke.step(mc, ++tick);
                return;
            }
            CabinSmoke.step(mc, ++tick);
            return;
        }
        if (ModelReview.enabled()) {
            ModelReview.step(mc, ++tick);
            return;
        }

        if (tick == 1029 && stops < 6) {
            tour(mc);
            return;
        }
        switch (++tick) {
            case 15 -> {
                p.connection.sendCommand("time set 1000");
                p.connection.sendCommand("tp @s 0 -51 0 0 0");
                p.getAbilities().flying = true;
                p.onUpdateAbilities();
            }
            case 60 -> {
                p.getAbilities().flying = true;
                p.onUpdateAbilities();
                p.connection.sendCommand("tp @s 0 -51 0 0 0");
            }
            case 70 -> {
                Samples.begin();
                p.connection.sendCommand("starship spawn");
            }
            case 90 -> {
                var found = mc.level.getEntitiesOfClass(ShipEntity.class, p.getBoundingBox().inflate(64));
                check(found.size() == 1, "spawn " + found.size());
                ship = found.getFirst();
                var v = ship.position();
                mc.options.fov().set(55);
                p.connection.sendCommand("tp @s " + (v.x - 17) + " " + (v.y + 6) + " " + (v.z + 19) + " -152 15");
            }
            case 132 -> {
                shot(mc, "exterior");
                p.connection.sendCommand("item replace entity @s weapon.mainhand with minecraft:bookshelf");
                p.connection.sendCommand("starship cabin");
            }
            case 145 -> {
                p.setYRot(ship.getYRot());
                p.setXRot(5);
                mc.options.fov().set(74);
            }
            case 157 -> {
                check(p.getVehicle() == ship && ship.parked(), "cabin");
                shot(mc, "aisle");
                mc.options.fov().set(78);
                p.setXRot(33);
                p.setYRot(ship.getYRot() - 28);
            }
            case 165, 194 -> PacketDistributor.sendToServer(new Edit(true));
            case 176 -> {
                check(ship.decorations().size() == 1 && ship.decorations().containsKey(new Cell(1, 0, -9)),
                        "grid placement " + ship.decorations().keySet());
                shot(mc, "shelf");
                PacketDistributor.sendToServer(new Edit(false));
            }
            case 186 -> check(ship.decorations().isEmpty(), "removal");
            case 204 -> {
                check(ship.decorations().size() == 1, "replace");
                p.connection.sendCommand("starship pilot");
            }
            case 225 -> {
                check(p.getVehicle() == ship && ship.isPilot(p), "pilot");
                shot(mc, "helm");
                takeoff = ship.pose();
            }
            case 285 -> {
                // Loading a fresh level may reset creative flight before spawn. Compare with the
                // observed takeoff pose, independent of the initial elevation of the player.
                var now = ship.pose();
                System.out.println("FLIGHT " + takeoff + " -> " + now);
                check(now.x() < takeoff.x() - 6, "forward motion");
                check(now.yaw() > takeoff.yaw() + 5, "turn");
                check(now.y() > takeoff.y() + 3, "ascent");
                check(ship.decorations().size() == 1, "cargo");
                p.connection.sendCommand("starship cabin");
            }
            case 316 -> {
                check(p.getVehicle() == ship && ship.parked(), "cabin");
                shot(mc, "interior");
                walkStart = p.getX();
                var id = ship.getUUID();
                server.submit(() -> verifyPersistence(server.overworld(), id)).join();
            }
            case 361 -> {
                check(p.getX() < walkStart - 2, "walk");
                System.out.println("CABIN dx=" + (p.getX() - walkStart));
                shot(mc, "walking");
                p.setYRot(ship.getYRot() - 144);
                p.setXRot(8);
                mc.options.fov().set(54);
            }
            case 371 -> {
                shot(mc, "booth");
                p.connection.sendCommand("starship pilot");
            }
            case 390 -> {
                check(ship.isPilot(p), "pilot before cruise");
                departure = ship.pose();
                vessel = ship.getUUID();
                p.connection.sendCommand("starship cruise");
            }
            case 410 -> {
                check(ship.cruiseStatus() != null && ship.cruiseStatus().remaining() < 4096, "cruise advance");
                check(server.submit(() -> ArrivalTickets.reservedColumns(server)).join() > 0, "reserved no columns");
                check(ship.position().distanceToSqr(departure.x(), departure.y(), departure.z()) < .01, "anchor");
                PacketDistributor.sendToServer(new Controls(Keys.BRAKE));
            }
            case 430 -> {
                check(ship.cruiseStatus() == null && ship.isPilot(p), "cruise brake");
                check(server.submit(() -> ArrivalTickets.reservedColumns(server)).join() == 0, "brake leaked lease");
                var obstacle = BlockPos.containing(1536, departure.y(), 0);
                server.submit(() -> server.overworld().setBlockAndUpdate(obstacle, Blocks.STONE.defaultBlockState())).join();
                p.connection.sendCommand("starship cruise to 1536 0");
            }
            case 445 -> check(ship.cruiseStatus() != null, "blocked leg not started");
            case 480 -> {
                if (ship.cruiseStatus() != null) {
                    check(++arrivalWait < 300, "blocked leg not resolved");
                    tick--;
                    return;
                }
                check(ship.position().distanceToSqr(departure.x(), departure.y(), departure.z()) < .01,
                        "obstructed destination accepted");
                System.out.println("CRUISE CANCEL AND OBSTRUCTION PASS");
                check(server.submit(() -> ArrivalTickets.reservedColumns(server)).join() == 0, "obstacle leaked lease");
                mc.options.hideGui = false;
                mc.options.fov().set(78);
                p.connection.sendCommand("item replace entity @s weapon.mainhand with minecraft:air");
                p.connection.sendCommand("starship cruise to 16384 -2048");
            }
            case 550 -> mc.gui.getChat().clearMessages(false);
            case 600 -> {
                check(ship.cruiseStatus() != null && ship.cruiseStatus().phase() == Voyage.Phase.CRUISING, "cruise HUD");
                check(ship.position().distanceToSqr(departure.x(), departure.y(), departure.z()) < .01, "cruise drift");
                shot(mc, "cruise");
                arrivalWait = 0;
            }
            case 740 -> {
                if (!(p.getVehicle() instanceof ShipEntity arrived) || arrived.cruiseStatus() != null) {
                    check(++arrivalWait < 500, "arrival timeout " + p.getVehicle() + " at " + p.position()
                            + " status=" + (p.getVehicle() instanceof ShipEntity s ? s.cruiseStatus() : null));
                    tick--;
                    return;
                }
                ship = arrived;
                check(vessel.equals(ship.getUUID()) && ship.isPilot(p), "lost pilot or replaced ship");
                check(ship.position().distanceToSqr(16384, departure.y(), -2048) < .01, "wrong arrival " + ship.pose());
                check(p.distanceToSqr(ship) < 400 && ship.decorations().size() == 1, "lost cargo or rider");
                check(server.submit(() -> ArrivalTickets.reservedColumns(server)).join() == 0, "arrival leaked lease");
                server.submit(() -> verifyPersistence(server.overworld(), vessel)).join();
                System.out.println("CRUISE ARRIVAL PASS " + ship.pose() + " wait=" + arrivalWait);
            }
            case 765 -> {
                shot(mc, "arrival");
                p.connection.sendCommand("starship cruise 8192");
            }
            case 780 -> {
                check(ship.cruiseStatus() != null, "return leg");
                p.connection.sendCommand("ride @s dismount");
            }
            case 800 -> {
                check(p.getVehicle() == null, "dismount");
                check(ship.cruiseStatus() == null && ship.parked(), "cruise after pilot left");
                check(server.submit(() -> ArrivalTickets.reservedColumns(server)).join() == 0, "dismount leaked lease");
                p.connection.sendCommand("starship remove");
            }
            case 825 -> {
                check(ship.isRemoved(), "remove");
                mc.options.hideGui = true;
                p.getAbilities().flying = true;
                p.onUpdateAbilities();
                p.connection.sendCommand("tp @s 16384 75 -2048 0 0");
            }
            case 867 -> p.connection.sendCommand("starship spawn gungnir");
            case 895 -> {
                var found = mc.level.getEntitiesOfClass(ShipEntity.class, p.getBoundingBox().inflate(64));
                check(found.size() == 1 && found.getFirst().getType() == Starship.GUNGNIR.get(), "Gungnir spawn");
                ship = found.getFirst();
                var v = ship.position();
                mc.options.fov().set(35);
                p.connection.sendCommand("tp @s " + (v.x - 70) + " " + (v.y + 32) + " " + (v.z + 76) + " -146 18");
            }
            case 950 -> {
                shot(mc, "gungnir");
                var v = ship.position();
                p.connection.sendCommand("tp @s " + v.x + " " + (v.y + 8) + " " + (v.z + 34) + " 180 9");
                p.connection.sendCommand("item replace entity @s weapon.mainhand with minecraft:bookshelf");
            }
            case 975 -> {
                p.connection.sendCommand("starship cabin");
                mc.options.fov().set(77);
            }
            case 995 -> {
                check(p.getVehicle() == ship && ship.parked(), "Gungnir bridge");
                check(Math.abs(p.getY() - ship.getY() - 8.5) < .05, "Gungnir floor height");
                p.setXRot(6);
            }
            case 1005 -> {
                shot(mc, "gungnir-bridge");
                p.setXRot(36);
                p.setYRot(ship.getYRot() - 30);
            }
            case 1015 -> PacketDistributor.sendToServer(new Edit(true));
            case 1030 -> {
                check(ship.decorations().size() == 4, "Gungnir decoration " + ship.decorations());
                server.submit(() -> fourDeckSave(server.overworld(), ship.getUUID())).join();
                p.connection.sendCommand("starship pilot");
                p.connection.sendCommand("item replace entity @s weapon.mainhand with minecraft:air");
            }
            case 1050 -> {
                check(ship.isPilot(p), "Gungnir helm");
                takeoff = ship.pose();
                p.setXRot(9);
            }
            case 1060 -> shot(mc, "gungnir-helm");
            case 1092 -> shot(mc, "gungnir-turn");
            case 1105 -> {
                check(ship.pose().x() < takeoff.x() - 4, "Gungnir flight");
                check(ship.pose().yaw() > takeoff.yaw() + 3, "Gungnir turn");
                vessel = ship.getUUID();
                arrivalWait = 0;
                p.connection.sendCommand("starship cruise to 20480 -2048");
            }
            case 1125 -> check(ship.cruiseStatus() != null, "Gungnir cruise start");
            case 1150 -> {
                if (ship.cruiseStatus() != null) shot(mc, "gungnir-warp");
            }
            case 1200 -> {
                if (!(p.getVehicle() instanceof ShipEntity arrived) || arrived.cruiseStatus() != null) {
                    check(++arrivalWait < 780, "Gungnir arrival timeout");
                    tick--;
                    return;
                }
                ship = arrived;
                check(vessel.equals(ship.getUUID()) && ship.isPilot(p), "Gungnir identity and pilot");
                check(ship.position().distanceToSqr(20480, takeoff.y(), -2048) < .01, "Gungnir arrival " + ship.pose());
                check(ship.decorations().size() == 4, "Gungnir cargo");
                check(server.submit(() -> ArrivalTickets.reservedColumns(server)).join() == 0, "Gungnir lease");
                System.out.println("GUNGNIR FLIGHT AND CRUISE PASS " + ship.pose());
                p.connection.sendCommand("ride @s dismount");
            }
            case 1220 -> p.connection.sendCommand("starship remove");
            case 1245 -> {
                check(ship.isRemoved(), "Gungnir removal");
                if (!SchematicSmoke.available()) break;
                server.submit(() -> {
                    SchematicSmoke.check(server.overworld(), 480, null);
                    SchematicSmoke.check(server.overworld(), 120, new BlockPos(20480, 93, -2048));
                }).join();
                p.getAbilities().flying = true;
                p.onUpdateAbilities();
                mc.options.fov().set(35);
                p.connection.sendCommand("tp @s 20410 125 -1972 -146 18");
            }
            case 1345 -> {
                Samples.finish(mc, "legacy-two-ship-tour");
                if (SchematicSmoke.available()) shot(mc, "gungnir-schematic");
                Files.writeString(Path.of("result.txt"), "PASS spawn, render, board, edit, pilot, flight, turn, "
                        + "ascent, cabin, NBT, spawn checks, unknown version, walk, cruise cancel, blocked approach, "
                        + "long cruise, pilot and cargo after arrival, dismount cancellation, lease release, remove, "
                        + "Gungnir four decks, lift, glass, decor, NBT, helm, flight, turn, cruise, arrival, cargo and removal");
                System.out.println("DAYLIGHT AND GUNGNIR SMOKE PASS");
                mc.stop();
            }
        }
        if ((tick >= 226 && tick < 273) || (tick >= 318 && tick < 354)) {
            int keys = Keys.FORWARD | (tick < 253 ? Keys.UP | Keys.RIGHT : 0);
            PacketDistributor.sendToServer(new Controls(keys));
        }
        if (tick == 273) PacketDistributor.sendToServer(new Controls(Keys.BRAKE));
        if (tick >= 1061 && tick < 1095) PacketDistributor.sendToServer(new Controls(Keys.FORWARD | Keys.RIGHT));
        if (tick == 1095) PacketDistributor.sendToServer(new Controls(Keys.BRAKE));
    }

    private ClientSmoke() {}
}
