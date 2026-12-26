package dev.starship.smoke;

import dev.starship.Starship;
import dev.starship.cabin.CabinColumns;
import dev.starship.cabin.CabinEntity;
import dev.starship.cabin.LooseCargo;
import dev.starship.client.CabinClient;
import dev.starship.core.geometry.Cell;
import dev.starship.core.geometry.Point;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.IdentityHashMap;
import java.util.Map;
import java.util.UUID;
import net.minecraft.client.Minecraft;
import net.minecraft.core.component.DataComponents;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.Container;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.ChestBlock;
import net.minecraft.world.level.block.state.properties.ChestType;
import net.minecraft.world.item.Items;
import net.minecraft.world.phys.Vec3;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.EventPriority;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.entity.EntityJoinLevelEvent;
import net.neoforged.neoforge.event.entity.player.PlayerInteractEvent;
import net.neoforged.neoforge.event.tick.EntityTickEvent;
import net.neoforged.neoforge.event.level.BlockEvent;

/** Compare actual vanilla spawn coordinates, stacks and velocity on both sides of the projection. */
@EventBusSubscriber(modid = Starship.ID, value = Dist.CLIENT)
final class SpillSmoke {
    private static final Cell SLOT = new Cell(0, 0, 2), OTHER = new Cell(1, 0, 2),
            INTAKE = new Cell(-4, 0, 1), BOX = new Cell(-2, 0, 0);
    private static UUID user;
    private static String report;
    private static int packed;
    private static volatile boolean veto;
    private static int denials;

    @SubscribeEvent public static void deny(PlayerInteractEvent.RightClickBlock event) {
        if (veto && !event.getLevel().isClientSide && event.getItemStack().is(Items.CHEST)) {
            denials++;
            event.setCancellationResult(InteractionResult.FAIL);
            event.setCanceled(true);
        }
    }
    private static final Map<ItemEntity, Sample> pending = new IdentityHashMap<>();
    private static final Component LABEL = Component.literal("G0 cargo");
    private static UUID id;
    private static CabinEntity ship;
    private static int spawned, shifted, diamonds, emeralds, swords;
    private static double worst, firstStepError;
    private static final Map<ItemEntity, Point> flight = new IdentityHashMap<>();
    private static int firstSteps;
    private static Cell plate;
    private static double automationError = -1;
    private static final Cell DEVICE = new Cell(-6, 0, -3);
    private record Sample(Point world, Vec3 velocity, ItemStack stack) {}

    private static void check(boolean valid, String message) {
        if (!valid) throw new IllegalStateException("Container drop " + message);
    }

    @SubscribeEvent(priority = EventPriority.HIGHEST)
    public static void before(EntityJoinLevelEvent event) {
        if (event.getLevel().isClientSide || ship == null || event.getLevel() != ship.level()
                || !(event.getEntity() instanceof ItemEntity item)) return;
        var column = CabinColumns.of(item.level()).at(item.blockPosition());
        if (column == null || column.cabin() != ship) return;
        var pos = column.world(item.getX(), item.getY(), item.getZ());
        var speed = item.getDeltaMovement().yRot((float) -Math.toRadians(ship.heading()));
        pending.put(item, new Sample(pos, speed, item.getItem().copy()));
        if (item.getItem().is(Items.DIAMOND) || item.getItem().is(Items.COAL)) {
            var start = ship.pose().local(pos);
            var v = item.getDeltaMovement();
            flight.put(item, new Point(start.x() + v.x, start.y() + v.y - item.getGravity(), start.z() + v.z));
        }
    }

    @SubscribeEvent(priority = EventPriority.LOWEST, receiveCanceled = true)
    public static void after(EntityJoinLevelEvent event) {
        if (event.getLevel().isClientSide || ship == null || !(event.getEntity() instanceof ItemEntity item)) return;
        var sample = pending.remove(item);
        if (sample == null) return;
        check(!event.isCanceled() && LooseCargo.aboard(item), "canceled or detached");
        check(ItemStack.matches(sample.stack(), item.getItem()), "changed stack");
        check(sample.velocity().distanceTo(item.getDeltaMovement()) < 1e-4, "changed velocity");
        var pos = sample.world();
        double error = Math.sqrt(item.distanceToSqr(pos.x(), pos.y(), pos.z()));
        if (error > 1e-6) shifted++;
        worst = Math.max(worst, error);
        spawned++;
        var stack = item.getItem();
        if (stack.is(Items.BLUE_SHULKER_BOX)) {
            var contents = stack.get(DataComponents.CONTAINER);
            check(contents != null && contents.getStackInSlot(24).is(Items.NETHERITE_SCRAP)
                    && contents.getStackInSlot(24).getCount() == 17, "boxed contents changed");
            packed++;
        }
        if (stack.is(Items.DIAMOND)) diamonds += stack.getCount();
        if (stack.is(Items.EMERALD)) emeralds += stack.getCount();
        if (stack.is(Items.DIAMOND_SWORD) && LABEL.equals(stack.get(DataComponents.CUSTOM_NAME))) swords++;
    }

    @SubscribeEvent public static void firstMove(EntityTickEvent.Post event) {
        if (!(event.getEntity() instanceof ItemEntity item) || item.level().isClientSide || flight.isEmpty()) return;
        var expected = flight.remove(item);
        if (expected == null) return;
        var at = ship.pose().local(new Point(item.getX(), item.getY(), item.getZ()));
        double error = Math.hypot(Math.hypot(at.x() - expected.x(), at.z() - expected.z()), at.y() - expected.y());
        if (item.getItem().is(Items.COAL)) {
            automationError = error;
            return;
        }
        firstStepError = Math.max(firstStepError, error);
        firstSteps++;
    }

    private static void fill(ServerLevel level) {
        // Existing cargo forces the ship to carry velocity across the turn. The newly
        // spilled stacks must start in their own frame, even on a queued moving click.
        var cabin = (CabinEntity) level.getEntity(id);
        var at = cabin.storage(new Cell(-7, 0, 4));
        var prior = new ItemEntity(level, at.getX() + .5, at.getY() + .3, at.getZ() + .5, new ItemStack(Items.PAPER));
        prior.setDeltaMovement(Vec3.ZERO);
        prior.setPickUpDelay(1000);
        check(level.addFreshEntity(prior) && LooseCargo.aboard(prior), "preexisting cargo");
        ship = cabin;
        var box = (Container) level.getBlockEntity(ship.storage(SLOT));
        check(box != null && box.isEmpty() && box.getContainerSize() == 27, "missing new chest");
        for (int i = 0; i < 25; i++) box.setItem(i, new ItemStack(Items.DIAMOND, 64));
        box.setItem(25, new ItemStack(Items.EMERALD, 7));
        var sword = new ItemStack(Items.DIAMOND_SWORD);
        sword.set(DataComponents.CUSTOM_NAME, LABEL);
        box.setItem(26, sword);
        box.setChanged();
    }

    private static String checkChest(ServerLevel level) {
        check(level.isEmptyBlock(ship.storage(SLOT)) && level.getBlockEntity(ship.storage(SLOT)) == null, "chest survived");
        String report = "veto clean, creative full chest: diamonds=" + diamonds + " emeralds=" + emeralds
                + " namedSword=" + swords + " stacks=" + spawned + " moved=" + shifted + " maxError=" + worst
                + " diamondStacks=" + firstSteps + " firstStepError=" + firstStepError;
        System.out.println("G0 " + report);
        check(pending.isEmpty() && spawned > 27 && diamonds == 1600 && emeralds == 7 && swords == 1, report);
        check(shifted == 0 && flight.isEmpty() && firstSteps > 25 && firstStepError < 1e-6, report);
        return report;
    }

    private static Container inventory(ServerLevel level, Cell cell) {
        return (Container) level.getBlockEntity(ship.storage(cell));
    }

    private static void count(ServerLevel level, Item type, int expected) {
        var player = level.getServer().getPlayerList().getPlayer(user);
        int total = player.getInventory().countItem(type);
        for (var item : level.getEntitiesOfClass(ItemEntity.class, ship.getBoundingBox().inflate(40))) {
            check(LooseCargo.aboard(item), "escaped deck " + item);
            if (item.getItem().is(type)) total += item.getItem().getCount();
        }
        check(total == expected, type + " expected " + expected + ", got " + total);
    }

    private static void loadDouble(ServerLevel level) {
        check(level.getBlockState(ship.storage(SLOT)).getValue(ChestBlock.TYPE) != ChestType.SINGLE, "not a double chest");
        inventory(level, SLOT).setItem(17, new ItemStack(Items.IRON_INGOT, 53));
        inventory(level, OTHER).setItem(5, new ItemStack(Items.GOLD_INGOT, 31));
    }

    private static void checkDouble(ServerLevel level) {
        check(level.isEmptyBlock(ship.storage(SLOT))
                && level.getBlockState(ship.storage(OTHER)).getValue(ChestBlock.TYPE) == ChestType.SINGLE
                && inventory(level, OTHER).countItem(Items.GOLD_INGOT) == 31, "other half lost");
        count(level, Items.CHEST, 1);
        count(level, Items.IRON_INGOT, 53);
        count(level, Items.GOLD_INGOT, 0);
        var tool = level.getServer().getPlayerList().getPlayer(user).getMainHandItem();
        check(tool.is(Items.IRON_AXE) && tool.getDamageValue() == 1, "wrong survival wear " + tool);
    }

    private static void hopper(ServerLevel level) {
        var base = ship.storage(INTAKE);
        check(level.setBlockAndUpdate(base, Blocks.HOPPER.defaultBlockState()), "hopper placement");
        for (var direction : net.minecraft.core.Direction.Plane.HORIZONTAL)
            for (int y = 1; y <= 2; y++)
                level.setBlockAndUpdate(base.above(y).relative(direction), Blocks.GLASS.defaultBlockState());
        level.setBlockAndUpdate(base.above(3), Blocks.GLASS.defaultBlockState());
        check(level.setBlockAndUpdate(base.above(), Blocks.BARREL.defaultBlockState()), "barrel placement");
        ((Container) level.getBlockEntity(base.above())).setItem(5, new ItemStack(Items.LAPIS_LAZULI, 47));
    }

    // Trigger a machine during hull movement, after the turn but before loose cargo advances.
    private static void automate(ServerLevel level) {
        var feet = ship.feet(level.getServer().getPlayerList().getPlayer(user));
        var base = ship.storage(DEVICE);
        check(level.setBlockAndUpdate(base, Blocks.BARREL.defaultBlockState()), "machine barrel");
        inventory(level, DEVICE).setItem(0, new ItemStack(Items.COAL));
        plate = new Cell((int) Math.floor(feet.x() + .5), 0, (int) Math.floor(feet.z()));
        check(level.setBlockAndUpdate(ship.storage(plate), Blocks.STONE_PRESSURE_PLATE.defaultBlockState()),
                "pressure plate");
    }

    @SubscribeEvent public static void powered(BlockEvent.NeighborNotifyEvent event) {
        if (plate == null || event.getLevel() != ship.level() || !event.getPos().equals(ship.storage(plate))
                || !event.getState().is(Blocks.STONE_PRESSURE_PLATE)
                || !event.getState().getValue(net.minecraft.world.level.block.state.properties.BlockStateProperties.POWERED)) return;
        plate = null;
        check(ship.level().destroyBlock(ship.storage(DEVICE), false), "machine did not break barrel");
    }

    private static String finish(ServerLevel level) {
        check(automationError >= 0 && automationError < 1e-6, "mid-turn barrel error=" + automationError);
        count(level, Items.COAL, 1);
        var receiver = inventory(level, INTAKE);
        check(receiver.countItem(Items.LAPIS_LAZULI) == 47 && receiver.countItem(Items.BARREL) == 1,
                "hopper did not collect every drop " + receiver.countItem(Items.LAPIS_LAZULI));
        count(level, Items.LAPIS_LAZULI, 0);
        count(level, Items.BARREL, 0);
        check(packed == 1 && shifted == 0 && pending.isEmpty(), "other spills " + packed + "/" + shifted);
        count(level, Items.BLUE_SHULKER_BOX, 1);
        count(level, Items.NETHERITE_SCRAP, 0);
        count(level, Items.PAPER, 1);
        count(level, Items.DIAMOND, 1600);
        count(level, Items.EMERALD, 7);
        count(level, Items.DIAMOND_SWORD, 1);
        count(level, Items.IRON_INGOT, 53);
        count(level, Items.GOLD_INGOT, 0);
        int picked = level.getServer().getPlayerList().getPlayer(user).getInventory().countItem(Items.DIAMOND);
        check(picked > 0, "no native pickups");
        return report + ", survival double chest 53 iron + chest, other half 31 gold, axe worn once,"
                + " hopper 47 lapis + barrel, one boxed 17 scrap, total stacks=" + spawned + " moved=" + shifted
                + " mid-turn barrel error=" + automationError
                + " diamonds picked up=" + picked + " remaining aboard=" + (1600 - picked);
    }

    static void step(Minecraft mc, int tick) throws IOException {
        var p = mc.player;
        var cabin = CabinClient.active();
        var server = mc.getSingleplayerServer();
        switch (tick) {
            case 15 -> p.connection.sendCommand("tp @s 0 -24 0 0 0");
            case 35 -> p.connection.sendCommand("starship g0 hangar");
            case 65 -> {
                id = cabin.getUUID();
                user = p.getUUID();
                p.connection.sendCommand("starship g0 orbit");
                WorkshopSmoke.hold(mc, "minecraft:chest");
            }
            case 72 -> {
                veto = true;
                FreedomSmoke.use(mc, cabin, SLOT, 0);
            }
            case 85 -> {
                veto = false;
                check(denials == 1 && !cabin.blocks().containsKey(SLOT) && cabin.visual(SLOT) == null,
                        "vetoed client block entity leaked, denials=" + denials + ", visual=" + cabin.visual(SLOT));
                FreedomSmoke.use(mc, cabin, SLOT, 0);
            }
            case 95 -> {
                server.submit(() -> fill(server.overworld())).join();
                WorkshopSmoke.hold(mc, "minecraft:stick");
            }
            case 113 -> mc.options.keyLeft.setDown(true);
            case 115 -> {
                check(cabin.feet(p).x() > .05, "not moving at break");
                MiningSmoke.attack(mc, cabin, SLOT);
            }
            case 116 -> mc.options.keyLeft.setDown(false);
            case 117 -> MiningSmoke.release(mc);
            case 135 -> report = server.submit(() -> checkChest(server.overworld())).join();
            case 146 -> WorkshopSmoke.hold(mc, "minecraft:chest");
            case 153 -> {
                veto = true;
                FreedomSmoke.use(mc, cabin, SLOT, 0);
            }
            case 163 -> {
                veto = false;
                check(denials == 2 && !cabin.blocks().containsKey(SLOT) && cabin.visual(SLOT) == null,
                        "veto on live mirror retained " + cabin.visual(SLOT));
                FreedomSmoke.use(mc, cabin, SLOT, 0);
            }
            case 172 -> FreedomSmoke.use(mc, cabin, OTHER, 0);
            case 190 -> {
                server.submit(() -> loadDouble(server.overworld())).join();
                WorkshopSmoke.hold(mc, "minecraft:iron_axe");
                p.connection.sendCommand("gamemode survival");
            }
            case 210 -> MiningSmoke.attack(mc, cabin, SLOT);
            case 230 -> MiningSmoke.release(mc);
            case 247 -> {
                server.submit(() -> {
                    checkDouble(server.overworld());
                    hopper(server.overworld());
                }).join();
                p.connection.sendCommand("gamemode creative");
            }
            case 262 -> {
                server.submit(() -> {
                    var level = server.overworld();
                    check(level.destroyBlock(ship.storage(INTAKE).above(), true), "barrel survived");
                }).join();
                WorkshopSmoke.hold(mc, "minecraft:blue_shulker_box");
            }
            case 275 -> FreedomSmoke.use(mc, cabin, BOX, 0);
            case 292 -> {
                server.submit(() -> inventory(server.overworld(), BOX).setItem(24,
                        new ItemStack(Items.NETHERITE_SCRAP, 17))).join();
                WorkshopSmoke.hold(mc, "minecraft:stick");
            }
            case 308 -> MiningSmoke.attack(mc, cabin, BOX);
            case 310 -> MiningSmoke.release(mc);
            case 339 -> {
                p.setYRot(cabin.heading());
                p.setXRot(0);
                mc.options.keyUp.setDown(true);
            }
            case 359 -> mc.options.keyUp.setDown(false);
            case 376 -> server.submit(() -> automate(server.overworld())).join();
            case 398 -> {
                var result = server.submit(() -> finish(server.overworld())).join();
                Files.writeString(Path.of("result.txt"), "PASS " + result);
                mc.stop();
            }
        }
    }

    private SpillSmoke() {}
}
