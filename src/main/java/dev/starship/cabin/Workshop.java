package dev.starship.cabin;

import dev.starship.core.geometry.Cell;
import java.util.List;
import java.util.UUID;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.component.DataComponents;
import net.minecraft.core.registries.Registries;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.TicketType;
import net.minecraft.world.Container;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.ComparatorBlock;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;

/** Vanilla redstone and inventories live in one stationary column. Never mirror stacks into the ship tag. */
final class Workshop implements AutoCloseable {
    static final ResourceKey<Level> KEY = ResourceKey.create(Registries.DIMENSION,
            ResourceLocation.fromNamespaceAndPath("starship", "workshop"));
    private static final TicketType<UUID> TICKET = TicketType.create("starship:room", UUID::compareTo, 80);
    static final Cell FURNACE = new Cell(-2, 0, 2);
    static final Cell HOPPER = new Cell(-2, 1, 2);
    static final Cell FEED = new Cell(-2, 2, 2);
    static final Cell SUPPORT = new Cell(-1, 1, 2);
    static final Cell SENSOR = new Cell(-1, 2, 2);
    static final Cell LIGHT = new Cell(0, 2, 2);
    static final Cell CARGO = new Cell(2, 0, 2);
    static final List<Cell> RIG = List.of(FURNACE, HOPPER, FEED, SUPPORT, SENSOR, LIGHT, CARGO);
    private static final List<BlockState> INITIAL = List.of(Blocks.FURNACE.defaultBlockState(),
            Blocks.HOPPER.defaultBlockState(), Blocks.CHEST.defaultBlockState(), Blocks.IRON_BLOCK.defaultBlockState(),
            Blocks.COMPARATOR.defaultBlockState().setValue(ComparatorBlock.FACING, Direction.WEST),
            Blocks.REDSTONE_LAMP.defaultBlockState(), Blocks.CHEST.defaultBlockState());

    private final UUID owner;
    private final ServerLevel level;
    private final ChunkPos chunk;

    static Workshop open(CabinEntity cabin, boolean create) {
        var level = ((ServerLevel) cabin.level()).getServer().getLevel(KEY);
        if (level == null) return null;
        var id = cabin.getUUID();
        var chunk = RoomIndex.get(level).find(id, create);
        if (chunk == null) return null;
        var room = new Workshop(id, level, chunk);
        room.renew();
        level.getChunk(chunk.x, chunk.z);
        if (create) {
            for (Cell c : RIG) {
                if (!room.state(c).isAir()) {
                    room.close();
                    return null;
                }
            }
            for (int i = 0; i < RIG.size(); i++)
                level.setBlockAndUpdate(room.pos(RIG.get(i)), INITIAL.get(i));
        }
        for (int i = 0; i < RIG.size(); i++) {
            if (!room.state(RIG.get(i)).is(INITIAL.get(i).getBlock())) {
                room.close();
                return null;
            }
        }
        if (create) {
            var pick = new ItemStack(Items.IRON_PICKAXE);
            pick.set(DataComponents.CUSTOM_NAME, Component.literal("G0 · " + id.toString().substring(0, 8)));
            pick.setDamageValue(17);
            var chest = room.container(CARGO);
            chest.setItem(0, pick);
            for (int slot = 1; slot < 14; slot++) chest.setItem(slot, new ItemStack(Items.COBBLESTONE, 64));
        }
        return room;
    }

    private Workshop(UUID id, ServerLevel level, ChunkPos chunk) {
        this.owner = id;
        this.level = level;
        this.chunk = chunk;
    }

    private BlockPos pos(Cell c) {
        return chunk.getBlockAt(8 + c.x(), 64 + c.y(), 8 + c.z());
    }

    BlockState state(Cell c) { return level.getBlockState(pos(c)); }
    BlockEntity machine(Cell c) { return level.getBlockEntity(pos(c)); }
    private Container container(Cell c) { return (Container) machine(c); }

    boolean load() {
        for (Cell c : List.of(FEED, HOPPER, FURNACE))
            if (!(machine(c) instanceof Container inventory) || !inventory.isEmpty()) return false;
        if (state(FURNACE).getValue(net.minecraft.world.level.block.AbstractFurnaceBlock.LIT)) return false;
        container(FURNACE).setItem(1, new ItemStack(Items.COAL));
        container(FEED).setItem(0, new ItemStack(Items.RAW_IRON, 8));
        return true;
    }

    void renew() {
        level.resetEmptyTime();
        level.getChunkSource().addRegionTicket(TICKET, chunk, 2, owner, true);
    }

    @Override public void close() {
        level.getChunkSource().removeRegionTicket(TICKET, chunk, 2, owner, true);
    }
}
