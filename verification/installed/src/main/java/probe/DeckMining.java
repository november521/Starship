package probe;

import java.util.Collections;
import java.util.IdentityHashMap;
import java.util.Set;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.minecraft.client.particle.Particle;
import net.minecraft.client.particle.TerrainParticle;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;

import static probe.InstalledCheck.check;

/** Vanilla key bindings on an imported, disposable Deck Lab copy. No dependency on mod classes. */
final class DeckMining {
    private static final Set<Particle> seen = Collections.newSetFromMap(new IdentityHashMap<>());
    private static BlockPos target;
    private static int fragments;
    private static int[] burst;
    private static int visiblePixels;
    private static double floor, altitude;

    /** A renderer may accept all 64 particles and emit their vertices millions of blocks away.
     * Check the image as well, against the same view of the deck after the debris has settled.
     * The centre crop excludes the HUD, the hand and the corners of the viewport.
     */
    static void frame(String name, com.mojang.blaze3d.platform.NativeImage image) {
        boolean start = name.equals("installed-fragments");
        if (!start && !name.equals("installed-clear")) return;
        int w = image.getWidth(), h = image.getHeight(), radius = h / 8;
        if (start) burst = new int[4 * radius * radius];
        check(burst != null && burst.length == 4 * radius * radius, "Missing or resized burst image");
        int i = 0;
        for (int y = h / 2 - radius; y < h / 2 + radius; y++)
            for (int x = w / 2 - radius; x < w / 2 + radius; x++) {
                int green = image.getPixelRGBA(x, y) >> 8 & 255;
                if (start) burst[i] = green;
                else if (green - burst[i] > 32) visiblePixels++;
                i++;
            }
        if (!start) {
            System.out.println("Deck particles=" + fragments + " darkenedPixels=" + visiblePixels + "/" + i);
            check(visiblePixels > i / 20, "No visible stone debris, pixels=" + visiblePixels + "/" + i);
        }
    }

    static String report() {
        return "actual placement and removal, 64 fragments in flight, darkenedPixels=" + visiblePixels + "/" + burst.length
                + (ClientCheck.DECK_FLIGHT ? ", creative flight and landing, height=" + altitude : "") + " ";
    }

    private static BlockHitResult aim(Minecraft mc) {
        mc.gameRenderer.pick(1);
        check(mc.hitResult instanceof BlockHitResult && mc.hitResult.getType() == HitResult.Type.BLOCK,
                "No block at crosshair " + mc.hitResult);
        return (BlockHitResult) mc.hitResult;
    }

    private static void confirm(Minecraft mc, boolean placed) {
        var server = mc.getSingleplayerServer();
        var state = mc.level.getBlockState(target);
        check(placed ? state.is(Blocks.STONE) : state.isAir(), "Unexpected client block " + state);
        check(server.submit(() -> server.overworld().getBlockState(target) == state).join(),
                "Server and client disagree at " + target);
    }

    static void tick(Minecraft mc, int tick) {
        var player = mc.player;
        if (tick >= 42 && tick <= 60) {
            var eye = player.getEyePosition();
            mc.particleEngine.iterateParticles(p -> {
                if (p instanceof TerrainParticle && seen.add(p) && p.getPos().distanceToSqr(eye) < 36)
                    fragments++;
            });
        }
        switch (tick) {
            case 0 -> {
                check(player.isCreative(), "Expected creative DeckVisitor");
                player.setYRot(player.getYRot() + 180);
                player.setXRot(28.4f);
            }
            case 11 -> {
                mc.options.hideGui = false;
                mc.gui.getChat().clearMessages(false);
                mc.getToasts().clear(); // Keep world-backup and recipe notices out of the comparison.
                check(player.getMainHandItem().is(Items.STONE), "Stone not in hand");
                var hit = aim(mc);
                check(hit.getDirection() == Direction.UP && mc.level.getBlockState(hit.getBlockPos()).is(Blocks.SMOOTH_STONE),
                        "Unexpected target " + hit);
                target = hit.getBlockPos().above();
                confirm(mc, false);
                ClientCheck.shot = "installed-aim";
            }
            case 18 -> KeyMapping.click(mc.options.keyUse.getKey());
            case 29 -> {
                confirm(mc, true);
                player.setXRot(20);
            }
            case 36 -> {
                check(aim(mc).getBlockPos().equals(target), "New block is not targeted");
                ClientCheck.shot = "installed-placed";
            }
            case 41 -> {
                check(aim(mc).getBlockPos().equals(target), "Drifted off stone");
                mc.particleEngine.iterateParticles(seen::add);
                KeyMapping.click(mc.options.keyAttack.getKey());
            }
            case 42 -> check(fragments == 64, "First attack tick new fragments=" + fragments);
            case 44 -> ClientCheck.shot = "installed-fragments";
            case 60 -> {
                ClientCheck.shot = "installed-clear";
                confirm(mc, false);
                check(fragments == 64, "Late or duplicate fragments=" + fragments);
                var server = mc.getSingleplayerServer();
                server.submit(() -> ClientCheck.supplies(server.overworld(), false)).join();
                if (!ClientCheck.DECK_FLIGHT) player.connection.sendCommand("starship g0 stop");
            }
        }
        if (!ClientCheck.DECK_FLIGHT || tick < 64) return;
        switch (tick) {
            case 64 -> {
                check(!player.getAbilities().flying && player.onGround(), "Expected a standing creative player");
                floor = player.getY();
                mc.options.keyJump.setDown(true);
            }
            case 66, 74 -> mc.options.keyJump.setDown(false);
            case 68 -> mc.options.keyJump.setDown(true);
            case 87 -> {
                var server = mc.getSingleplayerServer();
                var id = player.getUUID();
                altitude = player.getY() - floor;
                check(altitude > 1.5 && player.getAbilities().flying && !player.onGround(), "No takeoff " + altitude);
                check(server.submit(() -> server.getPlayerList().getPlayer(id).getAbilities().flying).join(),
                        "Server did not accept flight");
                player.setXRot(60);
                ClientCheck.shot = "installed-flight";
            }
            case 94 -> {
                check(Math.abs(player.getY() - floor - altitude) < .02, "Hover drift");
                mc.options.keyShift.setDown(true);
            }
            case 118 -> mc.options.keyShift.setDown(false);
            case 125 -> {
                check(!player.getAbilities().flying && player.onGround() && Math.abs(player.getY() - floor) < .01,
                        "Did not land on deck");
                if (!DeckCargo.ENABLED) player.connection.sendCommand("starship g0 stop");
            }
        }
        if (DeckCargo.ENABLED && tick >= 130) DeckCargo.tick(mc, tick - 130, target);
    }

    private DeckMining() {}
}
