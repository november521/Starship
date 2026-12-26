package dev.starship.smoke;

import dev.starship.Starship;
import dev.starship.cabin.ProfileFleet;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import net.minecraft.client.Minecraft;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.tick.ServerTickEvent;

@EventBusSubscriber(modid = Starship.ID, value = Dist.CLIENT)
public final class ProfileSmoke {
    private static final String[] MODES = {"shell", "empty", "active", "four"};
    private static boolean flying;
    private static int mode;
    private static int start;

    @SubscribeEvent public static void tick(ServerTickEvent.Pre event) {
        if (flying) ProfileFleet.tick();
    }

    static void step(Minecraft mc, int time) throws IOException {
        var server = mc.getSingleplayerServer();
        if (time == 20 || time == 50) {
            mc.player.connection.sendCommand("tp @s 0 -38 0 0 0");
            mc.player.getAbilities().flying = true;
            mc.player.onUpdateAbilities();
        }
        if (time < 120) return;
        if (time == 120) start = time;
        int elapsed = time - start;
        if (mode == 4) {
            if (elapsed >= 1200) {
                var release = server.submit(() -> {
                    if (!ProfileFleet.released(server.overworld())) throw new IllegalStateException("Leaked leases");
                    return ProfileFleet.info(server.overworld());
                }).join();
                Files.writeString(Path.of("result.txt"), "PASS G0 integrated profile, released after 60s" + release);
                mc.stop();
            }
            return;
        }
        if (elapsed == 0) {
            server.submit(() -> {
                ProfileFleet.start(server.overworld(), mode);
                flying = true;
            }).join();
            System.out.println("G0 warmup " + MODES[mode]);
        }
        if (elapsed == 605) ClientSmoke.shot(mc, "g0-benchmark-" + MODES[mode]);
        if (elapsed == 1200) Samples.begin();
        if (elapsed > 1200 && (elapsed - 1200) % 2400 == 0) {
            String info = server.submit(() -> ProfileFleet.info(server.overworld())).join();
            Samples.finish(mc, MODES[mode] + " run=" + (elapsed - 1200) / 2400 + info);
            if (elapsed < 8400) Samples.begin();
            else {
                server.submit(() -> {
                    flying = false;
                    ProfileFleet.stop(server.overworld());
                }).join();
                mode++;
                start = time + 1;
            }
        }
    }
}
