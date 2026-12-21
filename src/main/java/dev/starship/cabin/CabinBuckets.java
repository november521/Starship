package dev.starship.cabin;

import dev.starship.space.cabin.Deck;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;

/** Translate only an already verified bucket use. No global change to the player's world position. */
public final class CabinBuckets {
    private record Use(ServerPlayer player, BlockHitResult hit) {}
    private static final ThreadLocal<Use> CURRENT = new ThreadLocal<>();

    static boolean collecting(Player p) {
        return p.getMainHandItem().is(Items.BUCKET)
                || p.getMainHandItem().isEmpty() && p.getOffhandItem().is(Items.BUCKET);
    }

    static Deck.Hit source(CabinGrid grid, Player player, float yaw, float pitch, Deck.Hit solid) {
        var feet = grid.cabin.feet(player);
        if (feet == null) return solid;
        var eye = grid.absolute(feet).add(0, player.getEyeHeight(), 0);
        var end = eye.add(Vec3.directionFromRotation(pitch, yaw).scale(Math.min(5, player.blockInteractionRange())));
        var hit = grid.getLevel().clip(new ClipContext(eye, end, ClipContext.Block.OUTLINE,
                ClipContext.Fluid.SOURCE_ONLY, player));
        var p = hit.getBlockPos();
        if (hit.getType() != HitResult.Type.BLOCK || !grid.ticking(p)
                || !grid.getBlockState(p).getFluidState().isSource()) return solid;
        var target = hit.getLocation();
        if (solid != null && eye.distanceToSqr(grid.absolute(solid.contact())) + 1e-6 < eye.distanceToSqr(target))
            return solid;
        return new Deck.Hit(grid.cell(p), grid.cell(p.relative(hit.getDirection())),
                grid.address.local(target.x, target.y, target.z));
    }

    static InteractionResult use(ServerPlayer player, InteractionHand hand, BlockHitResult hit) {
        var before = CURRENT.get();
        CURRENT.set(new Use(player, hit));
        try {
            return player.gameMode.useItem(player, player.serverLevel(), player.getItemInHand(hand), hand);
        } finally {
            if (before == null) CURRENT.remove();
            else CURRENT.set(before);
        }
    }

    /** Only the clicked support face may be outside the writable volume. */
    static boolean support(Player player, CabinGrid grid, BlockPos pos) {
        var use = CURRENT.get();
        return use != null && use.player == player && pos.equals(use.hit.getBlockPos())
                && grid.ticking(pos.relative(use.hit.getDirection()));
    }

    public static BlockHitResult target(Player player, Level level) {
        if (level.isClientSide) return null;
        var use = CURRENT.get();
        return use != null && use.player == player && player.level() == level ? use.hit : null;
    }

    private CabinBuckets() {}
}
