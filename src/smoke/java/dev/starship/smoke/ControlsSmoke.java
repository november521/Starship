package dev.starship.smoke;

import dev.starship.Starship;
import dev.starship.cabin.CabinEntity;
import dev.starship.client.CabinClient;
import dev.starship.core.geometry.Cell;
import dev.starship.core.geometry.Point;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.UUID;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.decoration.ArmorStand;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.EntityHitResult;
import net.minecraft.world.phys.HitResult;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.entity.player.PlayerInteractEvent;

import static dev.starship.smoke.WorkshopSmoke.hold;

/** Real mouse and keyboard actions, without issuing cabin inputs or setting a player's flight flag. */
@EventBusSubscriber(modid = Starship.ID, value = Dist.CLIENT)
public final class ControlsSmoke {
    private static final Cell WALL = new Cell(0, 0, 0);
    private static int tick;
    private static double peak, hover;
    private static UUID stand;
    private static Cell denied;
    private static volatile boolean veto;
    private static int cancellations;

    @SubscribeEvent public static void cancelFirstUse(PlayerInteractEvent.RightClickBlock event) {
        if (veto && !event.getLevel().isClientSide && event.getItemStack().is(Items.COPPER_BLOCK)) {
            cancellations++;
            event.setCancellationResult(InteractionResult.FAIL);
            event.setCanceled(true);
        }
    }

    private static final StringBuilder rows = new StringBuilder("tick,x,y,z,ground,flying,sprinting,using\n");

    private static void check(boolean condition, String message) {
        if (!condition) throw new IllegalStateException("Controls tick " + tick + " " + message);
    }

    private static void aim(Minecraft mc, CabinEntity ship) {
        var p = mc.player;
        p.setYRot(ship.heading());
        p.setXRot(0);
        p.yRotO = p.getYRot();
        p.xRotO = 0;
        mc.gameRenderer.pick(1);
    }

    private static void dummy(Minecraft mc, CabinEntity ship, double ahead) {
        var feet = ship.feet(mc.player);
        var point = ship.pose().world(new Point(feet.x(), feet.y(), feet.z() + ahead));
        var server = mc.getSingleplayerServer();
        stand = server.submit(() -> {
            var level = server.overworld();
            var test = new ArmorStand(level, point.x(), point.y(), point.z());
            test.setNoGravity(true);
            check(level.addFreshEntity(test), "dummy not spawned");
            return test.getUUID();
        }).join();
    }

    static void step(Minecraft mc, int time) throws IOException {
        tick = time;
        var p = mc.player;
        var keys = mc.options;
        var server = mc.getSingleplayerServer();
        var uid = p.getUUID();
        if (tick == 15) p.connection.sendCommand("tp @s 0 -24 0 0 0");
        if (tick == 38) p.connection.sendCommand("starship g0 hangar");
        if (tick < 65) return;
        var ship = CabinClient.active();
        check(ship != null && ship.contains(p), "lost ship");
        var at = ship.feet(p);
        rows.append(tick).append(',').append(at.x()).append(',').append(at.y()).append(',').append(at.z())
                .append(',').append(p.onGround()).append(',').append(p.getAbilities().flying)
                .append(',').append(p.isSprinting()).append(',').append(p.isUsingItem()).append('\n');
        if (tick % 10 == 0) System.out.println("Control sample " + tick + " " + at + " flying=" + p.getAbilities().flying);
        check(at.y() >= -1e-6 && at.y() <= 6.20001, "clipped through hull " + at);
        switch (tick) {
            case 65 -> {
                check(p.isCreative() && !p.getAbilities().flying, "expected grounded creative player");
                hold(mc, "minecraft:iron_block");
            }
            case 78 -> FreedomSmoke.use(mc, ship, WALL, 0);
            case 90 -> FreedomSmoke.use(mc, ship, WALL, .999);
            case 105 -> {
                check(ship.blocks().containsKey(new Cell(0, 1, 0)), "upper wall missing " + ship.blocks());
                dummy(mc, ship, 2.5);
            }
            case 117 -> {
                aim(mc, ship);
                check(mc.hitResult instanceof BlockHitResult hit && hit.getType() == HitResult.Type.BLOCK
                        && hit.getBlockPos().equals(ship.storage(new Cell(0, 1, 0))), "selected through wall " + mc.hitResult);
                dummy(mc, ship, 1);
                hold(mc, "minecraft:golden_helmet");
            }
            case 130 -> {
                aim(mc, ship);
                check(mc.hitResult instanceof EntityHitResult hit && hit.getEntity().getUUID().equals(stand),
                        "near entity lost " + mc.hitResult);
                KeyMapping.click(keys.keyUse.getKey());
            }
            case 142 -> {
                check(server.submit(() -> ((ArmorStand) server.overworld().getEntity(stand))
                        .getItemBySlot(EquipmentSlot.HEAD).is(Items.GOLDEN_HELMET)).join(), "entity use was swallowed");
                aim(mc, ship);
                KeyMapping.click(keys.keyAttack.getKey());
            }
            case 153 -> {
                check(server.submit(() -> server.overworld().getEntity(stand) == null).join(), "attack swallowed");
                hold(mc, "minecraft:shield");
                p.setYRot(ship.heading() + 90);
                p.setXRot(0);
            }
            case 165 -> {
                keys.keyUse.setDown(true);
                KeyMapping.click(keys.keyUse.getKey());
            }
            case 176 -> {
                check(p.isUsingItem() && server.submit(() -> server.getPlayerList().getPlayer(uid).isUsingItem()).join(),
                        "shield use in air");
                keys.keyUse.setDown(false);
            }
            case 186 -> {
                check(!p.isUsingItem(), "shield release");
                p.connection.sendCommand("starship g0 orbit");
                hold(mc, "minecraft:air");
            }
            case 201, 205, 303, 307 -> keys.keyJump.setDown(true);
            case 203, 229, 305, 309 -> keys.keyJump.setDown(false);
            case 216 -> {
                check(p.getAbilities().flying && at.y() > 2 && server.submit(() ->
                        server.getPlayerList().getPlayer(uid).getAbilities().flying).join(), "double jump failed " + at);
                ClientSmoke.shot(mc, "controls-flight");
            }
            case 234 -> {
                peak = at.y();
                check(p.getAbilities().flying && Math.abs(peak - 6.2) < .001, "ceiling " + at);
                keys.keyShift.setDown(true);
            }
            case 242 -> keys.keyShift.setDown(false);
            case 256 -> {
                hover = at.y();
                check(hover > 1 && hover < peak - 1, "descent " + at);
                p.setYRot(ship.heading() + 90);
                keys.keyUp.setDown(true);
            }
            case 268 -> keys.keyUp.setDown(false);
            case 276 -> {
                check(at.x() < -2 && p.getAbilities().flying && Math.abs(hover - at.y()) < .01, "hover " + at);
                check(server.submit(() -> {
                    var player = server.getPlayerList().getPlayer(uid);
                    return Math.abs(CabinEntity.current(player).feet(player).y() - hover) < .01;
                }).join(), "server disagrees with hover");
                keys.keyShift.setDown(true);
            }
            case 293 -> {
                keys.keyShift.setDown(false);
                check(!p.getAbilities().flying && ship.supported(p), "landing " + at);
                p.connection.sendCommand("gamemode survival");
            }
            case 317 -> check(!p.getAbilities().flying && !p.isCreative() && at.y() < 1.5, "survival flight");
            case 330 -> {
                check(at.y() < .001 && !p.getAbilities().flying, "survival landing");
                check(ship.blocks().size() == 2 && ship.blocks().get(WALL).is(Blocks.IRON_BLOCK), "entity attack damaged wall");
                hold(mc, "minecraft:copper_block 2");
                denied = new Cell((int) Math.floor(at.x() + .5), 0, 1);
            }
            case 344 -> {
                check(p.getMainHandItem().getCount() == 2, "rejection fixture");
                veto = true;
                FreedomSmoke.use(mc, ship, denied, 0);
            }
            case 358 -> {
                veto = false;
                check(cancellations == 1 && !ship.blocks().containsKey(denied)
                        && mc.level.getBlockState(ship.storage(denied)).isAir(), "client retained vetoed block");
                check(p.getMainHandItem().getCount() == 2, "vetoed use lost inventory " + p.getMainHandItem());
                FreedomSmoke.use(mc, ship, denied, 0);
            }
            case 373 -> {
                check(ship.blocks().get(denied).is(Blocks.COPPER_BLOCK) && p.getMainHandItem().getCount() == 1,
                        "allowed use failed");
                check(server.submit(() -> {
                    var player = server.getPlayerList().getPlayer(uid);
                    return player.getMainHandItem().getCount() == 1 && CabinEntity.current(player).blocks().get(denied)
                            .is(Blocks.COPPER_BLOCK);
                }).join(), "authoritative inventory");
                Files.writeString(Path.of("controls.csv"), rows);
                Files.writeString(Path.of("result.txt"), "PASS near entity use and attack, wall occlusion, shield use and release, "
                        + "vanilla double jump, ceiling=" + peak + ", hover=" + hover + ", horizontal travel, landing, survival denied, veto and retry inventory 2/2/1");
                mc.stop();
            }
            default -> { }
        }
    }

    private ControlsSmoke() {}
}
