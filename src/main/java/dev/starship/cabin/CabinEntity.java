package dev.starship.cabin;

import dev.starship.core.geometry.Box;
import dev.starship.core.geometry.Cell;
import dev.starship.core.geometry.Point;
import dev.starship.core.geometry.Pose;
import dev.starship.platform.ShipAccess;
import dev.starship.space.cabin.Deck;
import dev.starship.space.cabin.Route;
import dev.starship.space.cabin.Walker;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import net.minecraft.core.SectionPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.network.syncher.EntityDataAccessor;
import net.minecraft.network.syncher.EntityDataSerializers;
import net.minecraft.network.syncher.SynchedEntityData;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

/** Opt-in test platform. Local bodies are canonical. The world pose is applied exactly once per tick. */
public final class CabinEntity extends Entity {
    private static EntityDataAccessor<CompoundTag> tagKey() {
        return SynchedEntityData.defineId(CabinEntity.class, EntityDataSerializers.COMPOUND_TAG);
    }
    private static final List<EntityDataAccessor<CompoundTag>> LAYERS = List.of(tagKey(), tagKey(), tagKey());
    private static final EntityDataAccessor<CompoundTag> MEMBERS = tagKey();
    private static final EntityDataAccessor<Float> HEADING =
            SynchedEntityData.defineId(CabinEntity.class, EntityDataSerializers.FLOAT);
    private static final EntityDataAccessor<Integer> EPOCH =
            SynchedEntityData.defineId(CabinEntity.class, EntityDataSerializers.INT);
    private static final EntityDataAccessor<Integer> REVISION =
            SynchedEntityData.defineId(CabinEntity.class, EntityDataSerializers.INT);
    private static final String SESSION = "StarshipCabin";
    private final CabinLayout layout = new CabinLayout();
    final CabinTravel flight = new CabinTravel(this);
    private final LooseCargo drops = new LooseCargo();
    private final Map<UUID, Member> crew = new HashMap<>();
    private Workshop room;
    private boolean equipped, fixed;
    private UUID pilot;
    private Vec3 target;
    private int idle;

    private static final class Member {
        final ServerPlayer player;
        final Walker body;
        float yaw, pitch;
        int keys, lastInput, lastClick = -10;

        Member(ServerPlayer player, Point feet) {
            this.player = player;
            body = new Walker(feet);
        }
    }

    public CabinEntity(EntityType<? extends CabinEntity> type, Level level) {
        super(type, level);
        noPhysics = true;
    }

    @Override protected void defineSynchedData(SynchedEntityData.Builder data) {
        LAYERS.forEach(key -> data.define(key, new CompoundTag()));
        data.define(MEMBERS, new CompoundTag()).define(HEADING, 0f).define(EPOCH, 0).define(REVISION, 0);
    }

    @Override public void onSyncedDataUpdated(EntityDataAccessor<?> key) {
        super.onSyncedDataUpdated(key);
        if (level().isClientSide && LAYERS.contains(key)) {
            int layer = LAYERS.indexOf(key);
            layout.apply(layer, entityData.get(LAYERS.get(layer)));
        }
    }

    public Pose pose() { return new Pose(getX(), getY(), getZ(), heading()); }
    public float heading() { return entityData.get(HEADING); }
    public int epoch() { return entityData.get(EPOCH); }
    public int revision() { return entityData.get(REVISION); }
    public Map<Cell, BlockState> blocks() { return layout.view; }
    public boolean activeRoom() { return room != null; }
    Workshop workshop() { return room; }
    public boolean travelling() { return flight.transferring(); }
    public boolean running() { return flight.moving(); }
    @Override public AABB getBoundingBoxForCulling() { return CabinTravel.bounds(pose()).inflate(1); }

    public boolean prepare(boolean stationary) {
        fixed = stationary;
        entityData.set(HEADING, getYRot());
        return level().dimension() != Workshop.KEY && flight.clear(CabinTravel.bounds(pose()));
    }

    void moveCabin(Pose next) {
        setPos(next.x(), next.y(), next.z());
        setYRot(Mth.wrapDegrees((float) next.yaw()));
        entityData.set(HEADING, getYRot());
    }

    @Override public void lerpTo(double x, double y, double z, float yaw, float pitch, int steps) {
        target = new Vec3(x, y, z);
        if (target.distanceToSqr(position()) > 256) {
            setPos(target);
            setOldPosAndRot();
            target = null;
        }
    }

    @Override public double lerpTargetX() { return target == null ? getX() : target.x; }
    @Override public double lerpTargetY() { return target == null ? getY() : target.y; }
    @Override public double lerpTargetZ() { return target == null ? getZ() : target.z; }

    static CompoundTag encode(Point p) {
        var tag = new CompoundTag();
        tag.putDouble("x", p.x());
        tag.putDouble("y", p.y());
        tag.putDouble("z", p.z());
        return tag;
    }

    static Point decode(CompoundTag tag) {
        return new Point(tag.getDouble("x"), tag.getDouble("y"), tag.getDouble("z"));
    }

    @Override protected void addAdditionalSaveData(CompoundTag data) {
        data.putInt("Transfers", epoch());
        data.putBoolean("Fixed", fixed);
        data.putBoolean("Equipped", equipped);
        data.put("Decor", layout.save(equipped));
        data.put("Loose", drops.save());
    }

    @Override protected void readAdditionalSaveData(CompoundTag data) {
        entityData.set(EPOCH, data.getInt("Transfers"));
        fixed = data.getBoolean("Fixed");
        equipped = data.getBoolean("Equipped");
        entityData.set(HEADING, getYRot());
        layout.load(data.getCompound("Decor"));
        drops.load(data.getCompound("Loose"));
        for (int i = 0; i < 3; i++) publish(i);
    }

    public boolean contains(Player p) {
        if (level().isClientSide) return entityData.get(MEMBERS).contains(p.getStringUUID());
        var m = crew.get(p.getUUID());
        return m != null && m.player == p;
    }

    public Point feet(Player p) {
        if (!contains(p)) return null;
        return level().isClientSide ? decode(entityData.get(MEMBERS).getCompound(p.getStringUUID()))
                : crew.get(p.getUUID()).body.feet();
    }

    public static CabinEntity current(ServerPlayer player) {
        var tag = player.getPersistentData().getCompound(SESSION);
        return tag.hasUUID("ship") && player.serverLevel().getEntity(tag.getUUID("ship")) instanceof CabinEntity c
                && c.contains(player) ? c : null;
    }

    public static void recover(ServerPlayer player) {
        if (player.tickCount > 120 || player.tickCount % 5 != 0 || !player.getPersistentData().contains(SESSION)) return;
        var tag = player.getPersistentData().getCompound(SESSION);
        if (tag.hasUUID("ship") && player.serverLevel().getEntity(tag.getUUID("ship")) instanceof CabinEntity c
                && !c.contains(player) && c.distanceToSqr(player) < 100) c.board(player, decode(tag));
    }

    private void publishCrew() {
        var data = new CompoundTag();
        for (var m : crew.values()) {
            var entry = encode(m.body.feet());
            entry.putBoolean("ground", m.body.supported());
            data.put(m.player.getStringUUID(), entry);
            var saved = entry.copy();
            saved.putUUID("ship", getUUID());
            m.player.getPersistentData().put(SESSION, saved);
        }
        entityData.set(MEMBERS, data);
    }

    public boolean supported(Player p) {
        return contains(p) && (level().isClientSide ? entityData.get(MEMBERS).getCompound(p.getStringUUID()).getBoolean("ground")
                : crew.get(p.getUUID()).body.supported());
    }

    public boolean board(ServerPlayer player) { return board(player, null); }

    private boolean board(ServerPlayer p, Point saved) {
        if (!ShipAccess.operate(p) || p.level() != level() || p.isPassenger() || current(p) != null
                || crew.size() >= 8 || flight.transferring() || distanceToSqr(p) > 64 * 64 || isRemoved()) return false;
        if (equipped && room == null && !connect(false)) return false;
        Point entry = saved != null && free(saved) ? saved : null;
        for (int z = -2; entry == null && z <= 3; z++) {
            for (int x : new int[]{0, 1, -1, 2, -2, 3, -3}) {
                var at = new Point(x, 0, z + .5);
                if (free(at)) { entry = at; break; }
            }
        }
        if (entry == null) return false;
        if (pilot == null) pilot = p.getUUID();
        Member m = new Member(p, entry);
        m.body.step(layout.deck, 0, 0);
        crew.put(p.getUUID(), m);
        p.closeContainer();
        p.getAbilities().flying = false;
        p.onUpdateAbilities();
        publishCrew();
        project(m, true);
        return true;
    }

    private boolean free(Point at) {
        if (!layout.deck.fits(at)) return false;
        var box = new Walker(at).bounds();
        return crew.values().stream().noneMatch(m -> m.body.bounds().intersects(box));
    }

    public void leave(ServerPlayer p, boolean exit) {
        if (!contains(p)) return;
        flight.left(p.getUUID());
        crew.remove(p.getUUID());
        if (p.getUUID().equals(pilot)) {
            if (!flight.transferring()) flight.stop();
            pilot = crew.keySet().stream().findFirst().orElse(null);
        }
        if (!p.hasDisconnected()) {
            p.getPersistentData().remove(SESSION);
            p.closeContainer();
            if (exit && p.level() == level() && ShipAccess.operate(p)) {
                p.getAbilities().flying = true;
                p.onUpdateAbilities();
                var out = pose().world(new Point(0, 4, 0));
                p.connection.teleport(out.x(), out.y(), out.z(), p.getYRot(), p.getXRot());
            }
        }
        publishCrew();
    }

    public boolean control(ServerPlayer p, String action) {
        if (!contains(p) || !ShipAccess.operate(p)) return false;
        if (action.equals("leave")) { leave(p, true); return true; }
        if (!p.getUUID().equals(pilot)) return false;
        return switch (action) {
            case "line" -> !fixed && flight.run(Route.LINE);
            case "orbit" -> !fixed && flight.run(Route.ORBIT);
            case "stop", "cancel" -> flight.stop();
            case "rig" -> !equipped && canInstall() && connect(true);
            case "load" -> room != null && room.load();
            case "transfer" -> !fixed && readyToMove() && flight.depart(crew.keySet());
            default -> false;
        };
    }

    private boolean canInstall() {
        for (var cell : Workshop.RIG)
            if (layout.view.containsKey(cell) || occupied(cell, 1)) return false;
        return true;
    }

    private boolean connect(boolean create) {
        room = Workshop.open(this, create);
        if (room == null) return false;
        equipped = true;
        refresh();
        return true;
    }

    private void refresh() {
        int changed = 0;
        for (var c : Workshop.RIG) if (layout.put(c, room.state(c))) changed |= 1 << c.y();
        for (int i = 0; i < 3; i++) if ((changed & (1 << i)) != 0) publish(i);
    }

    private void publish(int layer) {
        entityData.set(LAYERS.get(layer), layout.snapshot(layer));
        entityData.set(REVISION, revision() + 1);
    }

    private boolean occupied(Cell c, double h) {
        var box = Deck.bounds(c, h);
        return crew.values().stream().anyMatch(m -> m.body.bounds().intersects(box));
    }

    public Deck.Hit look(Player p, float yaw, float pitch) {
        var feet = feet(p);
        if (feet == null) return null;
        return layout.deck.ray(new Point(feet.x(), feet.y() + p.getEyeHeight(), feet.z()),
                yaw, pitch, Math.min(5, p.blockInteractionRange()));
    }

    private boolean interactive(Cell cell) {
        var state = layout.view.get(cell);
        return state != null && (state.is(Blocks.CHEST) || state.is(Blocks.HOPPER) || state.is(Blocks.FURNACE));
    }

    public record Preview(Box bounds, boolean placement) {}

    /** Display the same shape the server will use. A container takes priority over held blocks. */
    public Preview preview(Player p) {
        var hit = look(p, p.getYRot() - heading(), p.getXRot());
        if (hit == null) return null;
        var material = CabinLayout.material(p.getMainHandItem());
        if (material != null && !interactive(hit.block())) {
            var targetCell = hit.adjacent();
            if (targetCell == null || !Deck.inside(targetCell) || layout.view.containsKey(targetCell)) return null;
            var box = Deck.bounds(targetCell, CabinLayout.height(material));
            if (new Walker(feet(p)).bounds().intersects(box)) return null;
            return new Preview(box, true);
        }
        return Deck.inside(hit.block()) ? new Preview(Deck.bounds(hit.block(), layout.deck.height(hit.block())), false) : null;
    }

    public boolean handles(Player p, Deck.Hit hit, boolean use) {
        if (hit == null) return false;
        if (!use) return Deck.inside(hit.block());
        return interactive(hit.block()) || CabinLayout.material(p.getMainHandItem()) != null;
    }

    private boolean valid(Member m) {
        var p = m.player;
        return p.level() == level() && !p.hasDisconnected() && ShipAccess.operate(p)
                && !p.isPassenger() && p.distanceToSqr(this) <= 100;
    }

    boolean canUse(Player player, Cell c, BlockEntity machine) {
        if (!contains(player) || isRemoved() || room == null || machine.isRemoved() || room.machine(c) != machine)
            return false;
        var m = crew.get(player.getUUID());
        if (!valid(m)) return false;
        var hit = look(player, m.yaw, m.pitch);
        return hit != null && c.equals(hit.block());
    }

    void input(ServerPlayer p, CabinInput input) {
        if (!contains(p) || !Float.isFinite(input.yaw()) || !Float.isFinite(input.pitch())
                || input.epoch() != epoch() || Math.abs(input.pitch()) > 90) return;
        var m = crew.get(p.getUUID());
        if (!valid(m)) return;
        flight.acknowledge(p.getUUID(), input.epoch());
        m.keys = input.keys() & 31;
        m.lastInput = tickCount;
        m.yaw = Mth.wrapDegrees(input.yaw());
        m.pitch = input.pitch();
        if (input.action() == CabinInput.MOVE || input.revision() != revision()
                || tickCount - m.lastClick < 2 || p.containerMenu != p.inventoryMenu) return;
        m.lastClick = tickCount;
        var hit = look(p, m.yaw, m.pitch);
        if (hit == null || CabinInput.code(hit.block()) != input.block()
                || CabinInput.code(hit.adjacent()) != input.adjacent()) return;
        Cell cell = hit.block();
        if (input.action() == CabinInput.BREAK) {
            if (!Deck.inside(cell) || (equipped && Workshop.RIG.contains(cell))) return;
            if (layout.put(cell, Blocks.AIR.defaultBlockState())) publish(cell.y());
        } else if (input.action() == CabinInput.USE) {
            if (room != null && interactive(cell)) {
                CabinMenus.open(this, room, p, cell);
                return;
            }
            var state = CabinLayout.material(p.getMainHandItem());
            var to = hit.adjacent();
            if (state == null || to == null || !Deck.inside(to) || layout.view.containsKey(to)
                    || occupied(to, CabinLayout.height(state))) return;
            if (layout.put(to, state)) publish(to.y());
        }
    }

    public void toss(ServerPlayer p, ItemEntity item) {
        var m = crew.get(p.getUUID());
        if (m != null && valid(m)) drops.toss(item, m.body, m.yaw, layout.deck);
    }

    boolean readyToMove() {
        return (!equipped || room != null) && drops.ready((ServerLevel) level()) && crew.values().stream().allMatch(this::valid);
    }

    void notice(String message) {
        for (var m : crew.values()) m.player.displayClientMessage(Component.translatable("starship.g0." + message), true);
    }

    private void project(Member m, boolean relocate) {
        var p = m.player;
        var world = pose().world(m.body.feet());
        boolean moved = p.distanceToSqr(world.x(), world.y(), world.z()) > 1e-12;
        float facing = heading() + m.yaw;
        p.setDeltaMovement(Vec3.ZERO);
        p.resetFallDistance();
        p.setOnGround(m.body.supported());
        if (relocate) p.connection.teleport(world.x(), world.y(), world.z(), facing, m.pitch);
        else {
            p.setPos(world.x(), world.y(), world.z());
            p.setYRot(facing);
            p.setXRot(m.pitch);
        }
        p.setYHeadRot(facing);
        // ChunkMap.move visits every tracked entity. Never walk that list for a stationary cabin.
        if (relocate || (moved && ((tickCount & 3) == 0 || !SectionPos.of(p).equals(p.getLastSectionPos()))))
            p.serverLevel().getChunkSource().move(p);
    }

    @Override public void tick() {
        super.tick();
        if (level().isClientSide) {
            if (target != null) { setPos(target); target = null; }
            setYRot(heading());
            return;
        }
        if (equipped && room == null && tickCount == 1) connect(false);
        if (room != null) {
            if (tickCount % 30 == 0) room.renew();
            if (tickCount % 2 == 0) refresh();
        }
        for (Member m : List.copyOf(crew.values())) if (!valid(m)) leave(m.player, false);
        boolean committed = flight.tick(crew.keySet());
        if (committed) entityData.set(EPOCH, epoch() + 1);
        boolean changed = false;
        for (var m : crew.values()) {
            var old = m.body.feet();
            boolean ground = m.body.supported();
            int keys = tickCount - m.lastInput > 12 ? 0 : m.keys;
            m.body.step(layout.deck, keys, m.yaw);
            changed |= ground != m.body.supported() || !old.equals(m.body.feet());
            project(m, committed);
        }
        if (changed) publishCrew();
        drops.tick(this, layout.deck);
        if (crew.isEmpty() && room != null) {
            if (++idle >= 100) { room.close(); room = null; }
        } else idle = 0;
    }

    @Override public void onRemovedFromLevel() {
        flight.release();
        if (!level().isClientSide && getRemovalReason() != null && getRemovalReason().shouldDestroy()) {
            for (var m : List.copyOf(crew.values())) leave(m.player, true);
        }
        if (room != null) { room.close(); room = null; }
        super.onRemovedFromLevel();
    }
}
