package dev.starship.cabin;

import com.mojang.logging.LogUtils;
import dev.starship.core.geometry.Cell;
import java.util.function.Consumer;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.neoforged.neoforge.network.PacketDistributor;

/** Lifecycle of a single cabin. An active grid or a sleeping snapshot owns the machines, never both. */
final class CabinInterior {
    private static final int IDLE_TICKS = 100;
    private final CabinEntity ship;
    final CabinLayout layout = new CabinLayout();
    CabinSurface surface;
    private final CabinDelta.Assembly assembly = new CabinDelta.Assembly();
    private Workshop room;
    private CabinGrid mirror;
    private CompoundTag sleeping = new CompoundTag();
    private CompoundTag unreadableLayout;
    private int storedPlan;
    private boolean legacy, demo, failed, imported, retireOnRestore;
    private int idle, revision;

    CabinInterior(CabinEntity ship) { this.ship = ship; }
    Workshop room() { return room; }
    CabinGrid grid() { return room == null ? mirror : room.grid; }
    int revision() { return revision; }
    boolean ready() { return room != null || (!failed && !legacy && sleeping.isEmpty() && layout.view.isEmpty()); }

    void load(CompoundTag data) {
        close();
        legacy = data.getBoolean("Equipped");
        demo = legacy || data.getBoolean("Demo");
        imported = false;
        retireOnRestore = !legacy && data.getBoolean("RetireLegacy");
        sleeping = data.getCompound("Workshop").copy();
        var decor = data.getCompound("Decor");
        storedPlan = data.getInt("SpacePlan");
        var plan = CabinPlan.byId(storedPlan);
        layout.clear();
        layout.configure(plan == null ? CabinPlan.TRIAL : plan);
        unreadableLayout = plan != null && layout.load(decor) ? null : decor.copy();
        failed = unreadableLayout != null;
        if (failed) layout.clear();
        if (failed) LogUtils.getLogger().warn("Preserving unrecognized layout on cabin {}", ship.getUUID());
    }

    void save(CompoundTag data) {
        refresh();
        if (legacy) data.putBoolean("Equipped", true);
        if (demo) data.putBoolean("Demo", true);
        if (imported || retireOnRestore) data.putBoolean("RetireLegacy", true);
        int id = failed ? storedPlan : layout.plan().id;
        if (id != 0) data.putInt("SpacePlan", id);
        data.put("Decor", unreadableLayout == null ? layout.save() : unreadableLayout.copy());
        var machines = room == null ? sleeping : room.grid.snapshot();
        if (!machines.isEmpty()) data.put("Workshop", room == null ? machines.copy() : machines);
    }

    boolean connect() {
        if (room != null) return true;
        if (failed) return false;
        try {
            room = legacy ? LegacyRig.importRoom(ship, layout) : Workshop.open(ship, sleeping);
            if (room == null) return false;
            layout.rebuild(room.grid);
        } catch (RuntimeException error) {
            if (room != null) {
                room.close();
                room = null;
            }
            failed = true;
            LogUtils.getLogger().error("Preserving unavailable cabin {}", ship.getUUID(), error);
            return false;
        }
        if (legacy) imported = true;
        if (retireOnRestore && !sleeping.isEmpty() && LegacyRig.retire(ship)) retireOnRestore = false;
        sleeping = new CompoundTag();
        legacy = false;
        idle = 0;
        publish(true);
        return true;
    }

    boolean installCourse() {
        if (!connect() || !room.installCourse()) return false;
        publish(false);
        return true;
    }

    boolean installDemo() {
        if (demo || !connect() || !room.installDemo()) return false;
        demo = true;
        publish(false);
        return true;
    }

    boolean loadDemo() { return demo && room != null && room.load(); }

    private void refresh() {
        if (room != null && room.update(layout)) revision++;
    }

    void pair(Consumer<CustomPacketPayload> builder) {
        refresh();
        CabinDelta.capture(ship, room == null ? null : room.grid, true, revision, builder);
    }

    void publish(boolean reset) {
        if (!reset && (room == null || room.grid.dirty.isEmpty())) return;
        refresh();
        CabinDelta.capture(ship, room == null ? null : room.grid, reset, revision,
                frame -> PacketDistributor.sendToPlayersTrackingEntity(ship, frame));
        if (room != null) room.grid.dirty.clear();
    }

    void tick(boolean occupied) {
        if (room == null) return;
        if (occupied) idle = 0;
        else if (++idle >= IDLE_TICKS) {
            close();
            publish(true);
            return;
        }
        publish(false);
    }

    void close() {
        assembly.clear();
        if (mirror != null) {
            mirror.close();
            mirror = null;
        }
        if (room != null) {
            refresh();
            sleeping = room.grid.snapshot();
            room.close();
            room = null;
        }
    }

    /** A new, empty hull has no block pages until its first real use. */
    boolean prepareMirror(int slot) {
        if (mirror != null) return true;
        if (slot < 0 || !layout.view.isEmpty()) return false;
        mirror = CabinGrid.open(ship, slot, new CompoundTag());
        return true;
    }

    boolean accept(CabinDelta msg) {
        if (!ship.level().isClientSide) return false;
        var changes = assembly.append(msg);
        if (changes == null) return false;
        if (msg.reset()) {
            close();
            layout.clear();
            layout.configure(msg.plan());
            surface = new CabinSurface(msg.plan().size);
            if (msg.slot() >= 0) mirror = CabinGrid.open(ship, msg.slot(), new CompoundTag());
        } else if (surface == null || layout.plan() != msg.plan() || (mirror == null ? -1 : mirror.address.slot()) != msg.slot()) return false;
        revision = msg.revision();
        for (var edit : changes) {
            if (mirror != null && layout.view.get(edit.cell()) != edit.state())
                mirror.mirror(mirror.pos(edit.cell()), edit.state());
        }
        // Some machines look up neighbours while applying their update tag.
        for (var edit : changes) {
            if (edit.visual() == null) continue;
            var machine = visual(edit.cell());
            if (machine != null) machine.handleUpdateTag(edit.visual(), ship.registryAccess());
        }
        // A block's shape may depend on its own and its neighbours' block entity data.
        for (var edit : changes) {
            var before = layout.view.get(edit.cell());
            // Do not resurrect an in-flight removal on a machine sync or a lit-property change.
            if (!surface.pending.hidden(edit.cell())) {
                surface.change(edit.cell(), before, edit.state(), mirror);
            } else if (before == null || !edit.state().is(before.getBlock())) {
                surface.pending.changed(edit.cell());
                // The hidden cell is already absent from the page. A normal air acknowledgement
                // needs no second mesh rebuild, but water or another replacement must be drawn.
                if (!edit.state().isAir()) surface.change(edit.cell(), null, edit.state(), mirror);
            }
            layout.put(edit.cell(), edit.state(), mirror);
        }
        surface.settle();
        return true;
    }

    boolean predictRemoval(Cell cell, int request, int session) {
        var state = layout.view.get(cell);
        if (surface == null || state == null || !surface.pending.begin(cell, request, ship.epoch(), session, ship.tickCount))
            return false;
        surface.change(cell, state, Blocks.AIR.defaultBlockState(), mirror);
        surface.settle();
        return true;
    }

    private void restore(Cell cell) {
        var state = layout.view.get(cell);
        if (state != null) surface.change(cell, null, state, mirror);
    }

    void rejectRemoval(int request) {
        if (surface == null) return;
        var cell = surface.pending.reject(request);
        if (cell == null) return;
        restore(cell);
        surface.settle();
    }

    void expireRemovals(int session) {
        if (surface == null || !surface.pending.any()) return;
        surface.pending.expire(ship.epoch(), session, ship.tickCount, this::restore);
        surface.settle();
    }

    BlockEntity visual(Cell cell) {
        return mirror == null ? null : mirror.getBlockEntity(mirror.pos(cell));
    }
}
