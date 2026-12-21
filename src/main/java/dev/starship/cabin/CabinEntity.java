package dev.starship.cabin;

import dev.starship.core.geometry.Box;
import dev.starship.core.geometry.Cell;
import dev.starship.core.geometry.Point;
import dev.starship.core.geometry.Pose;
import dev.starship.platform.ShipAccess;
import dev.starship.space.cabin.Boarding;
import dev.starship.space.cabin.CellShape;
import dev.starship.space.cabin.Deck;
import dev.starship.space.cabin.Gangway;
import dev.starship.space.cabin.MotionInbox;
import dev.starship.space.cabin.Route;
import dev.starship.space.cabin.Walker;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.function.Consumer;
import java.util.function.Predicate;
import net.minecraft.core.Direction;
import net.minecraft.core.SectionPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.network.syncher.EntityDataAccessor;
import net.minecraft.network.syncher.EntityDataSerializers;
import net.minecraft.network.syncher.SynchedEntityData;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.EntitySelector;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.network.PacketDistributor;

/** Opt-in test platform. Local bodies are canonical. The world pose is applied exactly once per tick. */
public final class CabinEntity extends Entity {
    private static final EntityDataAccessor<Float> HEADING =
            SynchedEntityData.defineId(CabinEntity.class, EntityDataSerializers.FLOAT);
    private static final EntityDataAccessor<Integer> EPOCH =
            SynchedEntityData.defineId(CabinEntity.class, EntityDataSerializers.INT);
    private static final EntityDataAccessor<Integer> ADDRESS =
            SynchedEntityData.defineId(CabinEntity.class, EntityDataSerializers.INT);
    private static final String SESSION = CrewReturn.SESSION;
    private final CabinInterior interior = new CabinInterior(this);
    private final CabinLayout layout = interior.layout;
    final CabinTravel flight = new CabinTravel(this);
    final DeckResidents residents = new DeckResidents(this);
    final LooseCargo drops = new LooseCargo(this);
    public final CargoView cargo = new CargoView();
    private final Map<UUID, Member> crew = new LinkedHashMap<>();
    public final CabinDamage damage = new CabinDamage();

    public Cell cellAt(net.minecraft.core.BlockPos pos) {
        var grid = interior.grid();
        return grid == null || !grid.ticking(pos) ? null : grid.cell(pos);
    }

    public net.minecraft.world.phys.BlockHitResult target(Deck.Hit hit) {
        var grid = interior.grid();
        if (grid == null || hit == null || hit.adjacent() == null
                || !grid.size.contains(hit.block()) && !grid.size.contains(hit.adjacent())) return null;
        return CabinInteraction.inRoom(grid, hit);
    }

    public boolean helm(net.minecraft.core.BlockPos pos) {
        var grid = interior.grid();
        return grid != null && plan().atHelm(grid.cell(pos));
    }

    public net.minecraft.core.BlockPos storage(Cell c) {
        var grid = interior.grid();
        return grid != null && grid.size.contains(c) ? grid.pos(c) : null;
    }

    private final CrewView view = new CrewView();
    private boolean fixed;
    private UUID pilot, owner;
    private Vec3 target;
    Vec3 pendingCarry;

    public void finishDeparture(Player player) {
        if (pendingCarry == null) return;
        if (player != null && player.level() == level() && !contains(player) && !player.isPassenger()) {
            double drag = player.onGround() ? .546 : .91;
            player.setDeltaMovement(player.getDeltaMovement().add(pendingCarry.multiply(drag, .98, drag)));
        }
        pendingCarry = null;
    }

    private record Click(CabinInput input, ItemStack held, ItemStack offhand) {}

    private static final class Member {
        final ServerPlayer player;
        final Walker body;
        final CabinMining dig;
        final MotionInbox inputs = new MotionInbox();
        int session;
        CabinSeat seat;
        float yaw, pitch;
        int lastClick = -10;
        CabinInput passed;
        CrewDelta.Entry sent;
        boolean stepped;
        Pose departure;
        final ArrayDeque<Click> deferred = new ArrayDeque<>(MotionInbox.CAPACITY);

        Member(ServerPlayer player, Walker body) {
            this.player = player;
            dig = new CabinMining(player);
            this.body = body;
            session = player.getRandom().nextInt(Integer.MAX_VALUE) + 1;
        }

        CrewDelta.Entry snapshot(UUID pilot) {
            return new CrewDelta.Entry(player.getUUID(), session, inputs.acknowledged(),
                    player.getUUID().equals(pilot), yaw, pitch, body.state(), seat == null ? null : seat.link());
        }
    }

    public CabinEntity(EntityType<? extends CabinEntity> type, Level level) {
        super(type, level);
        noPhysics = true;
    }

    @Override protected void defineSynchedData(SynchedEntityData.Builder data) {
        data.define(HEADING, 0f).define(EPOCH, 0).define(ADDRESS, -1);
    }

    @Override public void sendPairingData(ServerPlayer player, Consumer<CustomPacketPayload> builder) {
        interior.pair(builder);
        drops.pair(builder);
        residents.pair(builder);
        builder.accept(new CrewDelta(getId(), getUUID(), epoch(), true, crew.values().stream().map(m -> m.snapshot(pilot)).toList()));
        for (var member : crew.values()) member.dig.pair(this, builder);
    }

    void accept(CabinDelta delta) {
        int previous = revision();
        if (!interior.accept(delta)) return;
        if (delta.reset()) {
            damage.clear();
            CabinColumns.of(level()).docks.update(this);
        } else damage.changed(blocks());
        // Inventory, light and progress changes do not alter a previously predicted step.
        if (delta.reset() || revision() != previous) view.edited(layout.deck);
    }

    void accept(CrewDelta delta) {
        var size = plan().size;
        for (var entry : delta.members()) {
            var at = entry.state().feet();
            if (entry.seat() != null && !size.contains(entry.seat().cell())) return;
            if (Math.abs(at.x()) > size.halfWidth() || at.z() > size.halfLength()
                    || at.z() < size.minZ() - (plan().opening == null ? 0 : Gangway.EXTRA)
                    || at.y() > size.height() - 1.49) return;
        }
        if (delta.full()) view.untrack(this);
        view.accept(layout.deck, delta);
        var owners = CabinColumns.of(level()).occupants;
        for (var entry : delta.members()) owners.put(entry.player(), this);
    }

    private CabinSeat.Link mount(Player player) {
        if (!player.isPassenger()) return null;
        if (level().isClientSide) return view.mount(player);
        var seat = CabinSeat.of(player.getVehicle());
        return seat != null && seat.ship() == this ? seat.link() : null;
    }

    public boolean seated(Player player) { return mount(player) != null; }

    public void carryRider(Player player) {
        var link = mount(player);
        if (link != null) link.carry(this, player);
    }

    public boolean advanceRemote(Player player, boolean reset) { return view.advanceRemote(player, reset); }

    public float viewYaw(Player player) { return view.yaw(player); }
    public float viewPitch(Player player) { return view.pitch(player); }

    public Cell supportingCell(Point feet) {
        return layout.deck.support(feet.x(), feet.y(), feet.z(), Walker.RADIUS);
    }

    public boolean standingFits(Player player) {
        var at = feet(player);
        return at != null && layout.deck.fits(at);
    }

    public boolean isPilot(Player player) {
        return level().isClientSide ? view.pilot(player) : contains(player) && player.getUUID().equals(pilot);
    }

    public int session(Player p) { return view.session(p); }

    public int latestInput(Player player) { return view.latest(player); }

    public int predict(Player player, int keys, float yaw) {
        return view.predict(interior, player, keys, yaw, epoch());
    }

    public Walker.State motion(Player p) {
        if (level().isClientSide) return view.state(p);
        var m = crew.get(p.getUUID());
        return m != null && m.player == p ? m.body.state() : null;
    }

    public CabinSurface surface() { return interior.surface; }

    public boolean hidden(Cell cell) {
        return surface() != null && surface().pending.hidden(cell);
    }

    public boolean predictRemoval(Cell cell, int request, Player player) {
        return level().isClientSide && interior.predictRemoval(cell, request, session(player));
    }

    void rejectRemoval(int request) { interior.rejectRemoval(request); }

    public void expireRemovals(Player player) { interior.expireRemovals(player == null ? 0 : session(player)); }

    public BlockEntity visual(Cell cell) { return interior.visual(cell); }
    public Pose pose() { return new Pose(getX(), getY(), getZ(), heading()); }
    // Network metadata can arrive between client ticks. Latch yaw together with the position.
    public float heading() { return level().isClientSide ? getYRot() : entityData.get(HEADING); }
    public int epoch() { return entityData.get(EPOCH); }
    public int revision() { return interior.revision(); }
    public Map<Cell, BlockState> blocks() { return layout.view; }
    public DeckResidents.Metrics residentMetrics() { return residents.metrics(); }
    public boolean activeRoom() { return interior.room() != null; }
    Workshop workshop() { return interior.room(); }
    public boolean travelling() { return flight.transferring(); }
    public boolean running() { return flight.moving(); }
    @Override public boolean shouldRenderAtSqrDistance(double distanceSquared) {
        // The 1x1 anchor is deliberately small. It is not the size of a hangar.
        if (plan() == CabinPlan.TRIAL || plan() == CabinPlan.DOCK)
            return super.shouldRenderAtSqrDistance(distanceSquared);
        double reach = getType().clientTrackingRange() * 16.0 * getViewScale();
        return distanceSquared < reach * reach;
    }

    @Override public AABB getBoundingBoxForCulling() { return flight.bounds(pose()).inflate(1); }

    public CabinPlan plan() { return layout.plan(); }
    Deck deck() { return layout.deck; }
    CabinGrid wetGrid() { return layout.hasFluids() ? interior.grid() : null; }
    public boolean hasFluids() { return layout.hasFluids(); }

    public boolean prepareDock(ServerPlayer issuer, CabinPlan type) {
        if (type.opening == null || !ShipAccess.operate(issuer) || issuer.level() != level() || !prepare(false, type))
            return false;
        owner = issuer.getUUID();
        return true;
    }

    public boolean nearby(Entity entity, double padding) {
        return entity.distanceToSqr(this) <= (padding == 2 ? plan().reachSquared : plan().size.radiusSquared(padding));
    }

    public boolean prepare(boolean stationary) { return prepare(stationary, CabinPlan.TRIAL); }

    public boolean prepare(boolean stationary, CabinPlan plan) {
        if (isAddedToLevel() || activeRoom()) return false;
        layout.configure(plan);
        fixed = stationary;
        entityData.set(HEADING, getYRot());
        return level().dimension() != Workshop.KEY && flight.clear(flight.bounds(pose()));
    }

    void moveCabin(Pose next) {
        setPos(next.x(), next.y(), next.z());
        setYRot(Mth.wrapDegrees((float) next.yaw()));
        entityData.set(HEADING, getYRot());
        if (!level().isClientSide || plan().opening != null) CabinColumns.of(level()).docks.update(this);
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
        if (owner != null) data.putUUID("DockOwner", owner);
        interior.save(data);
        data.put("Loose", drops.save());
        if (residents.occupied()) data.put("Residents", residents.save());
    }

    @Override protected void readAdditionalSaveData(CompoundTag data) {
        entityData.set(EPOCH, data.getInt("Transfers"));
        fixed = data.getBoolean("Fixed");
        owner = data.hasUUID("DockOwner") ? data.getUUID("DockOwner") : null;
        entityData.set(HEADING, getYRot());
        interior.load(data);
        drops.load(data.getCompound("Loose"), plan().size);
        residents.load(data.getCompound("Residents"));
    }

    public boolean contains(Player p) {
        if (level().isClientSide) return view.session(p) != 0;
        var m = crew.get(p.getUUID());
        return m != null && m.player == p;
    }

    public Point feet(Player p) {
        // The reserved standing position is for collision and login. Aim from the real passenger.
        var link = mount(p);
        if (link != null) {
            var origin = link.origin();
            return new Point(origin.x(), origin.y() + (p.getY() - p.getVehicle().getY()), origin.z());
        }
        var state = motion(p);
        return state == null ? null : state.feet();
    }

    public static CabinEntity current(Player player) {
        var cabin = CabinColumns.of(player.level()).occupants.get(player.getUUID());
        return cabin != null && cabin.contains(player) && !cabin.isRemoved() ? cabin : null;
    }

    private void publishCrew(boolean full) {
        List<CrewDelta.Entry> updates = null;
        for (var m : crew.values()) {
            var entry = m.snapshot(pilot);
            if (!full && entry.equals(m.sent)) continue;
            if (m.sent == null || m.sent.pilot() != entry.pilot() || !m.sent.state().feet().equals(entry.state().feet())
                    || m.sent.yaw() != m.yaw || m.sent.pitch() != m.pitch) {
                var saved = encode(entry.state().feet());
                saved.putUUID("ship", getUUID());
                saved.putString("Dimension", level().dimension().location().toString());
                saved.putBoolean("Pilot", entry.pilot());
                saved.putFloat("Yaw", m.yaw);
                saved.putFloat("Pitch", m.pitch);
                m.player.getPersistentData().put(SESSION, saved);
            }
            m.sent = entry;
            if (updates == null) updates = new ArrayList<>();
            updates.add(entry);
        }
        if (full || updates != null)
            PacketDistributor.sendToPlayersTrackingEntity(this, new CrewDelta(getId(), getUUID(), epoch(), full,
                    updates == null ? List.of() : List.copyOf(updates)));
    }

    public static String activity(Walker.State state) {
        if (!state.supported()) return "air";
        if (state.crouching()) return "sneak";
        if (state.sprinting()) return "sprint";
        return state.vx() != 0 || state.vz() != 0 ? "walk" : "still";
    }

    public boolean supported(Player p) {
        var state = motion(p);
        return state != null && state.supported();
    }

    /** Vanilla uses onGround for mining and verticalCollisionBelow for the previous movement contact.
     * Reproduce both from the same authoritative deck test without granting flight to the player.
     */
    public static void applyFooting(Player player, boolean grounded) {
        player.verticalCollisionBelow = grounded;
        if (player.onGround() != grounded) player.setOnGround(grounded);
    }

    public boolean board(ServerPlayer player) { return board(player, null); }

    boolean board(ServerPlayer p, Point saved) {
        if (!ShipAccess.aboard(p) || p.level() != level() || p.isPassenger() || current(p) != null
                || crew.size() >= CrewDelta.LIMIT || flight.transferring() || distanceToSqr(p) > 64 * 64 || isRemoved()) return false;
        if (!interior.ready() && !interior.connect()) {
            p.displayClientMessage(Component.translatable("starship.read_only"), false);
            return false;
        }
        var entry = Boarding.find(layout.deck, saved,
                box -> crew.values().stream().anyMatch(m -> m.body.bounds().intersects(box)));
        if (entry == null) return false;
        if (pilot == null && plan().opening == null) pilot = p.getUUID();
        Member m = new Member(p, entry);
        if (saved != null) {
            var stored = p.getPersistentData().getCompound(SESSION);
            if (pilot == null && ShipAccess.operate(p) && stored.getBoolean("Pilot") && p.getUUID().equals(owner)) pilot = p.getUUID();
            float yaw = stored.getFloat("Yaw"), pitch = stored.getFloat("Pitch");
            if (Float.isFinite(yaw)) m.yaw = Mth.wrapDegrees(yaw);
            if (Math.abs(pitch) <= 90) m.pitch = pitch;
        }
        return attach(m);
    }

    boolean cross(ServerPlayer p, Point previous, Point at) {
        if (plan().opening == null || crew.size() >= CrewDelta.LIMIT || travelling() || isRemoved()
                || !ShipAccess.aboard(p) || current(p) != null || p.level() != level() || p.isPassenger()) return false;
        var body = plan().opening.enter(layout.deck, previous, at, p.isCrouching(), p.isSprinting());
        if (body == null || crew.values().stream().anyMatch(m -> m.body.bounds().intersects(body.bounds()))) return false;
        if (!interior.ready() && (!interior.connect() || !body.fits(layout.deck))) return false;
        var member = new Member(p, body);
        member.yaw = Mth.wrapDegrees(p.getYRot() - heading());
        member.pitch = p.getXRot();
        return attach(member);
    }

    private boolean attach(Member m) {
        var p = m.player;
        // Reserve an address, not a column. Flying in an empty hangar still needs zero chunks.
        int slot = RoomIndex.get(p.serverLevel()).allocate(getUUID());
        if (slot < 0) return false;
        entityData.set(ADDRESS, slot);
        m.body.surfaces(new CabinFooting(interior, p));
        crew.put(p.getUUID(), m);
        CabinColumns.of(level()).occupants.put(p.getUUID(), this);
        p.closeContainer();
        publishCrew(true);
        project(m, true);
        return true;
    }

    public void leave(ServerPlayer p, boolean exit) {
        if (!contains(p)) return;
        var seat = CabinSeat.of(p.getVehicle());
        if (seat != null && seat.ship() == this) p.stopRiding();
        crew.get(p.getUUID()).dig.cancel(this);
        flight.left(p.getUUID());
        crew.remove(p.getUUID());
        CabinColumns.of(level()).occupants.remove(p.getUUID(), this);
        if (p.getUUID().equals(pilot)) {
            if (!flight.transferring()) flight.stop();
            pilot = plan().opening == null ? crew.keySet().stream().findFirst().orElse(null) : null;
        }
        if (!p.hasDisconnected()) {
            applyFooting(p, false);
            p.getPersistentData().remove(SESSION);
            p.setShiftKeyDown(false);
            p.setSprinting(false);
            p.setPose(net.minecraft.world.entity.Pose.STANDING);
            p.closeContainer();
            if (exit && p.level() == level() && ShipAccess.operate(p)) {
                p.getAbilities().flying = true;
                p.onUpdateAbilities();
                var out = pose().world(new Point(0, plan().size.height() + 1, 0));
                p.connection.teleport(out.x(), out.y(), out.z(), p.getYRot(), p.getXRot());
                p.connection.resetPosition();
            }
        }
        publishCrew(true);
    }

    public boolean control(ServerPlayer p, String action) {
        if (!contains(p) || !ShipAccess.operate(p)) return false;
        if (action.equals("leave")) { leave(p, true); return true; }
        if (!p.getUUID().equals(pilot)) return false;
        return switch (action) {
            case "line" -> !fixed && flight.run(Route.LINE);
            case "orbit" -> !fixed && flight.run(Route.ORBIT);
            case "stop", "cancel" -> flight.stop();
            case "course" -> !travelling() && interior.installCourse();
            case "rig" -> !travelling() && interior.installDemo();
            case "load" -> !travelling() && interior.loadDemo();
            case "transfer" -> {
                if (fixed || !readyToMove() || !flight.depart(crew.keySet())) yield false;
                for (var m : crew.values()) if (m.player.containerMenu != m.player.inventoryMenu) m.player.closeContainer();
                yield true;
            }
            default -> false;
        };
    }

    boolean occupied(Cell c, double h) {
        var box = Deck.bounds(c, h);
        return crew.values().stream().anyMatch(m -> m.body.bounds().intersects(box));
    }

    boolean occupied(Cell c, CellShape shape) {
        for (var member : crew.values()) if (shape.intersects(c, member.body.bounds())) return true;
        return false;
    }

    public Deck.Hit look(Player p, float yaw, float pitch) {
        var feet = feet(p);
        if (feet == null) return null;
        return layout.deck.ray(new Point(feet.x(), feet.y() + p.getEyeHeight(), feet.z()),
                yaw, pitch, Math.min(5, p.blockInteractionRange()),
                surface() == null || !surface().pending.any() ? null : surface().pending);
    }

    public double cameraDistance(Point eye, double yaw, double pitch, double distance) {
        return layout.deck.cameraDistance(eye, yaw, pitch, distance);
    }

    CabinGrid grid() { return interior.grid(); }

    public boolean prepareUse() {
        return level().isClientSide ? interior.prepareMirror(entityData.get(ADDRESS)) : interior.connect();
    }

    /** The outline always follows the selected face, independent of either hand. */
    public CellShape selection(Cell cell) {
        if (plan().atHelm(cell)) return CellShape.FULL;
        return !hidden(cell) && layout.view.containsKey(cell) ? layout.deck.shape(cell) : CellShape.EMPTY;
    }

    private boolean valid(Member m) {
        var p = m.player;
        return p.level() == level() && !p.hasDisconnected() && ShipAccess.aboard(p)
                && (!p.isPassenger() || seated(p)) && nearby(p, 2);
    }

    boolean canUse(ServerPlayer player, CabinMenus.Binding binding) {
        var room = workshop();
        if (!contains(player) || travelling() || isRemoved() || room == null || binding.epoch() != epoch()) return false;
        var cell = binding.cell();
        var machine = binding.machine();
        if (!plan().size.contains(cell) || !room.state(cell).is(binding.block()) || room.machine(cell) != machine
                || machine != null && machine.isRemoved()) return false;
        // Once opened, the original menu checks reach and its own access rules in CabinMenus.valid.
        return valid(crew.get(player.getUUID()));
    }

    void input(ServerPlayer p, CabinInput input) {
        if (!contains(p) || !Float.isFinite(input.yaw()) || !Float.isFinite(input.pitch())
                || input.epoch() != epoch() || Math.abs(input.pitch()) > 90) return;
        var m = crew.get(p.getUUID());
        if (m.departure != null || !valid(m) || input.session() != m.session || (input.keys() & ~Walker.KEYS) != 0) return;
        if (p.isPassenger() && (input.sequence() != 0 || m.seat == null)) return;
        if (input.action() < CabinInput.MOVE || input.action() > CabinInput.USE_OFF) return;
        if (input.action() == CabinInput.ABORT) {
            m.deferred.removeIf(click -> {
                var queued = click.input();
                if (queued.action() != CabinInput.FINISH
                        && (p.isCreative() || queued.action() != CabinInput.BREAK)) return false;
                queued.reject(p);
                return true;
            });
            m.dig.cancel(this);
            return;
        }
        if (input.action() == CabinInput.MOVE && input.sequence() != 0
                && !m.inputs.offer(input.sequence(), input.keys(), Mth.wrapDegrees(input.yaw()))) return;
        flight.acknowledge(p.getUUID(), input.epoch());
        m.yaw = Mth.wrapDegrees(input.yaw());
        m.pitch = input.pitch();
        if (input.action() == CabinInput.MOVE) return;
        if (travelling() || p.containerMenu != p.inventoryMenu) {
            input.reject(p);
            return;
        }

        // Validate movement provenance on receipt. Never wait for an unknown future sequence.
        boolean moving = input.sequence() != 0 && input.sequence() != m.inputs.acknowledged();
        if (moving && !m.inputs.pending(input.sequence())) {
            input.reject(p);
            return;
        }
        // An off-hand packet belongs to the same vanilla click. It can follow a queued main hand.
        var last = m.deferred.peekLast();
        boolean paired = follows(input, last == null ? m.passed : last.input());
        boolean busy = !m.deferred.isEmpty() || coolingDown(m, input);
        if (moving || busy) {
            // Consecutive vanilla instant mines can arrive together. Keep their original order,
            // without increasing the server rate or replaying uses such as a lever toggle.
            if (m.deferred.size() >= MotionInbox.CAPACITY || busy && CabinInput.use(input.action()) && !paired) {
                input.reject(p);
                return;
            }
            m.deferred.addLast(new Click(input, p.getMainHandItem().copy(), p.getOffhandItem().copy()));
            return;
        }
        m.lastClick = tickCount;
        interact(p, input);
    }

    private static boolean follows(CabinInput off, CabinInput main) {
        return off.action() == CabinInput.USE_OFF && main != null && main.action() == CabinInput.USE
                && off.sequence() == main.sequence() && off.block() == main.block() && off.adjacent() == main.adjacent()
                && off.yaw() == main.yaw() && off.pitch() == main.pitch() && off.keys() == main.keys();
    }

    private boolean coolingDown(Member m, CabinInput input) {
        return input.action() != CabinInput.FINISH && !follows(input, m.passed)
                && tickCount - m.lastClick < (m.player.isCreative() ? 2 : 1);
    }

    private void queuedClick(Member m) {
        var player = m.player;
        while (!m.deferred.isEmpty()) {
            var click = m.deferred.getFirst();
            var input = click.input();
            if (m.inputs.pending(input.sequence()) || coolingDown(m, input)) return;
            m.deferred.removeFirst();
            if ((input.sequence() == 0 || m.inputs.acknowledged() == input.sequence())
                    && input.epoch() == epoch() && !travelling() && valid(m)
                    && player.containerMenu == player.inventoryMenu
                    && ItemStack.matches(click.held(), player.getMainHandItem())
                    && ItemStack.matches(click.offhand(), player.getOffhandItem())) {
                m.lastClick = tickCount;
                interact(player, input);
                // A queued PASS and its off-hand use share one movement sample. Advancing the
                // walker between the hands would invalidate the second ray while walking.
                if (m.passed == null) return;
                continue;
            }
            input.reject(player);
        }
    }

    private void interact(ServerPlayer p, CabinInput input) {
        var member = crew.get(p.getUUID());
        var main = member.passed;
        member.passed = null;
        var hit = look(p, input.yaw(), input.pitch());
        if (input.action() == CabinInput.USE_OFF && !follows(input, main) || !input.matches(this, hit)) {
            input.reject(p);
            return;
        }
        if (input.action() == CabinInput.BREAK) {
            member.dig.start(this, interior, hit, input);
            return;
        }
        if (input.action() == CabinInput.FINISH) {
            member.dig.finish(this, interior, hit, input);
            return;
        }
        member.dig.cancel(this);
        if (input.action() == CabinInput.USE && (input.keys() & CabinInput.SECONDARY) == 0 && plan().atHelm(hit.block())) {
            if (p.getUUID().equals(owner) && pilot == null && ShipAccess.operate(p)) {
                pilot = p.getUUID();
                publishCrew(true);
            }
            p.displayClientMessage(Component.translatable(isPilot(p) ? "starship.g0.helm" : "starship.g0.panel.pilot_only",
                    Component.keybind("key.starship.panel")), true);
            return;
        }
        if (CabinInteraction.use(interior, p, hit, input) && input.action() == CabinInput.USE)
            member.passed = input;
    }

    public void toss(ServerPlayer p, ItemEntity item) {
        var m = crew.get(p.getUUID());
        if (m != null && valid(m)) drops.toss(item, feet(p), p.getEyeHeight());
    }

    boolean drop(Entity item, Point location) { return drops.accept(item, location, true); }

    Walker body(Entity entity) {
        if (entity instanceof Player player) {
            var m = crew.get(player.getUUID());
            return m != null && m.player == player && m.departure == null ? m.body : null;
        }
        return drops.body(entity);
    }

    /** Reject a stroke before the first write if it would pin a crew member in the hull. */
    boolean roomForStroke(Cell destination, Direction axis) {
        var end = Deck.bounds(destination, 1);
        int dx = axis.getStepX(), dy = axis.getStepY(), dz = axis.getStepZ();
        for (var m : crew.values()) {
            var b = m.body.bounds();
            if (!end.intersects(b)) continue;
            // Only the swept cells need live reads. The wall may have been installed
            // in the same block event, before the next cache refresh.
            double gap = switch (axis) {
                case EAST -> end.maxX() - b.minX();
                case WEST -> b.maxX() - end.minX();
                case UP -> end.maxY() - b.minY();
                case DOWN -> b.maxY() - end.minY();
                case SOUTH -> end.maxZ() - b.minZ();
                case NORTH -> b.maxZ() - end.minZ();
            };
            if (gap > 1.000001 || !m.body.clearance(layout.deck, dx, dy, dz, gap, workshop().grid)) return false;
        }
        return true;
    }

    void displace(Entity entity, Direction direction, double distance) {
        var body = body(entity);
        if (body == null || distance <= 0) return;
        double moved = body.displace(layout.deck, direction.getStepX(), direction.getStepY(),
                direction.getStepZ(), distance, level().getGameTime(), workshop().grid);
        if (moved == 0) return;
        if (entity instanceof ServerPlayer player) project(crew.get(player.getUUID()), false);
        else drops.relocate(entity);
    }

    void query(Box local, Class<?> type, Predicate<Entity> stop) {
        if (!ItemEntity.class.isAssignableFrom(type) && !net.minecraft.world.entity.ExperienceOrb.class.isAssignableFrom(type)) {
            for (var m : crew.values()) {
                if (type.isInstance(m.player) && m.player.isAlive() && local.intersects(m.body.bounds())
                        && stop.test(m.player)) return;
                // Create queries the backing cell before deciding whether a seat is in use.
                var vehicle = m.player.getVehicle();
                if (!type.isInstance(vehicle)) continue;
                var seat = CabinSeat.of(vehicle);
                if (seat != null && seat.ship() == this && seat.intersects(local, vehicle) && stop.test(vehicle)) return;
            }
            if (residents.query(local, type, stop)) return;
        }
        if (!net.minecraft.world.entity.LivingEntity.class.isAssignableFrom(type))
            drops.query((ServerLevel) level(), local, stop);
    }

    List<Player> watching(java.util.function.Predicate<Player> isOpen) {
        var result = new ArrayList<Player>();
        for (var member : crew.values()) if (isOpen.test(member.player)) result.add(member.player);
        return result;
    }

    boolean readyToMove() {
        return interior.ready() && residents.ready() && drops.ready((ServerLevel) level()) && crew.values().stream().allMatch(this::valid);
    }

    void notice(String message) {
        for (var m : crew.values()) m.player.displayClientMessage(Component.translatable("starship.g0." + message), true);
    }

    /** Native passenger packets own seated input. Discard pending steps across each transition. */
    private boolean ride(Member m, boolean relocate) {
        var p = m.player;
        var seat = CabinSeat.of(p.getVehicle());
        if (seat != m.seat) {
            m.dig.cancel(this);
            for (var click : m.deferred) click.input().reject(p);
            m.deferred.clear();
            m.passed = null;
            m.inputs.reset();
            m.session = p.getRandom().nextInt(Integer.MAX_VALUE) + 1;
            m.seat = seat;
            if (seat != null) {
                // Reserve standing clearance and a safe login point above the cushion.
                m.body.restore(new Walker.State(seat.standing(), 0, 0, 0, false, false, false, 0));
                p.setSprinting(false);
            } else {
                m.yaw = Mth.wrapDegrees(p.getYRot() - heading());
                m.pitch = p.getXRot();
            }
        }
        if (seat == null) return false;
        m.stepped = false;
        seat.link().carry(this, p);
        if (relocate) {
            p.connection.teleport(p.getX(), p.getY(), p.getZ(), p.getYRot(), p.getXRot());
            p.connection.resetPosition();
            p.serverLevel().getChunkSource().move(p);
        }
        return true;
    }

    private void project(Member m, boolean relocate) {
        var p = m.player;
        var world = pose().world(m.body.feet());
        boolean moved = p.distanceToSqr(world.x(), world.y(), world.z()) > 1e-12;
        float facing = heading() + m.yaw;
        p.setDeltaMovement(Vec3.ZERO);
        p.resetFallDistance();
        applyFooting(p, m.body.supported());
        p.setShiftKeyDown(m.body.crouching());
        if (p.isSprinting() != m.body.sprinting()) p.setSprinting(m.body.sprinting());
        p.setPose(m.body.crouching() ? net.minecraft.world.entity.Pose.CROUCHING : net.minecraft.world.entity.Pose.STANDING);
        if (relocate) {
            // A teleport can be acknowledged before the next listener tick resets its movement origin.
            p.connection.teleport(world.x(), world.y(), world.z(), facing, m.pitch);
            p.connection.resetPosition();
        } else {
            p.setPos(world.x(), world.y(), world.z());
            p.setYRot(facing);
            p.setXRot(m.pitch);
        }
        p.setYHeadRot(facing);
        // ChunkMap.move visits every tracked entity. Never walk that list for a stationary cabin.
        if (relocate || (moved && ((tickCount & 3) == 0 || !SectionPos.of(p).equals(p.getLastSectionPos()))))
            p.serverLevel().getChunkSource().move(p);
    }

    private void stepOff(Member m, Pose before) {
        var p = m.player;
        var after = pose();
        var out = after.world(m.body.feet());
        leave(p, false);
        p.connection.teleport(out.x(), out.y(), out.z(), heading() + m.yaw, m.pitch);
        p.connection.resetPosition();
        applyFooting(p, false);
        ExitMotion.send(this, p, before, m.body.state());
    }

    @Override public void onAddedToLevel() {
        super.onAddedToLevel();
        if (!level().isClientSide || plan().opening != null) CabinColumns.of(level()).docks.update(this);
    }

    @Override public void tick() {
        super.tick();
        if (level().isClientSide) {
            boolean moved = target != null || getYRot() != entityData.get(HEADING);
            if (target != null) { setPos(target); target = null; }
            setYRot(entityData.get(HEADING));
            if (moved && plan().opening != null) CabinColumns.of(level()).docks.update(this);
            return;
        }
        residents.restore();
        interior.tick(!crew.isEmpty() || residents.occupied());
        // Publish the contact pose for one tick before returning control to vanilla. Otherwise the
        // client receives a later ship transform and integrates its release velocity in the same frame.
        var passengers = List.copyOf(crew.values());
        for (Member m : passengers) {
            if (!valid(m)) leave(m.player, false);
            else if (m.departure != null) stepOff(m, m.departure);
        }
        var before = plan().opening == null && drops.empty() && !residents.occupied() ? null : pose();
        boolean committed = flight.tick(crew.keySet());
        if (committed) entityData.set(EPOCH, epoch() + 1);
        residents.carry(before, committed);
        for (var m : crew.values()) {
            if (committed) {
                m.inputs.reset();
                m.deferred.clear();
            }
            if (!ride(m, committed)) {
                m.stepped = m.inputs.advance(m.body, layout.deck);
                if (plan().opening != null && plan().opening.outside(m.body.feet())) {
                    m.departure = committed ? pose() : before;
                    m.deferred.clear();
                    project(m, committed);
                    continue;
                }
                project(m, committed);
            }
            queuedClick(m);
            m.dig.tick(this, interior, m.yaw, m.pitch);
        }
        var room = workshop();
        if (room != null && !travelling() && !committed) {
            // A block callback can change membership or replace the very block being touched.
            for (var m : passengers) if (m.departure == null && !m.player.isPassenger() && crew.get(m.player.getUUID()) == m)
                room.grid.touch(m.body.bounds(), m.player);
            // A plate or other contact can remove a container after the initial room update.
            if (!drops.empty()) interior.publish(false);
        }
        if (crew.size() > 1 && !travelling() && !committed) contacts();
        publishCrew(committed);
        drops.tick(before, committed);
        residents.flush(committed);
    }

    // A fixed cap of eight crew gives at most 28 cheap tests, regardless of room size.
    // Test both players after their movements. Never charge a second impulse for a buffered step.
    private void contacts() {
        var players = List.copyOf(crew.values());
        for (int i = 0; i < players.size(); i++) {
            var a = players.get(i);
            if (!a.stepped || a.departure != null) continue;
            for (int j = i + 1; j < players.size(); j++) {
                var b = players.get(j);
                if (!b.stepped || b.departure != null || !a.body.overlaps(b.body)) continue;
                if (a.player.noPhysics || b.player.noPhysics || a.player.isVehicle() || b.player.isVehicle()
                        || a.player.isSleeping() || b.player.isSleeping() || !a.player.isPushable()
                        || !EntitySelector.pushableBy(a.player).test(b.player)) continue;
                a.body.pushApart(b.body);
            }
        }
    }

    @Override public void onRemovedFromLevel() {
        if (level().isClientSide) view.untrack(this);
        else {
            var owners = CabinColumns.of(level()).occupants;
            for (var id : crew.keySet()) owners.remove(id, this);
        }
        for (var m : crew.values()) m.dig.cancel(this);
        CabinColumns.of(level()).docks.remove(this);
        flight.release();
        drops.close();
        residents.close();
        if (!level().isClientSide && getRemovalReason() != null && getRemovalReason().shouldDestroy()) {
            for (var m : List.copyOf(crew.values())) leave(m.player, true);
        }
        interior.close();
        super.onRemovedFromLevel();
    }
}
