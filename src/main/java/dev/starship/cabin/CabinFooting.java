package dev.starship.cabin;

import dev.starship.space.cabin.CabinAddress;
import dev.starship.space.cabin.Deck;
import dev.starship.space.cabin.Footing;
import dev.starship.space.cabin.Walker;
import net.minecraft.core.BlockPos;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.block.BedBlock;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.SlimeBlock;
import net.minecraft.world.level.block.state.BlockState;

/** Query only the occupant's own grid. Use the same player context for predicted and accepted steps. */
record CabinFooting(CabinInterior interior, Player player) implements Footing.Sampler {
    @Override public double flyingSpeed() {
        var abilities = player.getAbilities();
        return abilities.flying && player.mayFly() ? abilities.getFlyingSpeed() : 0;
    }

    @Override public boolean usingItem() { return player.isUsingItem(); }

    @Override public Footing sample(Deck deck, double x, double y, double z, boolean grounded) {
        var grid = interior.grid();
        if (grid == null || interior.layout.view.isEmpty()) return Footing.PLAIN;
        int i = Mth.floor(x + .5), j = Mth.floor(y), k = Mth.floor(z);
        var feet = pos(grid, i, j, k);
        var inside = state(grid, feet);
        var climb = Footing.Climb.NONE;
        if (!inside.isAir() && inside.isLadder(grid.getLevel(), feet, player))
            climb = inside.isScaffolding(player) ? Footing.Climb.SCAFFOLD : Footing.Climb.LADDER;

        var support = grounded ? deck.support(x, y, z, Walker.RADIUS) : null;
        int sx = support == null ? i : support.x(), sz = support == null ? k : support.z();
        var below = pos(grid, sx, Mth.floor(y - .500001F), sz);
        var floor = below.equals(feet) ? inside : state(grid, below);
        float grip = grounded && !floor.isAir() ? floor.getFriction(grid.getLevel(), below, player) : .6F;
        float jump = inside.getBlock().getJumpFactor();
        if (jump == 1) jump = floor.getBlock().getJumpFactor();
        float speed = inside.getBlock().getSpeedFactor();
        if (speed == 1 && !inside.is(Blocks.WATER) && !inside.is(Blocks.BUBBLE_COLUMN))
            speed = floor.getBlock().getSpeedFactor();
        if (speed != 1) speed = Mth.lerp((float) player.getAttributeValue(Attributes.MOVEMENT_EFFICIENCY), speed, 1);
        // A custom block can return a non-finite value. Never inject it into a movement packet.
        if (!Float.isFinite(grip) || grip <= 0) grip = .6F;
        if (!Float.isFinite(speed) || speed < 0) speed = 1;
        if (!Float.isFinite(jump) || jump < 0) jump = 1;
        var contact = support == null ? floor : state(grid, grid.pos(support));
        boolean slime = contact.getBlock() instanceof SlimeBlock;
        double bounce = slime ? 1 : contact.getBlock() instanceof BedBlock ? .66 : 0;
        if (grip == .6F && jump == 1 && speed == 1 && bounce == 0 && climb == Footing.Climb.NONE)
            return Footing.PLAIN;
        return new Footing(grip == .6F ? .6 : grip, speed, jump, bounce, slime, climb);
    }

    private static BlockPos pos(CabinGrid grid, int x, int y, int z) {
        return new BlockPos(grid.address.x() + x, CabinAddress.FLOOR + y, grid.address.z() + z);
    }

    private static BlockState state(CabinGrid grid, BlockPos at) {
        return grid.ticking(at) ? grid.getBlockState(at) : Blocks.AIR.defaultBlockState();
    }
}
