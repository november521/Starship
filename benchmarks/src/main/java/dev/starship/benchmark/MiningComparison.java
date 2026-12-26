package dev.starship.benchmark;

import java.io.IOException;
import java.lang.reflect.Field;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.minecraft.client.MouseHandler;
import net.minecraft.client.Screenshot;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.Container;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.SlabBlock;
import net.minecraft.world.level.block.state.properties.SlabType;
import net.minecraft.world.phys.AABB;

/** Destructive interaction fixture, only for disposable worlds created by this isolated benchmark. */
final class MiningComparison {
    private static final MiningDelay delay = Boolean.getBoolean("spacebenchmark.digLag") ? new MiningDelay() : null;
    private static Field grab;
    private static boolean down;
    private static final List<String> observations = new ArrayList<>();
    private static int previous = -1;

    // Use the same vanilla hold path without ever grabbing the user's cursor in a hidden game.
    static void syntheticFocus(Minecraft mc, boolean value) {
        try {
            if (grab == null) {
                grab = MouseHandler.class.getDeclaredField("mouseGrabbed");
                grab.setAccessible(true);
            }
            grab.setBoolean(mc.mouseHandler, value);
        } catch (ReflectiveOperationException e) {
            throw new IllegalStateException(e);
        }
    }

    static void before(Minecraft mc) {
        if (down) syntheticFocus(mc, true);
    }

    private static void attack(Minecraft mc, boolean hold) {
        down = hold;
        mc.options.keyAttack.setDown(hold);
        if (hold) KeyMapping.click(mc.options.keyAttack.getKey());
    }

    private static void require(boolean ok, String message) {
        if (!ok) throw new IllegalStateException("Mining comparison failed: " + message);
    }

    static void step(Minecraft mc, Chamber chamber, int t) throws IOException {
        var player = mc.player;
        var server = mc.getSingleplayerServer();
        var level = server.overworld();
        var pos = chamber.target(0);
        if (t == 0) {
            server.submit(() -> {
                for (int z = 0; z <= 2; z++) {
                    level.setBlockAndUpdate(chamber.target(z).below(), Blocks.SMOOTH_STONE.defaultBlockState());
                    level.setBlockAndUpdate(chamber.target(z), Blocks.STONE.defaultBlockState());
                }
            }).join();
        }
        if (t == 25 || t == 91 || t == 120 || t == 185 || t == 250 || t == 305) {
            require(mc.hitResult instanceof net.minecraft.world.phys.BlockHitResult target
                    && target.getType() == net.minecraft.world.phys.HitResult.Type.BLOCK
                    && target.getBlockPos().equals(pos) && player.canInteractWithBlock(pos, 0), "native block aim or range");
            observations.add("press=" + t + " cameraYaw=" + player.getYRot() + " target="
                    + (mc.hitResult instanceof net.minecraft.world.phys.BlockHitResult hit
                    ? hit.getType() + " " + hit.getBlockPos().toShortString() : mc.hitResult.getType()));
            attack(mc, true);
        }
        if (t == 50 || t == 94 || t == 145 || t == 205 || t == 260 || t == 330) attack(mc, false);
        if (t == 57) {
            require(previous == 0, "creative hold did not remove 3 stones; mask=" + previous);
            server.submit(() -> level.setBlockAndUpdate(pos, Blocks.STONE.defaultBlockState())).join();
            player.connection.sendCommand("item replace entity @s weapon.mainhand with minecraft:iron_pickaxe");
            player.connection.sendCommand("gamemode survival");
        }
        if (t == 103) require(previous == 1 && player.getMainHandItem().getDamageValue() == 0, "abort");
        if (t == 124) {
            try (var image = Screenshot.takeScreenshot(mc.getMainRenderTarget())) {
                image.writeToFile(Path.of("breaking.png"));
            }
        }
        if (t == 154) {
            require(previous == 0 && player.getMainHandItem().getDamageValue() == 1, "survival durability or block");
            player.connection.sendCommand("gamemode creative");
            player.connection.sendCommand("item replace entity @s weapon.mainhand with minecraft:air");
            server.submit(() -> {
                level.setBlockAndUpdate(pos, Blocks.BARREL.defaultBlockState());
                var barrel = (Container) level.getBlockEntity(pos);
                barrel.setItem(0, new ItemStack(Items.EMERALD, 7));
                barrel.setChanged();
            }).join();
        }
        if (t == 230) server.submit(() -> level.setBlockAndUpdate(pos,
                Blocks.STONE_SLAB.defaultBlockState().setValue(SlabBlock.TYPE, SlabType.TOP))).join();
        if (t == 280) {
            require(previous == 0, "upper slab");
            server.submit(() -> {
                for (int z = 0; z < 3; z++)
                    level.setBlockAndUpdate(chamber.target(z), Blocks.SLIME_BLOCK.defaultBlockState());
            }).join();
            player.connection.sendCommand("gamemode survival");
        }
        int now = server.submit(() -> {
            int mask = 0;
            for (int z = 0; z < 3; z++) if (!level.getBlockState(chamber.target(z)).isAir()) mask |= 1 << z;
            return mask;
        }).join();
        MiningFeedback.observe(mc, chamber, t, now);
        if (delay != null) delay.step(mc, chamber, t, now);
        if (previous != now || t == 105 || t == 148) {
            previous = now;
            String line = "tick=" + t + " mask=" + now + " durabilityUsed=" + player.getMainHandItem().getDamageValue();
            System.out.println("Mining " + line);
            observations.add(line);
            Files.write(Path.of("mining.txt"), observations);
        }
        if (t == 220) {
            var uuid = player.getUUID();
            int count = server.submit(() -> total(level, player.getX(), player.getY(), player.getZ(), uuid)).join();
            observations.add("emeralds=" + count);
            Files.write(Path.of("mining.txt"), observations);
            require(previous == 0 && count == 7, "loaded barrel " + previous + " items " + count);
        }
        if (t == 340) {
            require(previous == 0, "instant survival hold " + previous);
            Files.writeString(Path.of("result.txt"), "PASS " + Chamber.ENGINE
                    + " creative held, abort, pickaxe durability, seven emeralds in a full barrel, upper slab and instant survival"
                    + (delay == null ? "" : " with delayed room and mining updates"));
            mc.stop();
        }
    }

    private static int total(ServerLevel level, double x, double y, double z, java.util.UUID id) {
        var area = new AABB(x - 16, y - 10, z - 16, x + 16, y + 10, z + 16);
        int total = level.getPlayerByUUID(id).getInventory().countItem(Items.EMERALD);
        for (var item : level.getEntitiesOfClass(ItemEntity.class, area))
            if (item.getItem().is(Items.EMERALD)) total += item.getItem().getCount();
        return total;
    }
}
