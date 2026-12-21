package dev.starship.benchmark;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.Locale;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.Container;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.AABB;

/** Same local block addresses, native item identities and vanilla entity queries on all subjects. */
final class CargoComparison implements RoomExperiment {
    private static final int ITEMS = 128, REPEAT = 4, WARM = 40, SAMPLES = 160;
    private final ItemEntity[] items = new ItemEntity[ITEMS];
    private final AABB[] areas = new AABB[ITEMS];
    private final long[] times = new long[SAMPLES];
    private final StringBuilder observations = new StringBuilder();
    private int elapsed, collectedAt = -1;
    private ItemEntity onIce, emerald, onSlab;
    private double previousSpeed;
    private double initialHeight;
    private int iceSamples;

    private static void check(boolean condition, String reason) {
        if (!condition) throw new IllegalStateException("Cargo comparison " + reason);
    }

    private static ItemEntity drop(ServerLevel level, BlockPos at, double dy,
                                   Item item, int count, double vz) {
        var e = new ItemEntity(level, at.getX() + .5, at.getY() + dy, at.getZ() + .5,
                new ItemStack(item, count), 0, 0, vz);
        e.setNeverPickUp();
        check(level.addFreshEntity(e), "spawn " + item + " at " + at);
        return e;
    }

    private void log(String message) {
        observations.append(message).append('\n');
        System.out.println("Cargo " + message);
    }

    private void prepareQueries(ServerLevel level, Chamber chamber) {
        var world = new AABB(-35, -64, -45, 35, 32, 45);
        for (int i = 0; i < ITEMS; i++) {
            var at = chamber.target(2 + i / 13).offset(i % 13 - 6, 0, 0);
            var item = drop(level, at, .35, Items.BRICK, 1, 0);
            item.setNoGravity(true);
            items[i] = item;
            areas[i] = new AABB(at);
        }
        int found = level.getEntitiesOfClass(ItemEntity.class, world, e -> e.getItem().is(Items.BRICK)).size();
        log("worldBricks=" + found + " firstWorldPosition=" + items[0].position());
        check(found == ITEMS, "the same original items must exist in world coordinates");
    }

    private void measure(ServerLevel level, int sample) {
        int verified = 0;
        long start = System.nanoTime();
        for (int r = 0; r < REPEAT; r++) for (int i = 0; i < ITEMS; i++) {
            var list = level.getEntitiesOfClass(ItemEntity.class, areas[i]);
            if (list.size() == 1 && list.getFirst() == items[i]) verified++;
        }
        long duration = System.nanoTime() - start;
        check(verified == REPEAT * ITEMS, "local identities " + verified + "/" + REPEAT * ITEMS);
        if (sample >= 0) times[sample] = duration;
    }

    @Override public String step(ServerLevel level, Chamber chamber) {
        int t = elapsed++;
        var hopper = chamber.target(-5).offset(-4, -1, 0);
        var ice = chamber.target(-5).offset(4, -1, 0);
        var slab = chamber.target(-7).offset(2, -1, 0);
        if (t == 0) {
            check(level.setBlockAndUpdate(hopper, Blocks.HOPPER.defaultBlockState()), "place hopper");
            check(level.setBlockAndUpdate(ice, Blocks.PACKED_ICE.defaultBlockState()), "place ice");
            check(level.setBlockAndUpdate(slab, Blocks.SMOOTH_STONE_SLAB.defaultBlockState()), "place slab");
        }
        if (t == 6) {
            emerald = drop(level, hopper, 1.33, Items.EMERALD, 7, 0);
            onSlab = drop(level, slab, 1.45, Items.GOLD_INGOT, 13, 0);
            onIce = drop(level, ice, 1, Items.COPPER_INGOT, 1, .05);
            log("emerald=" + emerald.position() + " copper=" + onIce.position() + " gold=" + onSlab.position());
        }
        if (t >= 7 && t < 55 && collectedAt < 0) {
            var inventory = (Container) level.getBlockEntity(hopper);
            if (inventory != null && inventory.countItem(Items.EMERALD) == 7) collectedAt = t - 6;
        }
        if (t >= 7 && t <= 13) {
            double speed = onIce.getDeltaMovement().horizontalDistance();
            double ratio = previousSpeed == 0 ? 0 : speed / previousSpeed;
            log("iceStep=" + (t - 6) + " grounded=" + onIce.onGround() + " speed=" + speed + " ratio=" + ratio);
            if (Math.abs(ratio - .98f * .98f) < 1e-5) iceSamples++;
            previousSpeed = speed;
        }
        if (t == 32) {
            initialHeight = onSlab.getY();
            log("slabGrounded=" + onSlab.onGround() + " y=" + initialHeight + " hopperAfterTicks=" + collectedAt);
            check(level.setBlockAndUpdate(slab, Blocks.AIR.defaultBlockState()), "remove slab");
        }
        if (t == 60) {
            var inventory = (Container) level.getBlockEntity(hopper);
            int received = inventory == null ? 0 : inventory.countItem(Items.EMERALD);
            int loose = emerald.isAlive() ? emerald.getItem().getCount() : 0;
            log("received=" + received + " loose=" + loose + " iceRatiosMatched=" + iceSamples
                    + " dropHeight=" + (initialHeight - onSlab.getY()) + " grounded=" + onSlab.onGround());
            check(received + loose == 7 && onSlab.isAlive() && onSlab.getItem().getCount() == 13,
                    "item conservation");
            onIce.discard();
            onSlab.discard();
            if (emerald.isAlive()) emerald.discard();
            if (inventory != null) inventory.clearContent();
            level.setBlockAndUpdate(hopper, Blocks.AIR.defaultBlockState());
            level.setBlockAndUpdate(ice, Blocks.AIR.defaultBlockState());
        }
        if (t == 78) prepareQueries(level, chamber);
        if (t >= 84 && t < 84 + WARM + SAMPLES) measure(level, t - 84 - WARM);
        if (t != 84 + WARM + SAMPLES) return null;
        for (var item : items) {
            check(item.isAlive() && item.getItem().getCount() == 1, "missing brick");
            item.discard();
        }
        chamber.verify(level);
        var raw = new StringBuilder("sample,queries,ns\n");
        for (int i = 0; i < SAMPLES; i++)
            raw.append(i).append(',').append(REPEAT * ITEMS).append(',').append(times[i]).append('\n');
        Arrays.sort(times);
        log(String.format(Locale.ROOT, "n=%d queriesPerBatch=%d medianUs=%.3f p95Us=%.3f",
                SAMPLES, REPEAT * ITEMS, times[SAMPLES / 2 - 1] / 1000., times[SAMPLES * 95 / 100 - 1] / 1000.));
        try {
            Files.writeString(Path.of("cargo.txt"), observations);
            Files.writeString(Path.of("queries.csv"), raw);
        } catch (IOException e) {
            throw new IllegalStateException(e);
        }
        return "PASS " + Chamber.ENGINE + " conserved drops and verified " + (SAMPLES * REPEAT * ITEMS)
                + " local item lookups. Contact observations in cargo.txt";
    }
}
