package probe;

import net.minecraft.client.CameraType;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.world.Container;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.BlockHitResult;

import static probe.InstalledCheck.check;

/** Black-box input and inventory checks against an actual installed jar, also with optional mods. */
final class DeckCargo {
    static final boolean ENABLED = Boolean.getBoolean("probe.deckCargo");
    static final boolean SEATS = Boolean.getBoolean("probe.deckSeats");
    private static double x, z;
    private static int stacks;

    static String report() {
        return "creative chest contents 128 diamonds in " + stacks + " stacks"
                + (SEATS ? ", Create seat, 36 turning samples on both sides, Shift dismount " : " ");
    }

    private static void target(Minecraft mc, BlockPos pos) {
        mc.gameRenderer.pick(1);
        check(mc.hitResult instanceof BlockHitResult hit && hit.getBlockPos().equals(pos), "Expected " + pos + ", got " + mc.hitResult);
    }

    private static void seated(Player p) {
        var vehicle = p.getVehicle();
        check(vehicle != null && BuiltInRegistries.ENTITY_TYPE.getKey(vehicle.getType()).toString().equals("create:seat")
                && vehicle.isAddedToLevel() && vehicle.isAlive() && p.distanceToSqr(vehicle) < 1, "Not on a live Create seat");
        check(p.level().getWorldBorder().isWithinBounds(p.blockPosition())
                && p.level().getWorldBorder().isWithinBounds(vehicle.blockPosition()), "Rider or seat outside border");
    }

    static void tick(Minecraft mc, int tick, BlockPos target) {
        var p = mc.player;
        var server = mc.getSingleplayerServer();
        var user = p.getUUID();
        switch (tick) {
            case 0 -> {
                p.setXRot(28.4f);
                p.connection.sendCommand("item replace entity @s weapon.mainhand with minecraft:chest");
            }
            case 12 -> {
                target(mc, target.below());
                KeyMapping.click(mc.options.keyUse.getKey());
            }
            case 27 -> {
                check(mc.level.getBlockState(target).is(Blocks.CHEST), "No deck chest");
                server.submit(() -> {
                    var box = (Container) server.overworld().getBlockEntity(target);
                    check(box != null && box.isEmpty(), "Missing new chest");
                    box.setItem(0, new ItemStack(Items.DIAMOND, 64));
                    box.setItem(26, new ItemStack(Items.DIAMOND, 64));
                    box.setChanged();
                }).join();
                p.connection.sendCommand("item replace entity @s weapon.mainhand with minecraft:air");
                p.setXRot(20);
            }
            case 40 -> {
                target(mc, target);
                mc.gui.getChat().clearMessages(false);
                mc.getToasts().clear();
                mc.options.hideGui = true;
                KeyMapping.click(mc.options.keyAttack.getKey());
            }
            case 47 -> {
                check(mc.level.isEmptyBlock(target), "Chest survived break");
                ClientCheck.shot = "installed-spill";
            }
            case 58 -> {
                stacks = server.submit(() -> {
                    var player = server.getPlayerList().getPlayer(user);
                    var level = player.serverLevel();
                    check(level.isEmptyBlock(target) && level.getBlockEntity(target) == null, "Ghost chest");
                    var drops = level.getEntitiesOfClass(ItemEntity.class, player.getBoundingBox().inflate(8),
                            item -> item.getItem().is(Items.DIAMOND));
                    int diamonds = player.getInventory().countItem(Items.DIAMOND);
                    for (var drop : drops) diamonds += drop.getItem().getCount();
                    check(diamonds == 128 && !drops.isEmpty(), "Expected exactly 128 diamonds, got " + diamonds);
                    return drops.size();
                }).join();
                if (SEATS) {
                    p.connection.sendCommand("item replace entity @s weapon.mainhand with create:red_seat");
                    p.setXRot(28.4f);
                } else p.connection.sendCommand("starship g0 stop");
            }
        }
        if (!SEATS) return;
        switch (tick) {
            case 73 -> {
                target(mc, target.below());
                KeyMapping.click(mc.options.keyUse.getKey());
            }
            case 86 -> {
                check(BuiltInRegistries.BLOCK.getKey(mc.level.getBlockState(target).getBlock()).toString().equals("create:red_seat"),
                        "Missing cushion");
                p.connection.sendCommand("item replace entity @s weapon.mainhand with minecraft:air");
                p.setXRot(25);
            }
            case 97 -> {
                target(mc, target);
                KeyMapping.click(mc.options.keyUse.getKey());
            }
            case 115 -> {
                x = p.getX();
                z = p.getZ();
                mc.options.setCameraType(CameraType.THIRD_PERSON_BACK);
                p.setYRot(p.getYRot() + 38);
                p.setXRot(14);
            }
            case 135 -> ClientCheck.shot = "installed-seat";
            case 153 -> {
                check(Math.hypot(p.getX() - x, p.getZ() - z) > 10, "Chair did not travel");
                mc.options.setCameraType(CameraType.FIRST_PERSON);
                mc.options.keyShift.setDown(true);
            }
            case 159 -> mc.options.keyShift.setDown(false);
            case 178 -> {
                check(!p.isPassenger() && p.onGround() && p.level().getWorldBorder().isWithinBounds(p.blockPosition()),
                        "Did not stand back on deck");
                p.connection.sendCommand("starship g0 stop");
            }
        }
        if (tick >= 115 && tick < 151) {
            seated(p);
            server.submit(() -> seated(server.getPlayerList().getPlayer(user))).join();
        }
    }

    private DeckCargo() {}
}
