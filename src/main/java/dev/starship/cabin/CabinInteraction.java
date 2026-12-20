package dev.starship.cabin;

import dev.starship.core.geometry.Cell;
import dev.starship.space.cabin.Deck;
import net.minecraft.core.Direction;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.Container;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.level.block.BedBlock;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.context.BlockPlaceContext;
import net.minecraft.world.level.block.StairBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.Half;
import net.minecraft.world.phys.BlockHitResult;
import net.neoforged.neoforge.capabilities.Capabilities;

/** Translate a server-verified local ray into one ordinary block use. No client-supplied world coordinates. */
final class CabinInteraction {
    private static Direction face(Deck.Hit hit) {
        var to = hit.adjacent();
        var from = hit.block();
        return Direction.fromDelta(to.x() - from.x(), to.y() - from.y(), to.z() - from.z());
    }

    private static BlockHitResult inRoom(CabinGrid grid, Deck.Hit hit) {
        return new BlockHitResult(grid.absolute(hit.contact()), face(hit), grid.pos(hit.block()), false);
    }

    /** Use vanilla's corner rule once a grid exists. The first stair has no neighbours. */
    static BlockState previewState(CabinInterior interior, Player player, Deck.Hit hit, BlockState material, float yaw) {
        if (!(material.getBlock() instanceof StairBlock stairs)) return material;
        var grid = interior.grid();
        if (grid == null) {
            var side = face(hit);
            boolean top = side == Direction.DOWN || side != Direction.UP && hit.contact().y() - hit.adjacent().y() > .5;
            return material.setValue(StairBlock.FACING, Direction.fromYRot(yaw))
                    .setValue(StairBlock.HALF, top ? Half.TOP : Half.BOTTOM);
        }
        var hand = player.getMainHandItem().isEmpty() ? InteractionHand.OFF_HAND : InteractionHand.MAIN_HAND;
        var context = new BlockPlaceContext(player, hand, player.getItemInHand(hand), inRoom(grid, hit)) {
            @Override public Direction getHorizontalDirection() { return Direction.fromYRot(yaw); }
        };
        return stairs.getStateForPlacement(context);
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

    static void destroy(CabinInterior interior, ServerPlayer player, Cell cell) {
        var room = interior.room();
        if (room == null || !room.grid.size.contains(cell) || room.state(cell).isAir()) return;
        if (room.machine(cell) instanceof Container container && !container.isEmpty()
                || holdsItems(room, cell, null)) {
            player.displayClientMessage(Component.translatable("starship.g0.empty_first"), true);
            return;
        }
        for (var side : Direction.values()) {
            if (holdsItems(room, cell, side)) {
                player.displayClientMessage(Component.translatable("starship.g0.empty_first"), true);
                return;
            }
        }
        if (player.gameMode.destroyBlock(room.pos(cell))) interior.publish(false);
    }

    private static boolean holdsItems(Workshop room, Cell cell, Direction side) {
        var items = room.level.getCapability(Capabilities.ItemHandler.BLOCK, room.pos(cell), side);
        if (items != null) for (int i = 0; i < items.getSlots(); i++)
            if (!items.getStackInSlot(i).isEmpty()) return true;
        return false;
    }

    private CabinInteraction() {}
}
