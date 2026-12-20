package dev.starship.cabin;

import dev.starship.core.geometry.Cell;
import dev.starship.space.cabin.Deck;
import net.minecraft.core.Direction;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.Container;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.ItemInteractionResult;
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

    private static BlockHitResult inRoom(CabinColumn column, Deck.Hit hit) {
        return new BlockHitResult(column.absolute(hit.contact()), face(hit), column.pos(hit.block()), false);
    }

    /** Use vanilla's corner rule once a column exists. The first stair has no neighbours. */
    static BlockState previewState(CabinInterior interior, Player player, Deck.Hit hit, BlockState material, float yaw) {
        if (!(material.getBlock() instanceof StairBlock stairs)) return material;
        var column = interior.column();
        if (column == null) {
            var side = face(hit);
            boolean top = side == Direction.DOWN || side != Direction.UP && hit.contact().y() - hit.adjacent().y() > .5;
            return material.setValue(StairBlock.FACING, Direction.fromYRot(yaw))
                    .setValue(StairBlock.HALF, top ? Half.TOP : Half.BOTTOM);
        }
        var context = new BlockPlaceContext(player, InteractionHand.MAIN_HAND, player.getMainHandItem(), inRoom(column, hit)) {
            @Override public Direction getHorizontalDirection() { return Direction.fromYRot(yaw); }
        };
        return stairs.getStateForPlacement(context);
    }

    static void use(CabinInterior interior, ServerPlayer player, Deck.Hit hit, float yaw, float pitch, boolean secondary) {
        var cell = hit.block();
        var target = hit.adjacent();
        if (target == null) return;
        var material = CabinLayout.material(player.getMainHandItem());
        boolean useBlock = !secondary && CabinLayout.device(interior.layout.view.get(cell));
        if (material == null && !useBlock) {
            if (!player.getMainHandItem().isEmpty())
                player.displayClientMessage(Component.translatable("starship.g0.unsupported"), true);
            return;
        }
        if (!useBlock && interior.layout.placement(hit, material) == null) return;
        if (face(hit) == null || !interior.connect()) return;
        var room = interior.room();
        var result = inRoom(room.column, hit);
        float worldYaw = player.getYRot(), worldPitch = player.getXRot();
        boolean crouched = player.isShiftKeyDown();
        try {
            player.setYRot(yaw);
            player.setXRot(pitch);
            player.setShiftKeyDown(secondary);
            CabinMenus.interact(room.column.cabin, player, cell, () -> {
                if (material == null && !player.getMainHandItem().isEmpty()) {
                    // Allow the device to accept an item. Never invoke an arbitrary item's own world action.
                    var state = room.state(cell);
                    var use = state.useItemOn(player.getMainHandItem(), room.level, player, InteractionHand.MAIN_HAND, result);
                    if (use == ItemInteractionResult.PASS_TO_DEFAULT_BLOCK_INTERACTION)
                        state.useWithoutItem(room.level, player, result);
                } else {
                    player.gameMode.useItemOn(player, room.level, player.getMainHandItem(), InteractionHand.MAIN_HAND, result);
                }
            });
        } finally {
            player.setShiftKeyDown(crouched);
            player.setXRot(worldPitch);
            player.setYRot(worldYaw);
        }
        interior.publish(false);
    }

    static void destroy(CabinInterior interior, ServerPlayer player, Cell cell) {
        var room = interior.room();
        if (room == null || !Deck.inside(cell) || room.state(cell).isAir()) return;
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
