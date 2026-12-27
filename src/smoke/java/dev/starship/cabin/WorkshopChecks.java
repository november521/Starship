package dev.starship.cabin;

import dev.starship.Starship;
import dev.starship.core.geometry.Cell;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.UUID;
import net.minecraft.core.Direction;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.Container;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.ExperienceOrb;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.DispenserBlock;
import net.minecraft.world.level.block.RedstoneLampBlock;

public final class WorkshopChecks {
    private static final Cell RECEIVER = new Cell(2, 0, 0);
    private static final Cell DROPPER = new Cell(2, 1, -1);
    private static final Cell LAMP = new Cell(-3, 0, -2);

    private static void check(boolean ok, String message) {
        if (!ok) throw new IllegalStateException("Workshop checks: " + message);
    }

    public static void afterMigration(CabinEntity ship) {
        var source = ((ServerLevel) ship.level()).getServer().getLevel(Workshop.KEY);
        var origin = RoomIndex.get(source).legacy(ship.getUUID());
        for (var cell : Workshop.RIG) {
            var p = origin.getBlockAt(8 + cell.x(), 64 + cell.y(), 8 + cell.z());
            check(source.getBlockState(p).isAir() && source.getBlockEntity(p) == null, "legacy room left occupied " + cell);
        }
        var tag = ship.saveWithoutId(new CompoundTag());
        check(!tag.getBoolean("Equipped") && !tag.getBoolean("RetireLegacy")
                && tag.getCompound("Workshop").getCompound("Machines").size() == 5, "migration flags");
    }

    private static void queries(ServerLevel level, CabinEntity ship, Player pilot) {
        var room = ship.workshop();
        var at = room.pos(new Cell(-3, 0, 1));
        var area = new AABB(at);
        var all = new ArrayList<ItemEntity>();
        for (int i = 0; i < 4; i++) {
            var item = new ItemEntity(level, at.getX() + .5, at.getY() + .25, at.getZ() + .5,
                    new ItemStack(i == 0 ? Items.DIAMOND : Items.BRICK), 0, 0, 0);
            item.setNeverPickUp();
            check(level.addFreshEntity(item) && LooseCargo.aboard(item), "untracked storage item");
            all.add(item);
        }
        var orb = new ExperienceOrb(level, at.getX() + .5, at.getY() + .25, at.getZ() + .5, 3);
        check(level.addFreshEntity(orb) && LooseCargo.aboard(orb), "untracked orb");
        check(level.getEntitiesOfClass(ItemEntity.class, area).size() == 4, "untyped storage");
        check(level.getEntitiesOfClass(ItemEntity.class, area, e -> e.getItem().is(Items.DIAMOND))
                .equals(java.util.List.of(all.getFirst())), "predicate ignored");
        check(level.getEntitiesOfClass(ExperienceOrb.class, area).equals(java.util.List.of(orb)), "orb lookup");
        var without = level.getEntities(all.getFirst(), area, e -> true);
        check(without.size() == 4 && without.contains(orb) && !without.contains(all.getFirst()), "self exclusion");
        var limited = new ArrayList<ItemEntity>();
        var calls = new int[1];
        level.getEntities(EntityType.ITEM, area, e -> { calls[0]++; return true; }, limited, 2);
        check(calls[0] == 2 && new HashSet<>(limited).size() == 2, "early stop");
        check(level.getEntities((Entity) null, area.move(0, 0, 1), e -> true).isEmpty(), "outside bounds");
        var feet = room.grid.absolute(ship.feet(pilot));
        var body = new AABB(feet.x - .1, feet.y, feet.z - .1, feet.x + .1, feet.y + .1, feet.z + .1);
        check(level.getEntitiesOfClass(Player.class, body).equals(java.util.List.of(pilot)), "player lookup");
        check(level.getEntities(pilot, body, e -> true).isEmpty(), "self in player lookup");
        check(level.getEntitiesOfClass(ItemEntity.class, ship.getBoundingBoxForCulling(),
                e -> all.contains(e)).size() == 4, "duplicate or missing world item");
        all.forEach(Entity::discard);
        orb.discard();
        check(level.getEntities((Entity) null, area, e -> true).isEmpty(), "discarded items returned");
        System.out.println("G0 query PASS four items, orb, crew, source, bounds, filtered, limit=2, world=4, discarded=0");
    }

    public static void step(ServerLevel level, int step) {
        if (step == 0) {
            CrewCapacityChecks.verify(level);
            ProfileFleet.start(level, 2);
        }
        var ship = ProfileFleet.first();
        var pilot = ProfileFleet.pilot();
        var room = ship.workshop();
        if (step < 40) ProfileFleet.tick();
        switch (step) {
            case 0 -> {
                CrewOwnershipChecks.verify(level);
                var wall = room.pos(new Cell(-4, 0, 0));
                check(!level.setBlockAndUpdate(wall, Blocks.STONE.defaultBlockState()), "wrote hull");
                check(!level.isInWorldBounds(wall) && level.isInWorldBounds(room.pos(RECEIVER))
                        && !Level.isInSpawnableBounds(room.pos(RECEIVER)), "bounds escape");
                check(!pilot.canInteractWithBlock(room.pos(Workshop.CARGO), 5), "permanent reach extension");
                check(!level.setBlockAndUpdate(room.pos(RECEIVER), Blocks.TNT.defaultBlockState()), "world-effect block");
                check(level.setBlockAndUpdate(room.pos(RECEIVER), Blocks.HOPPER.defaultBlockState()), "hopper");
                check(level.setBlockAndUpdate(room.pos(DROPPER), Blocks.DROPPER.defaultBlockState()
                        .setValue(DispenserBlock.FACING, Direction.SOUTH)), "dropper");
                ((Container) room.machine(DROPPER)).setItem(0, new ItemStack(Items.EMERALD));
                level.setBlockAndUpdate(room.pos(new Cell(3, 1, -1)), Blocks.REDSTONE_BLOCK.defaultBlockState());
            }
            case 16 -> queries(level, ship, pilot);
            case 35 -> {
                check(((Container) room.machine(DROPPER)).isEmpty(), "dropper did not fire");
                check(((Container) room.machine(RECEIVER)).countItem(Items.EMERALD) == 1, "hopper pickup");
                var last = Workshop.COURSE.getLast();
                check(level.setBlockAndUpdate(room.pos(last), Blocks.STONE.defaultBlockState()), "course obstruction");
                check(!ship.control(pilot, "course"), "overwrote existing block");
                for (var c : Workshop.COURSE) check(c.equals(last) ? room.state(c).is(Blocks.STONE) : room.state(c).isAir(),
                        "partial course placement " + c);
                var snapshot = room.grid.snapshot();
                snapshot.putUUID("Owner", UUID.randomUUID());
                check(Workshop.open(ship, snapshot) == null, "foreign owner");
                var tag = ship.saveWithoutId(new CompoundTag());
                var decor = tag.getCompound("Decor");
                var unknown = new CompoundTag();
                unknown.putString("Name", "missing_mod:removed_block");
                decor.put("14", unknown);
                var clone = Starship.CABIN.get().create(level);
                clone.load(tag);
                check(clone.saveWithoutId(new CompoundTag()).getCompound("Decor").equals(decor), "lost missing block");
            }
            case 40 -> {
                ship.control(pilot, "stop");
                level.setBlock(room.pos(LAMP), Blocks.REDSTONE_LAMP.defaultBlockState().setValue(RedstoneLampBlock.LIT, true),
                        Block.UPDATE_CLIENTS | Block.UPDATE_KNOWN_SHAPE);
                level.scheduleTick(room.pos(LAMP), Blocks.REDSTONE_LAMP, 160);
                ship.leave(pilot, false);
            }
            case 160, 240 -> {
                check(room == null && CabinColumns.of(level).size() == 0, "idle column leak");
                check(ship.blocks().get(LAMP).getValue(RedstoneLampBlock.LIT), "scheduled offline work");
            }
            case 245 -> {
                pilot.setPos(ship.position());
                check(ship.board(pilot), "wake");
                room = ship.workshop();
                check(((Container) room.machine(RECEIVER)).countItem(Items.EMERALD) == 1, "inventory did not resume");
                check(level.getBlockTicks().hasScheduledTick(room.pos(LAMP), Blocks.REDSTONE_LAMP), "lost scheduled tick");
            }
            case 280 -> check(room.state(LAMP).getValue(RedstoneLampBlock.LIT), "tick fired early");
            case 325 -> check(!room.state(LAMP).getValue(RedstoneLampBlock.LIT), "tick never fired");
        }
    }

    private WorkshopChecks() {}
}
