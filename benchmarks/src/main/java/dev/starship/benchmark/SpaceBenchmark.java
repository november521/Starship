package dev.starship.benchmark;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.util.Arrays;
import java.util.Locale;
import net.minecraft.client.Minecraft;
import net.minecraft.client.Screenshot;
import net.minecraft.client.gui.screens.TitleScreen;
import net.minecraft.core.registries.Registries;
import net.minecraft.world.Difficulty;
import net.minecraft.world.level.GameRules;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.LevelSettings;
import net.minecraft.world.level.WorldDataConfiguration;
import net.minecraft.world.level.levelgen.WorldOptions;
import net.minecraft.world.level.levelgen.presets.WorldPresets;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.fml.common.Mod;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import net.neoforged.neoforge.client.event.RenderFrameEvent;
import net.neoforged.neoforge.event.entity.player.PlayerEvent;
import net.neoforged.neoforge.event.entity.player.PlayerInteractEvent;
import net.neoforged.neoforge.event.level.BlockEvent;
import net.neoforged.neoforge.event.tick.ServerTickEvent;

@Mod("spacebenchmark")
@EventBusSubscriber(modid = "spacebenchmark", value = Dist.CLIENT)
public final class SpaceBenchmark {
    private static final Chamber chamber = new Chamber();
    private static final boolean CARGO = Boolean.getBoolean("spacebenchmark.cargo");
    private static final boolean MECHANICS = Boolean.getBoolean("spacebenchmark.mechanics");
    private static final boolean FIXED = Boolean.getBoolean("spacebenchmark.fixedTicks");
    private static final boolean MATERIAL = Boolean.getBoolean("spacebenchmark.material");
    private static final boolean FACTORY = Boolean.getBoolean("spacebenchmark.factory");
    private static final boolean MESH = !System.getProperty("spacebenchmark.mesh", "none").equals("none");
    private static RoomExperiment experiment;
    private static volatile String result;
    private static final boolean DIG = Boolean.getBoolean("spacebenchmark.dig");
    private static final boolean QUICK = Boolean.getBoolean("spacebenchmark.quick");
    static final int WARM = QUICK ? 120 : 400;
    static final int WINDOW = QUICK ? 100 : 500;
    static final int RUNS = QUICK ? 1 : 3;
    private static final long[] ticks = new long[WINDOW + 1000], frames = new long[100000];
    private static volatile boolean recording;
    private static int nt, nf, elapsed, time;
    private static double minCameraZ = Double.POSITIVE_INFINITY, maxCameraZ = Double.NEGATIVE_INFINITY;
    private static long start, last;
    private static String world;
    private static boolean hidden;
    private static boolean screenshot;
    private static volatile int stage = -1;
    static final String[] STAGES = {"static", "line", "rotate", "edit"};

    @SubscribeEvent public static void beforeTick(ServerTickEvent.Pre event) {
        if (FIXED) {
            ClockedComparison.before(event.getServer().overworld(), chamber);
            return;
        }
        start = recording ? System.nanoTime() : 0;
        if (experiment instanceof FactoryComparison production && result == null)
            production.move(event.getServer().overworld(), chamber);
        if (stage >= 0) chamber.step(event.getServer().overworld(), stage);
    }

    @SubscribeEvent public static void afterTick(ServerTickEvent.Post event) {
        if (FIXED) {
            ClockedComparison.after(event.getServer().overworld(), chamber);
            return;
        }
        if (experiment != null && result == null)
            result = experiment.step(event.getServer().overworld(), chamber);
        if (stage == 1) chamber.sampleShift();
        if (stage == 2) chamber.sampleAngle();
        if (recording && start != 0 && nt < ticks.length) ticks[nt++] = System.nanoTime() - start;
    }

    @SubscribeEvent public static void frame(RenderFrameEvent.Post event) throws IOException {
        if (FIXED) {
            ClockedComparison.frame();
            return;
        }
        if (MESH) MeshComparison.capture();
        if (MATERIAL) MaterialComparison.frame();
        if (screenshot) {
            var mc = Minecraft.getInstance();
            try (var image = Screenshot.takeScreenshot(mc.getMainRenderTarget())) {
                String label = FACTORY && time > 180 ? "factory-" + time : STAGES[Math.max(0, stage)];
                image.writeToFile(Path.of(label + ".png"));
            }
            screenshot = false;
        }
        if (!recording) return;
        long now = System.nanoTime();
        if (last != 0 && nf < frames.length) frames[nf++] = now - last;
        last = now;
    }

    private static double p(long[] sorted, int n, double percent) {
        return sorted[(int) Math.ceil(n * percent / 100.0) - 1] / 1e6;
    }

    private static void finish(Minecraft mc, int run) throws IOException {
        recording = false;
        mc.getSingleplayerServer().submit(() -> {}).join();
        save(STAGES[stage], run, nt, nf, ticks, frames);
    }

    static void save(String phase, int run, int nt, int nf, long[] ticks, long[] frames) throws IOException {
        if (nt < WINDOW / 2 || nf < 10) throw new IllegalStateException("Insufficient data " + nt + " " + nf);
        StringBuilder raw = new StringBuilder("server_tick_ns,frame_ns\n");
        for (int i = 0; i < Math.max(nt, nf); i++)
            raw.append(i < nt ? Long.toString(ticks[i]) : "").append(',').append(i < nf ? Long.toString(frames[i]) : "").append('\n');
        Files.writeString(Path.of(phase + "-" + run + ".csv"), raw);
        Arrays.sort(ticks, 0, nt);
        Arrays.sort(frames, 0, nf);
        String line = String.format(Locale.ROOT,
                "%s run=%d ticks=%d frameCount=%d tick50=%.4f tick95=%.4f tick99=%.4f frame50=%.4f frame95=%.4f frame99=%.4f frame999=%.4f worstFrame=%.4f%n",
                Chamber.ENGINE + "-" + phase, run, nt, nf, p(ticks, nt, 50), p(ticks, nt, 95), p(ticks, nt, 99),
                p(frames, nf, 50), p(frames, nf, 95), p(frames, nf, 99), p(frames, nf, 99.9), p(frames, nf, 100));
        System.out.print(line);
        Files.writeString(Path.of("measurements.txt"), line, StandardOpenOption.APPEND);
    }

    @SubscribeEvent public static void speed(PlayerEvent.BreakSpeed event) {
        if (!DIG) return;
        var player = event.getEntity();
        System.out.println("DigSpeed " + player.tickCount + " side=" + (player.level().isClientSide ? "client" : "server")
                + " onGround=" + player.onGround() + " speed=" + event.getNewSpeed() + " at=" + event.getPosition());
    }

    @SubscribeEvent public static void action(PlayerInteractEvent.LeftClickBlock event) {
        if (!DIG) return;
        System.out.println("DigAction " + event.getEntity().tickCount + " side=" + event.getSide()
                + " action=" + event.getAction() + " at=" + event.getPos());
    }

    @SubscribeEvent public static void broken(BlockEvent.BreakEvent event) {
        if (DIG) System.out.println("DigEvent " + event.getPlayer().tickCount + " at=" + event.getPos());
    }

    @SubscribeEvent public static void beforeInput(ClientTickEvent.Pre event) {
        if (DIG) MiningComparison.before(Minecraft.getInstance());
    }

    @SubscribeEvent public static void tick(ClientTickEvent.Post event) throws IOException {
        if (DIG && time >= 180) MiningComparison.syntheticFocus(Minecraft.getInstance(), false);
        if (++elapsed > 12000) throw new IllegalStateException("Measurement timeout");
        var mc = Minecraft.getInstance();
        if (!hidden && !Boolean.getBoolean("spacebenchmark.show")) {
            if (mc.mouseHandler.isMouseGrabbed()) mc.mouseHandler.releaseMouse();
            org.lwjgl.glfw.GLFW.glfwHideWindow(mc.getWindow().getWindow());
            hidden = true;
        }
        if (world == null && mc.screen instanceof TitleScreen && mc.getOverlay() == null) {
            var window = mc.getWindow();
            var info = "hidden=" + hidden + "\n" + "version=" + net.minecraft.SharedConstants.getCurrentVersion().getName()
                    + "\njava=" + System.getProperty("java.version") + " " + System.getProperty("java.vm.name")
                    + "\nmaxHeap=" + Runtime.getRuntime().maxMemory()
                    + "\ngpu=" + org.lwjgl.opengl.GL11.glGetString(org.lwjgl.opengl.GL11.GL_RENDERER)
                    + "\ndriver=" + org.lwjgl.opengl.GL11.glGetString(org.lwjgl.opengl.GL11.GL_VERSION)
                    + "\nresolution=" + window.getWidth() + "x" + window.getHeight()
                    + "\nview=" + mc.options.renderDistance().get() + "\nsimulation=" + mc.options.simulationDistance().get()
                    + "\nvsync=" + mc.options.enableVsync().get() + "\ncap=" + mc.options.framerateLimit().get()
                    + (FIXED ? "\nclock=server" : "")
                    + "\nwarm=" + WARM + "\nwindow=" + WINDOW + "\nruns=" + RUNS + "\n";
            Files.writeString(Path.of("environment.txt"), info);
            world = "Benchmark-" + System.currentTimeMillis();
            mc.options.pauseOnLostFocus = false;
            var settings = new LevelSettings(world, GameType.CREATIVE, false, Difficulty.PEACEFUL, true,
                    new GameRules(), WorldDataConfiguration.DEFAULT);
            mc.createWorldOpenFlows().createFreshLevel(world, settings, new WorldOptions(7, false, false),
                    registries -> registries.registryOrThrow(Registries.WORLD_PRESET).getHolderOrThrow(WorldPresets.FLAT)
                            .value().createWorldDimensions(), mc.screen);
            return;
        }
        if (world == null || mc.screen != null || mc.getOverlay() != null || mc.level == null || mc.player == null) return;
        if (mc.mouseHandler.isMouseGrabbed()) mc.mouseHandler.releaseMouse();
        var p = mc.player;
        var server = mc.getSingleplayerServer();
        if (server == null || !world.equals(server.getWorldData().getLevelName())) throw new IllegalStateException("Foreign world");
        switch (++time) {
            case 15 -> p.connection.sendCommand("tp @s 0.5 -60 0 0 0");
            case 35 -> p.connection.sendCommand(Chamber.ENGINE.equals("starship") ? "starship g0 hangar" : "tp @s 0.5 -60 -42 0 0");
            case 75 -> {
                var id = p.getUUID();
                server.submit(() -> {
                    try { chamber.assemble(server.overworld(), id); }
                    catch (Exception error) { throw new IllegalStateException(error); }
                }).join();
            }
            case 108 -> {
                if (!Chamber.ENGINE.equals("starship")) p.connection.sendCommand("tp @s 0.5 -59 -1.5 0 0");
                mc.options.hideGui = true;
            }
            case 160 -> {
                if (Chamber.ENGINE.equals("sable")) {
                    try {
                        Object dispatcher = Class.forName("dev.ryanhcode.sable.sublevel.render.SubLevelRenderer")
                                .getMethod("getDispatcher").invoke(null);
                        Files.writeString(Path.of("renderer.txt"), dispatcher.getClass().getName() + "\n");
                    } catch (ReflectiveOperationException error) {
                        throw new IllegalStateException("Unable to identify active Sable renderer", error);
                    }
                }
                p.setYRot(0);
                p.setXRot(0);
                screenshot = !FIXED;
            }
        }
        if (time < 180) return;
        if (FIXED) {
            ClockedComparison.tick(mc, time - 180);
            return;
        }
        if (MATERIAL) {
            MaterialComparison.tick(mc, chamber, time - 180);
            return;
        }
        if (MESH) {
            MeshComparison.tick(mc, chamber, time - 180);
            return;
        }
        if (CARGO || MECHANICS || FACTORY) {
            if (time == 180) {
                var id = p.getUUID();
                var battery = FACTORY ? FactoryComparison.chargedCube(mc) : net.minecraft.world.item.ItemStack.EMPTY;
                server.submit(() -> {
                    experiment = FACTORY ? new FactoryComparison(id, battery)
                            : CARGO ? new CargoComparison() : new MechanicalComparison(id);
                }).join();
            }
            if (FACTORY && (time == 340 || time == 600 || time == 1060)) screenshot = true;
            if (result != null) {
                Files.writeString(Path.of("result.txt"), result);
                mc.stop();
            }
            return;
        }
        if (DIG) {
            MiningComparison.step(mc, chamber, time - 180);
            return;
        }
        if (!p.isCreative() || p.isSpectator() || !mc.options.hideGui || Math.abs(p.getXRot()) > 1)
            throw new IllegalStateException("Player mode or camera changed during sample");
        int duration = WARM + WINDOW * RUNS + 1;
        int phase = (time - 180) / duration;
        int step = (time - 180) % duration;
        if (step == 0) {
            stage = phase;
            System.out.println("Starting phase " + STAGES[stage]);
        }
        if (phase == 1 && step > 0) {
            double z = mc.gameRenderer.getMainCamera().getPosition().z;
            minCameraZ = Math.min(minCameraZ, z);
            maxCameraZ = Math.max(maxCameraZ, z);
        }
        if (step == WARM - (phase == 3 ? 13 : phase == 1 ? 44 : 10)) screenshot = true;
        int offset = step - WARM;
        if (offset < 0 || offset % WINDOW != 0) return;
        int run = offset / WINDOW;
        if (run > 0) finish(mc, run);
        var camera = mc.gameRenderer.getMainCamera();
        System.out.println("View " + camera.getPosition() + " yaw=" + camera.getYRot() + " pitch=" + camera.getXRot());
        if (run == RUNS) {
            stage = -1;
            if (phase == 1 && !Chamber.ENGINE.equals("terrain")) {
                System.out.println("Camera travel " + minCameraZ + " .. " + maxCameraZ);
                if (maxCameraZ - minCameraZ < 30) throw new IllegalStateException("Player did not travel with body");
            }
            server.submit(() -> {
                chamber.finishStage(server.overworld(), phase);
                chamber.verify(server.overworld());
            }).join();
            if (phase == STAGES.length - 1) {
                Files.writeString(Path.of("result.txt"), "PASS " + Chamber.ENGINE
                        + " 13712 verified blocks " + run + " windows per stage");
                mc.stop();
            }
            return;
        }
        nt = nf = 0;
        last = 0;
        recording = true;
    }
}
