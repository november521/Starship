package dev.starship.cabin;

import dev.starship.space.cabin.Deck;
import java.util.HashMap;
import java.util.function.Supplier;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.util.Mth;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.HangingEntityItem;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.BedBlock;
import net.minecraft.world.level.border.WorldBorder;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;

/** A short-lived local view for the original game mode. Never teleport a player to storage. */
public final class CabinInteraction {
    private static final ThreadLocal<CabinInteraction> CURRENT = new ThreadLocal<>();
    private final Player player;
    private final CabinGrid grid;
    private final Vec3 eye;
    private final boolean localAngles;
    private BlockPos support;

    private CabinInteraction(CabinEntity ship, Player player, BlockPos block) {
        this.player = player;
        grid = ship.grid();
        eye = grid.absolute(ship.feet(player)).add(0, player.getEyeHeight(), 0);
        localAngles = block != null;
        support = block;
    }

    static <T> T scoped(CabinEntity ship, Player player, BlockPos block, Supplier<T> action) {
        var previous = CURRENT.get();
        var view = new CabinInteraction(ship, player, block);
        var saved = view.grid.prediction;
        if (player.level().isClientSide) view.grid.prediction = new HashMap<>();
        CURRENT.set(view);
        try {
            return action.get();
        } finally {
            view.grid.prediction = saved;
            if (previous == null) CURRENT.remove();
            else CURRENT.set(previous);
        }
    }

    /** ServerPlayer.startRiding immediately sends a teleport including the rider's current yaw. */
    static void worldFacing(ServerPlayer player) {
        var view = CURRENT.get();
        if (view != null && view.player == player && view.localAngles)
            player.setYRot(Mth.wrapDegrees(player.getYRot() + view.grid.cabin.heading()));
    }

    static Direction face(Deck.Hit hit) {
        var to = hit.adjacent();
        var from = hit.block();
        return Direction.fromDelta(to.x() - from.x(), to.y() - from.y(), to.z() - from.z());
    }

    static BlockHitResult inRoom(CabinGrid grid, Deck.Hit hit) {
        return new BlockHitResult(grid.absolute(hit.contact()), face(hit), grid.pos(hit.block()), false);
    }

    /** Only a validated interaction may project its own storage address through the real border. */
    public static boolean withinBorder(WorldBorder border, BlockPos pos) {
        var view = CURRENT.get();
        if (view == null || view.grid.getLevel().getWorldBorder() != border
                || !view.grid.ticking(pos) && !pos.equals(view.support)) return false;
        var world = view.grid.world(pos.getX() + .5, pos.getY() + .5, pos.getZ() + .5);
        return border.isWithinBounds(world.x(), world.z());
    }

    public static boolean reachable(Player player, BlockPos pos, double padding) {
        double range = player.blockInteractionRange() + padding;
        if (player.level().isClientSide) {
            var column = CabinColumns.of(player.level()).at(pos);
            return column != null && column.clientReach(player, pos, range);
        }
        var view = CURRENT.get();
        return view != null && view.player == player && view.grid.ticking(pos)
                && new AABB(pos).distanceToSqr(view.eye) < range * range;
    }

    /** The item chooses its own fluid mode, including NONE and SOURCE_ONLY. */
    public static BlockHitResult itemRay(Level level, Player player, ClipContext.Fluid mode) {
        var view = CURRENT.get();
        if (view == null || view.player != player || view.grid.getLevel() != level) return null;
        float yaw = player.getYRot() - (view.localAngles ? 0 : view.grid.cabin.heading());
        var end = view.eye.add(Vec3.directionFromRotation(player.getXRot(), yaw).scale(Math.min(5, player.blockInteractionRange())));
        var hit = level.clip(new ClipContext(view.eye, end, ClipContext.Block.OUTLINE, mode, player));
        var pos = hit.getBlockPos();
        if (hit.getType() == HitResult.Type.BLOCK && !view.grid.ticking(pos)) {
            if (!view.grid.ticking(pos.relative(hit.getDirection())))
                return BlockHitResult.miss(end, hit.getDirection(), BlockPos.containing(end));
            view.support = pos;
        }
        return hit;
    }

    /** Air use stays on the vanilla packet and game mode, with world angles for thrown items. */
    public static InteractionResult item(Player player, InteractionHand hand, Supplier<InteractionResult> original) {
        var ship = CabinEntity.current(player);
        if (ship == null) return original.get();
        if (ship.driving(player) || ship.travelling() || player.isPassenger() && !ship.seated(player)
                || player instanceof ServerPlayer server && (!ship.admits(server) || !ship.nearby(server, 2))
                || !ship.prepareUse())
            return InteractionResult.FAIL;
        return scoped(ship, player, null, original);
    }

    public static InteractionResult predict(CabinEntity ship, Player player, BlockPos pos, Supplier<InteractionResult> original) {
        float yaw = player.getYRot();
        try {
            player.setYRot(Mth.wrapDegrees(yaw - ship.heading()));
            return scoped(ship, player, pos, original);
        } finally {
            player.setYRot(yaw);
        }
    }

    /** A verified single-hand block use. The vanilla client decides when to try the other hand. */
    static boolean use(CabinInterior interior, ServerPlayer player, Deck.Hit hit, CabinInput input) {
        if (hit.adjacent() == null || face(hit) == null || !interior.connect()) {
            input.reject(player);
            return false;
        }
        var room = interior.room();
        if (room.grid.cabin.plan().starship()
                && !room.grid.ticking(room.pos(hit.block())) && !room.grid.ticking(room.pos(hit.adjacent()))) {
            input.reject(player);
            return false;
        }
        var target = inRoom(room.grid, hit);
        var hand = input.action() == CabinInput.USE ? InteractionHand.MAIN_HAND : InteractionHand.OFF_HAND;
        var stack = player.getItemInHand(hand);
        boolean secondary = (input.keys() & CabinInput.SECONDARY) != 0;
        float worldYaw = player.getYRot(), worldPitch = player.getXRot();
        boolean crouched = player.isShiftKeyDown();
        try {
            player.setYRot(Mth.wrapDegrees(input.yaw()));
            player.setXRot(input.pitch());
            player.setShiftKeyDown(secondary);
            player.resetLastActionTime();
            var result = CabinMenus.interact(room.grid.cabin, player, hit.block(), () -> {
                if (!stack.isItemEnabled(room.level.enabledFeatures()) || !room.level.mayInteract(player, target.getBlockPos()))
                    return InteractionResult.FAIL;
                // Fixed anchors require a backing block for their entire lifetime. These items
                // consume a stack even if entity admission fails, so decline before use.
                if (stack.getItem() instanceof HangingEntityItem) return unsupported(player);
                // Sleeping here would set a spawn point outside playable terrain.
                if (room.state(hit.block()).getBlock() instanceof BedBlock
                        && (!secondary || player.getMainHandItem().isEmpty() && player.getOffhandItem().isEmpty()))
                    return unsupported(player);
                return player.gameMode.useItemOn(player, room.level, stack, hand, target);
            });
            if (!result.consumesAction() && !stack.isEmpty()) input.reject(player);
            interior.publish(false);
            return result == InteractionResult.PASS && player.containerMenu == player.inventoryMenu;
        } finally {
            player.setShiftKeyDown(crouched);
            player.setXRot(worldPitch);
            player.setYRot(worldYaw);
        }
    }

    private static InteractionResult unsupported(Player player) {
        if (player instanceof ServerPlayer)
            player.displayClientMessage(Component.translatable("starship.g0.unsupported"), true);
        return InteractionResult.FAIL;
    }
}
