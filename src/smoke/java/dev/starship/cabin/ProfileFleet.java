package dev.starship.cabin;

import com.mojang.authlib.GameProfile;
import dev.starship.Starship;
import dev.starship.platform.ArrivalTickets;
import dev.starship.space.cabin.Route;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import net.minecraft.core.BlockPos;
import net.minecraft.core.SectionPos;
import net.minecraft.network.protocol.game.ClientboundPlayerInfoUpdatePacket;
import net.minecraft.network.protocol.game.ClientboundPlayerInfoRemovePacket;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.Container;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.item.ItemStack;
import net.neoforged.neoforge.common.util.FakePlayer;

/** Server-thread fixture for the smoke source set. The camera stays at the same world point in every run. */
public final class ProfileFleet {
    private record Vessel(CabinEntity ship, FakePlayer pilot, boolean shell) {}
    private static final List<Vessel> fleet = new ArrayList<>();
    private static int step, ingots;
    private static long expectedRooms;

    public static void start(ServerLevel world, int mode) {
        step = 0;
        ingots = 0;
        expectedRooms = mode < 2 ? 0 : mode == 3 ? 4 : 1;
        for (int i = 0; i < (mode == 3 ? 4 : 1); i++) {
            var ship = Starship.CABIN.get().create(world);
            ship.moveTo(.5 + (i % 2) * 14, -40, 60.5 + (i / 2) * 14, 0, 0);
            if (!ship.prepare(false) || !world.addFreshEntity(ship)) throw new IllegalStateException("Profile spawn");
            var p = new FakePlayer(world, new GameProfile(UUID.randomUUID(), "G0Probe" + i)) {
                @Override public boolean hasPermissions(int level) { return level <= 2; }
                @Override public boolean isCreative() { return true; }
            };
            p.setPos(ship.position());
            world.getServer().getPlayerList().broadcastAll(ClientboundPlayerInfoUpdatePacket.createPlayerInitializing(List.of(p)));
            world.addNewPlayer(p);
            if (mode > 0 && !ship.board(p)) throw new IllegalStateException("Profile board");
            if (mode >= 2 && (!ship.control(p, "rig") || !ship.control(p, "load")))
                throw new IllegalStateException("Profile rig");
            fleet.add(new Vessel(ship, p, mode == 0));
        }
    }

    public static void tick() {
        for (Vessel vessel : fleet) {
            var ship = vessel.ship;
            if (ship.isRemoved() || (!vessel.shell && !ship.contains(vessel.pilot)))
                throw new IllegalStateException("Profile lost a vessel or pilot");
            if (vessel.shell) {
                // Match the passenger's chunk footprint without running the local cabin solver.
                var p = vessel.pilot;
                var at = ship.pose().world(new dev.starship.core.geometry.Point(0, 0, -1.5));
                p.setPos(at.x(), at.y(), at.z());
                p.setYRot(ship.heading());
                if ((ship.tickCount & 3) == 0 || !SectionPos.of(p).equals(p.getLastSectionPos()))
                    p.serverLevel().getChunkSource().move(p);
            }
            if (step % 600 == 0) ship.flight.run(Route.ORBIT);
            else if (!ship.running()) throw new IllegalStateException("Profile track interrupted at " + step);
            if (ship.activeRoom() && step % 40 == 0) {
                var furnace = (Container) ship.workshop().machine(Workshop.FURNACE);
                if (furnace.getItem(2).getCount() == 8) {
                    if (!furnace.getItem(2).is(net.minecraft.world.item.Items.IRON_INGOT))
                        throw new IllegalStateException("Unexpected profile result");
                    furnace.setItem(2, ItemStack.EMPTY);
                    ingots += 8;
                }
                ship.control(vessel.pilot, "load");
            }
        }
        step++;
    }

    static FakePlayer pilot() { return fleet.getFirst().pilot; }
    public static CabinEntity first() { return fleet.getFirst().ship; }

    public static String info(ServerLevel world) {
        var machineWorld = world.getServer().getLevel(Workshop.KEY);
        long rooms = fleet.stream().filter(v -> v.ship.activeRoom()).count();
        if (rooms != expectedRooms || rooms != CabinColumns.of(world).size()
                || step >= 3400 && ingots < rooms * 8) throw new IllegalStateException("Profile machines idle");
        return " steps=" + step + " activeRooms=" + rooms + " extractedIngots=" + ingots
                + " worldChunks=" + world.getChunkSource().getLoadedChunksCount()
                + " cabinColumns=" + CabinColumns.of(world).size()
                + " workshopChunks=" + machineWorld.getChunkSource().getLoadedChunksCount()
                + " arrivalColumns=" + ArrivalTickets.reservedColumns(world.getServer());
    }

    public static void stop(ServerLevel world) {
        for (Vessel vessel : fleet) {
            vessel.ship.leave(vessel.pilot, false);
            world.removePlayerImmediately(vessel.pilot, Entity.RemovalReason.DISCARDED);
            world.getServer().getPlayerList().broadcastAll(new ClientboundPlayerInfoRemovePacket(List.of(vessel.pilot.getUUID())));
            vessel.ship.discard();
        }
        fleet.clear();
        expectedRooms = 0;
    }

    public static boolean released(ServerLevel level) {
        var rooms = level.getServer().getLevel(Workshop.KEY);
        for (int slot = 0; slot < 5; slot++) {
            if (rooms.isPositionEntityTicking(new BlockPos((32 + slot * 8) * 16, 64, 512))) return false;
        }
        return CabinColumns.of(level).size() == 0 && ArrivalTickets.reservedColumns(level.getServer()) == 0;
    }

    private ProfileFleet() {}
}
