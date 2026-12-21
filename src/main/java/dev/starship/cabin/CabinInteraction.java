package dev.starship.cabin;

import dev.starship.core.geometry.Cell;
import dev.starship.space.cabin.Deck;
import net.minecraft.core.Direction;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.item.BucketItem;
import net.minecraft.world.item.MobBucketItem;
import net.minecraft.world.level.block.BedBlock;
import net.minecraft.world.phys.BlockHitResult;

/** Translate a server-verified local ray into one ordinary block use. No client-supplied world coordinates. */
final class CabinInteraction {
    static Direction face(Deck.Hit hit) {
        var to = hit.adjacent();
        var from = hit.block();
        return Direction.fromDelta(to.x() - from.x(), to.y() - from.y(), to.z() - from.z());
    }

    static BlockHitResult inRoom(CabinGrid grid, Deck.Hit hit) {
        return new BlockHitResult(grid.absolute(hit.contact()), face(hit), grid.pos(hit.block()), false);
    }

    static void use(CabinInterior interior, ServerPlayer player, Deck.Hit hit, float yaw, float pitch, boolean secondary) {
        var cell = hit.block();
        if (hit.adjacent() == null || face(hit) == null || !interior.connect()) return;
        var room = interior.room();
        // Vanilla's sleep path would set a spawn point outside playable terrain.
        if (room.grid.size.contains(cell) && room.state(cell).getBlock() instanceof BedBlock
                && (!secondary || player.getMainHandItem().isEmpty() && player.getOffhandItem().isEmpty())) {
            unsupported(player);
            return;
        }
        var result = inRoom(room.grid, hit);
        float worldYaw = player.getYRot(), worldPitch = player.getXRot();
        boolean crouched = player.isShiftKeyDown();
        try {
            player.setYRot(yaw);
            player.setXRot(pitch);
            player.setShiftKeyDown(secondary);
            CabinMenus.interact(room.grid.cabin, player, cell, () -> {
                // One validated ray. Vanilla handles block-first interaction, tools, replacement,
                // multi-block placement, cancellation hooks, sneak bypass and item components.
                for (var hand : InteractionHand.values()) {
                    var stack = player.getItemInHand(hand);
                    if (hand == InteractionHand.OFF_HAND && stack.isEmpty()) break;
                    if (stack.getItem() instanceof BlockItem item && !CabinLayout.allowed(item.getBlock().defaultBlockState())) {
                        unsupported(player);
                        break;
                    }
                    var use = player.gameMode.useItemOn(player, room.level, stack, hand, result);
                    if (use != InteractionResult.PASS || player.containerMenu != player.inventoryMenu) break;
                    if (stack.getItem() instanceof BucketItem) {
                        // A contained mob would be cancelled by the storage population guard.
                        if (stack.getItem() instanceof MobBucketItem) {
                            unsupported(player);
                            break;
                        }
                        if (CabinBuckets.use(player, hand, result) != InteractionResult.PASS) break;
                    }
                }
            });
        } finally {
            player.setShiftKeyDown(crouched);
            player.setXRot(worldPitch);
            player.setYRot(worldYaw);
        }
        interior.publish(false);
    }

    private static void unsupported(ServerPlayer player) {
        player.displayClientMessage(Component.translatable("starship.g0.unsupported"), true);
    }

    private CabinInteraction() {}
}
