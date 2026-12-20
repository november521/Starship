package dev.starship.cabin;

import com.mojang.logging.LogUtils;
import dev.starship.core.geometry.Cell;
import java.util.function.Consumer;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.neoforged.neoforge.network.PacketDistributor;

/** Lifecycle of a single cabin. An active column or a sleeping snapshot owns the machines, never both. */
final class CabinInterior {
    private static final int IDLE_TICKS = 100;
    private final CabinEntity ship;
    final CabinLayout layout = new CabinLayout();
    private Workshop room;
    private CabinColumn mirror;
    private CompoundTag sleeping = new CompoundTag();
    private CompoundTag unreadableLayout;
    private boolean legacy, demo, failed, imported, retireOnRestore;
    private int idle, revision;

    CabinInterior(CabinEntity ship) { this.ship = ship; }
    Workshop room() { return room; }
    CabinColumn column() { return room == null ? mirror : room.column; }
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
        unreadableLayout = layout.load(decor) ? null : decor.copy();
        failed = unreadableLayout != null;
        if (failed) LogUtils.getLogger().warn("Preserving unrecognized layout on cabin {}", ship.getUUID());
    }

    void save(CompoundTag data) {
        refresh();
        if (legacy) data.putBoolean("Equipped", true);
        if (demo) data.putBoolean("Demo", true);
        if (imported || retireOnRestore) data.putBoolean("RetireLegacy", true);
        data.put("Decor", unreadableLayout == null ? layout.save() : unreadableLayout.copy());
        var machines = room == null ? sleeping : room.column.snapshot();
        if (!machines.isEmpty()) data.put("Workshop", room == null ? machines.copy() : machines);
    }

    boolean connect() {
        if (room != null) return true;
        if (failed) return false;
        try {
            room = legacy ? LegacyRig.importRoom(ship, layout) : Workshop.open(ship, sleeping);
            if (room == null) return false;
            layout.rebuild(room.column);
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
        builder.accept(CabinDelta.capture(ship, room == null ? null : room.column, true, revision));
    }

    void publish(boolean reset) {
        if (!reset && (room == null || room.column.dirty.isEmpty())) return;
        refresh();
        var snapshot = CabinDelta.capture(ship, room == null ? null : room.column, reset, revision);
        PacketDistributor.sendToPlayersTrackingEntity(ship, snapshot);
        if (room != null) room.column.dirty.clear();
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
        if (mirror != null) {
            mirror.close();
            mirror = null;
        }
        if (room != null) {
            refresh();
            sleeping = room.column.snapshot();
            room.close();
            room = null;
        }
    }

    void accept(CabinDelta msg) {
        if (!ship.level().isClientSide) return;
        if (msg.reset()) {
            close();
            layout.clear();
            if (msg.slot() >= 0) mirror = CabinColumn.open(ship, msg.slot(), new CompoundTag());
        } else if (mirror == null || mirror.address.slot() != msg.slot()) return;
        revision = msg.revision();
        for (var edit : msg.changes()) {
            if (mirror != null && layout.view.get(edit.cell()) != edit.state())
                mirror.setBlockState(mirror.pos(edit.cell()), edit.state(), false);
        }
        // Some machines look up neighbours while applying their update tag.
        for (var edit : msg.changes()) {
            if (edit.visual() == null) continue;
            var machine = visual(edit.cell());
            if (machine != null) machine.handleUpdateTag(edit.visual(), ship.registryAccess());
        }
        // A block's shape may depend on its own and its neighbours' block entity data.
        for (var edit : msg.changes()) layout.put(edit.cell(), edit.state(), mirror);
    }

    BlockEntity visual(Cell cell) {
        return mirror == null ? null : mirror.getBlockEntity(mirror.pos(cell));
    }
}
