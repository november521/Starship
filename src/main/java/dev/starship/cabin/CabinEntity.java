package dev.starship.cabin;

import dev.starship.core.controls.Keys;
import dev.starship.core.geometry.Box;
import dev.starship.core.geometry.Cell;
import dev.starship.core.geometry.Point;
import dev.starship.core.geometry.Pose;
import dev.starship.platform.ShipAccess;
import dev.starship.space.cabin.Boarding;
import dev.starship.space.cabin.CellShape;
import dev.starship.space.cabin.Deck;
import dev.starship.space.cabin.Gangway;
import dev.starship.space.cabin.RoofProfile;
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
import net.minecraft.world.entity.RelativeMovement;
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
    private static final EntityDataAccessor<Integer> WELL_RIDER =
            SynchedEntityData.defineId(CabinEntity.class, EntityDataSerializers.INT);
    private static final EntityDataAccessor<Float> WELL_DEPTH =
            SynchedEntityData.defineId(CabinEntity.class, EntityDataSerializers.FLOAT);
    private static final EntityDataAccessor<Boolean> HATCH_CLOSED =
            SynchedEntityData.defineId(CabinEntity.class, EntityDataSerializers.BOOLEAN);
    private static final EntityDataAccessor<Integer> NAV_STATE =
            SynchedEntityData.defineId(CabinEntity.class, EntityDataSerializers.INT);
    private static final EntityDataAccessor<Integer> NAV_LEG =
            SynchedEntityData.defineId(CabinEntity.class, EntityDataSerializers.INT);
    private static final EntityDataAccessor<Integer> NAV_RANGE =
            SynchedEntityData.defineId(CabinEntity.class, EntityDataSerializers.INT);
    private static final EntityDataAccessor<Long> TRACK_X =
            SynchedEntityData.defineId(CabinEntity.class, EntityDataSerializers.LONG);
    private static final EntityDataAccessor<Long> TRACK_Z =
            SynchedEntityData.defineId(CabinEntity.class, EntityDataSerializers.LONG);
    private static final String SESSION = CrewReturn.SESSION;
    private final CabinInterior interior = new CabinInterior(this);
    private final CabinLayout layout = interior.layout;
    final RoofProfile.Rotation rainRotation = new RoofProfile.Rotation();
    final CabinTravel flight = new CabinTravel(this);
    final GravityWell well = new GravityWell();
    public int wellRider() { return entityData.get(WELL_RIDER); }
    public Vec3 guideWell(Player player, Vec3 motion) {
        return GravityWell.guide(this, player, motion);
    }
    void wellRider(int id) { entityData.set(WELL_RIDER, id); }
    public float wellDepth() { return entityData.get(WELL_DEPTH); }
    void wellDepth(float depth) { entityData.set(WELL_DEPTH, depth); }
    public boolean hatchOpen() {
        return plan() == CabinPlan.DAYLIGHT && !entityData.get(HATCH_CLOSED);
    }

    boolean thresholdOccupied() {
        if (plan() != CabinPlan.DAYLIGHT || !hatchOpen()) return false;
        for (var m : crew.values()) if (DaylightDeck.atThreshold(m.body.feet())) return true;
        return false;
    }

    @Override public void onSyncedDataUpdated(EntityDataAccessor<?> key) {
        super.onSyncedDataUpdated(key);
        if (key == HATCH_CLOSED && plan() == CabinPlan.DAYLIGHT)
            DaylightDeck.hatch(layout.deck, hatchOpen());
    }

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

    /** Structural faces may back a placement but are never mining or pick-block targets. */
    public boolean supportsPlacement(Deck.Hit hit) {
        var c = hit.block();
        var to = hit.adjacent();
        if (!plan().starship()) return !plan().size.contains(c);
        return helm(hit) || to != null && !plan().editable(c.x(), c.y(), c.z())
                && plan().editable(to.x(), to.y(), to.z());
    }

    public boolean helm(Deck.Hit hit) {
        return hit != null && (plan().starship() ? plan().chair(hit) != null : plan().atHelm(hit.block()));
    }

    public boolean driving(Player player) { return plan().starship() && isPilot(player); }

    /** The world yaw of the nose, independent of the player's free look. */
    public float bow() { return Mth.wrapDegrees(heading() + (plan() == CabinPlan.GUNGNIR ? GungnirHelm.BOW : 0)); }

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
        BridgeChair chair;
        float yaw, pitch;
        int lastClick = -10, lastLaunch = -10, lastBook = -10;
        CabinInput passed;
        CrewDelta.Entry sent;
        boolean stepped, controlling;
        int liftKeys;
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
        data.define(HEADING, 0f).define(EPOCH, 0).define(ADDRESS, -1)
                .define(WELL_RIDER, -1).define(WELL_DEPTH, 0f).define(HATCH_CLOSED, false)
                .define(NAV_STATE, 0).define(NAV_LEG, 0).define(NAV_RANGE, 0)
                .define(TRACK_X, 0L).define(TRACK_Z, 0L);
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
            // Vanilla spawns at the packet position before applying yaw. A frame can render
            // before the first client tick, so the hull and its light probes need that yaw at both ends.
            if (tickCount == 0 && plan().starship()) yRotO = heading();
            if (plan() == CabinPlan.DAYLIGHT) DaylightDeck.hatch(layout.deck, hatchOpen());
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

    public int session(Player p) {
        if (level().isClientSide) return view.session(p);
        var m = crew.get(p.getUUID());
        return m == null || m.player != p ? 0 : m.session;
    }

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
    /** The authoritative X/Z along the high route. The local physics frame stays in
     * loaded chunks until the destination has passed a real whole-hull inspection. */
    public Pose navigationPose() {
        return navigation().overflight() ? new Pose(Double.longBitsToDouble(entityData.get(TRACK_X)), getY(),
                Double.longBitsToDouble(entityData.get(TRACK_Z)), heading()) : pose();
    }
    void track(Pose at) {
        entityData.set(TRACK_X, Double.doubleToLongBits(at.x()));
        entityData.set(TRACK_Z, Double.doubleToLongBits(at.z()));
    }
    public double cruiseAltitude() { return Math.ceil(level().getMaxBuildHeight() + 4 - plan().hull.minY()); }
    public boolean highReady() {
        return plan().starship() && getY() >= cruiseAltitude() - 1e-6 && dev.starship.platform.FlightSurvey.supported(level());
    }

    private final java.util.ArrayDeque<GroundPacket> survey = new java.util.ArrayDeque<>();
    public GroundPacket pollSurface() { return survey.pollFirst(); }
    void receive(GroundPacket packet) {
        if (survey.size() < 384) survey.addLast(packet);
    }
    void sendSurface(dev.starship.cruise.SurfaceTile tile) {
        var packet = new GroundPacket(getId(), getUUID(), leg(), tile);
        for (var m : crew.values()) PacketDistributor.sendToPlayer(m.player, packet);
    }
    public int leg() { return entityData.get(NAV_LEG); }
    public NavMode navigation() { return NavMode.of(entityData.get(NAV_STATE) & 15); }
    public boolean automatic() { return (entityData.get(NAV_STATE) & 16) != 0; }
    /** Tenths of a block/s in cruise, countdown ticks in jump. */
    public int navigationValue() { return entityData.get(NAV_STATE) >>> 5; }
    public int navigationRange() { return entityData.get(NAV_RANGE); }
    void newLeg() { entityData.set(NAV_LEG, leg() + 1); }

    void navigationState(NavMode mode, boolean automatic, int value, int left) {
        entityData.set(NAV_STATE, mode.ordinal() | (automatic ? 16 : 0) | (value << 5));
        if (mode == NavMode.MANUAL || tickCount % 4 == 0 || navigationRange() == 0)
            entityData.set(NAV_RANGE, left);
    }

    private List<Waypoint> pilotBook = List.of();
    public List<Waypoint> pilotBook() { return pilotBook; }
    void pilotBook(List<Waypoint> entries) { pilotBook = entries; }

    void navigationHint(ServerPlayer player, String message) {
        player.displayClientMessage(Component.translatable("starship.nav." + message), true);
    }

    void navigationHint(String message) {
        for (var m : crew.values()) navigationHint(m.player, message);
    }

    boolean authorizedCaptain(UUID id) {
        var member = crew.get(id);
        return member != null && valid(member) && canPilot(member.player)
                && (member.chair != null && id.equals(pilot) || flight.navigation.autopilot(id));
    }

    void prepareJump() {
        for (var m : crew.values()) {
            m.dig.cancel(this);
            for (var click : m.deferred) click.input().reject(m.player);
            m.deferred.clear();
            m.passed = null;
            if (m.player.containerMenu != m.player.inventoryMenu) m.player.closeContainer();
        }
    }

    public boolean navigate(ServerPlayer player, NavIntent intent) {
        if (!plan().starship() || !contains(player) || isRemoved() || intent.entity() != getId()
                || !intent.ship().equals(getUUID())) return false;
        var m = crew.get(player.getUUID());
        if (m.session != intent.session() || !valid(m) || m.departure != null) return false;
        // Arrival can change the leg between a panel click and its receipt.
        // Release the same crew session at its current authoritative exit.
        if (intent.action() == NavIntent.Action.DISEMBARK) {
            disembark(m);
            return true;
        }
        if (intent.epoch() != epoch() || intent.leg() != leg()) return false;
        var navigation = flight.navigation;
        switch (intent.action()) {
            case VIEW, READY -> {
                navigation.report(player, intent);
                return true;
            }
            case STOP -> {
                if (navigation.active()) return navigation.abort("cancelled");
                if (isPilot(player)) return flight.stop();
                return false;
            }
            default -> { }
        }
        if (!canPilot(player) || !isPilot(player) || m.chair == null) {
            navigationHint(player, "seat");
            return false;
        }
        if (intent.action() == NavIntent.Action.HOLD) return navigation.prepareToPlan();
        if (intent.action() == NavIntent.Action.CRUISE || intent.action() == NavIntent.Action.JUMP) {
            if (player.containerMenu != player.inventoryMenu || tickCount - m.lastLaunch < 4) return false;
            m.lastLaunch = tickCount;
            return navigation.start(player, intent, crew.keySet());
        }
        if (tickCount - m.lastBook < 2 || navigation.jumping()) return false;
        m.lastBook = tickCount - (intent.action() == NavIntent.Action.BOOK ? 1 : 0);
        var points = Waypoint.read(player);
        boolean changed = false;
        try {
            switch (intent.action()) {
                case SAVE -> {
                    if (points.size() >= Waypoint.CAPACITY) {
                        navigationHint(player, "book_full");
                        return false;
                    }
                    points.addFirst(Waypoint.here(player, intent.name(), navigationPose()));
                    changed = true;
                }
                case RENAME, DELETE -> {
                    for (int i = 0; i < points.size(); i++) {
                        var point = points.get(i);
                        if (!point.id().equals(intent.mark())) continue;
                        if (intent.action() == NavIntent.Action.RENAME) points.set(i, point.rename(intent.name()));
                        else points.remove(i);
                        changed = true;
                        break;
                    }
                }
                case BOOK -> { }
                default -> { return false; }
            }
        } catch (IllegalArgumentException invalid) {
            navigationHint(player, "invalid_name");
            return false;
        }
        if (changed) Waypoint.save(player, points);
        NavIntent.book(player, this, m.session, points);
        return true;
    }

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
        if (!type.exterior() || !ShipAccess.operate(issuer) || issuer.level() != level() || !prepare(false, type))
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
        if (!level().isClientSide || plan().exterior()) CabinColumns.of(level()).docks.update(this);
    }

    @Override public void lerpTo(double x, double y, double z, float yaw, float pitch, int steps) {
        target = new Vec3(x, y, z);
        if (target.distanceToSqr(position()) > 256) {
            setPos(target);
            setOldPosAndRot();
            target = null;
            if (plan().exterior()) CabinColumns.of(level()).docks.update(this);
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
        if (plan() == CabinPlan.GUNGNIR) data.putBoolean("D4Origin", true);
        interior.save(data);
        data.put("Loose", drops.save());
        if (residents.occupied()) data.put("Residents", residents.save());
    }

    @Override protected void readAdditionalSaveData(CompoundTag data) {
        entityData.set(EPOCH, data.getInt("Transfers"));
        fixed = data.getBoolean("Fixed");
        owner = data.hasUUID("DockOwner") ? data.getUUID("DockOwner") : null;
        entityData.set(HEADING, getYRot());
        if (data.getInt("SpacePlan") == CabinPlan.GUNGNIR.id && !data.getBoolean("D4Origin")) {
            data = GungnirUpgrade.upgrade(data);
            setPos(getX(), getY() - GungnirDeck.D3, getZ());
        }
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
                // Login always returns a bridge pilot to the free aisle, never inside the cushion.
                var saved = encode(m.chair == null ? entry.state().feet() : m.chair.aisle());
                saved.putUUID("ship", getUUID());
                if (plan() == CabinPlan.DAYLIGHT) saved.putBoolean("Daylight", true);
                if (plan() == CabinPlan.GUNGNIR) {
                    saved.putBoolean("Gungnir", true);
                    saved.putBoolean("D4Origin", true);
                }
                saved.putString("Dimension", level().dimension().location().toString());
                saved.putBoolean("Pilot", m.chair == null && entry.pilot());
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

    boolean admits(ServerPlayer player) {
        return plan().starship() ? ShipAccess.passenger(player) : ShipAccess.aboard(player);
    }

    public boolean board(ServerPlayer player) { return board(player, null); }

    boolean board(ServerPlayer p, Point saved) {
        if (plan().starship() && saved == null) return false;
        if (!admits(p) || p.level() != level() || p.isPassenger() || current(p) != null
                || crew.size() >= CrewDelta.LIMIT || flight.transferring() || distanceToSqr(p) > 64 * 64 || isRemoved()) return false;
        if (!interior.ready() && !interior.connect()) {
            p.displayClientMessage(Component.translatable("starship.read_only"), false);
            return false;
        }
        Walker entry;
        if (plan().starship()) {
            if (plan() == CabinPlan.DAYLIGHT) {
                saved = DaylightDeck.contact(saved, hatchOpen());
                if (saved == null || !freePad(saved)) saved = DaylightDeck.bridgeExit(new Point(0, 0, 10.45), this::freePad);
            } else {
                saved = GungnirDeck.contact(saved);
                if (saved == null) return false;
                if (GungnirDeck.room(saved) == 0) saved = GungnirDeck.bridgeExit(saved, this::freePad);
            }
            if (!layout.deck.fits(saved)) return false;
            entry = new Walker(saved);
            entry.step(layout.deck, 0, 0);
            if (crew.values().stream().anyMatch(m -> m.body.bounds().intersects(entry.bounds()))) return false;
        } else {
            entry = Boarding.find(layout.deck, saved,
                    box -> crew.values().stream().anyMatch(m -> m.body.bounds().intersects(box)));
        }
        if (entry == null) return false;
        boolean requestHelm = !plan().exterior();
        Member m = new Member(p, entry);
        if (saved != null) {
            var stored = p.getPersistentData().getCompound(SESSION);
            if (!plan().starship() && !requestHelm && pilot == null && ShipAccess.operate(p)
                    && stored.getBoolean("Pilot") && p.getUUID().equals(owner)) requestHelm = true;
            float yaw = stored.getFloat("Yaw"), pitch = stored.getFloat("Pitch");
            if (Float.isFinite(yaw)) m.yaw = Mth.wrapDegrees(yaw);
            if (Math.abs(pitch) <= 90) m.pitch = pitch;
        }
        return attach(m, Placement.RELOCATE, requestHelm);
    }

    boolean freePad(Point at) { return freePad(at, false); }

    private boolean freePad(Point at, boolean requireSupport) {
        var body = new Walker(at);
        if (!body.fits(layout.deck) || requireSupport && !body.onSupport(layout.deck)) return false;
        var box = body.bounds();
        for (var member : crew.values()) if (member.body.bounds().intersects(box)) return false;
        return true;
    }

    boolean joinAt(ServerPlayer p, Point at) { return joinAt(p, at, null); }

    boolean joinAt(ServerPlayer p, Point at, Point previous) {
        if (!plan().starship() || crew.size() >= CrewDelta.LIMIT || travelling() || navigation().overflight() || isRemoved()
                || !admits(p) || current(p) != null || p.level() != level() || p.isPassenger()
                || (plan() == CabinPlan.GUNGNIR ? !GungnirDeck.inside(at) : DaylightDeck.contact(at, hatchOpen()) == null)
                || !freePad(at) || !interior.ready() && !interior.connect()) return false;
        Walker body;
        if (previous != null && p.onGround() && at.y() == 0 && DaylightDeck.atThreshold(at)
                && Math.hypot(at.x() - previous.x(), at.z() - previous.z()) <= 1.2) {
            body = Gangway.groundedEntry(at, at.x() - previous.x(), at.z() - previous.z(), p.isCrouching(), p.isSprinting());
        } else {
            body = new Walker(at);
            body.step(layout.deck, 0, 0);
        }
        var m = new Member(p, body);
        m.yaw = Mth.wrapDegrees(p.getYRot() - heading());
        m.pitch = p.getXRot();
        if (!attach(m, Placement.KEEP_LOOK, false)) return false;
        if (p.getAbilities().flying) {
            p.getAbilities().flying = false;
            p.onUpdateAbilities();
        }
        p.displayClientMessage(plan() == CabinPlan.DAYLIGHT ? Component.translatable("starship.g1.daylight.enter")
                : Component.translatable("starship.g1.enter", GungnirDeck.room(at) + 1), true);
        return true;
    }

    private void disembark(Member m) {
        var at = m.body.feet();
        if (plan() == CabinPlan.GUNGNIR) {
            well.release(m.player);
            // Stay at the exact point of contact when stepping through the glass.
            ShipDescent.drop(this, m.player, GungnirDeck.exit(at) ? at : GungnirDeck.WELL);
        } else {
            ShipDescent.drop(this, m.player, DaylightDeck.dropPoint());
        }
    }

    /** Consume the edge of the actual ordered input, never repeat on packet delay or key hold. */
    private boolean lift(Member m, Point before, boolean grounded) {
        int keys = m.inputs.appliedKeys() & (Walker.JUMP | Walker.SNEAK);
        int pressed = keys & ~m.liftKeys;
        m.liftKeys = keys;
        if (!grounded || pressed == 0 || keys == (Walker.JUMP | Walker.SNEAK)) return false;
        if (pressed == Walker.SNEAK && GungnirDeck.exit(before)) {
            disembark(m);
            return true;
        }
        if (travelling()) return false;
        int deck = GungnirDeck.lift(before);
        if (deck < 0) return false;
        int next = deck + (pressed == Walker.JUMP ? -1 : 1);
        if (next == 4) m.player.displayClientMessage(Component.translatable("starship.g1.return"), true);
        if (next < 0 || next == 4) return false;
        var at = GungnirDeck.landing(before, deck, next, pos -> freePad(pos, true));
        if (at == null) {
            m.player.displayClientMessage(Component.translatable("starship.g1.blocked"), true);
            return false;
        }
        m.dig.cancel(this);
        // Closing an already closed menu can re-grab the mouse and reset key mappings.
        if (m.player.containerMenu != m.player.inventoryMenu) m.player.closeContainer();
        m.body.restore(new Walker.State(at, 0, 0, 0, true, false, false, 0));
        project(m, Placement.DECK);
        m.player.displayClientMessage(Component.translatable("starship.g1.floor", next + 1), true);
        return true;
    }

    boolean cross(ServerPlayer p, Point previous, Point at) {
        if (plan().opening == null || crew.size() >= CrewDelta.LIMIT || travelling() || isRemoved()
                || !admits(p) || current(p) != null || p.level() != level() || p.isPassenger()) return false;
        var body = plan().opening.enter(layout.deck, previous, at, p.isCrouching(), p.isSprinting());
        if (body == null || crew.values().stream().anyMatch(m -> m.body.bounds().intersects(body.bounds()))) return false;
        if (!interior.ready() && (!interior.connect() || !body.fits(layout.deck))) return false;
        var member = new Member(p, body);
        member.yaw = Mth.wrapDegrees(p.getYRot() - heading());
        member.pitch = p.getXRot();
        return attach(member, Placement.RELOCATE, false);
    }

    private boolean attach(Member m, Placement placement, boolean requestHelm) {
        var p = m.player;
        // Reserve an address, not a column. Flying in an empty hangar still needs zero chunks.
        int slot = RoomIndex.get(p.serverLevel()).allocate(getUUID());
        if (slot < 0) return false;
        entityData.set(ADDRESS, slot);
        if (plan() == CabinPlan.GUNGNIR && p.isShiftKeyDown()) m.liftKeys = Walker.SNEAK;
        m.body.surfaces(new CabinFooting(interior, p));
        crew.put(p.getUUID(), m);
        CabinColumns.of(level()).occupants.put(p.getUUID(), this);
        // A failed room reservation must not leave an absent player at the G0 helm.
        if (requestHelm && pilot == null) pilot = p.getUUID();
        if (placement != Placement.KEEP_LOOK || p.containerMenu != p.inventoryMenu) p.closeContainer();
        publishCrew(true);
        project(m, placement);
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
            pilot = !plan().exterior() ? crew.keySet().stream().findFirst().orElse(null) : null;
        }
        if (!p.hasDisconnected()) {
            applyFooting(p, false);
            p.getPersistentData().remove(SESSION);
            p.setShiftKeyDown(false);
            p.setSprinting(false);
            p.setPose(net.minecraft.world.entity.Pose.STANDING);
            if (!plan().starship() || p.containerMenu != p.inventoryMenu) p.closeContainer();
            if (exit && p.level() == level() && ShipAccess.operate(p)) {
                p.getAbilities().flying = true;
                p.onUpdateAbilities();
                var out = pose().world(new Point(0, plan().hull.maxY() + 1, 0));
                p.connection.teleport(out.x(), out.y(), out.z(), p.getYRot(), p.getXRot());
                p.connection.resetPosition();
            }
        }
        publishCrew(true);
    }

    public boolean control(ServerPlayer p, String action) {
        if (!contains(p)) return false;
        if (plan().starship() && action.equals("leave")) {
            disembark(crew.get(p.getUUID()));
            return true;
        }
        if (!ShipAccess.operate(p)) return false;
        if (action.equals("leave")) { leave(p, true); return true; }
        if (!p.getUUID().equals(pilot)) return false;
        if (plan().starship()) return action.equals("stop") && flight.stop();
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

    // Check before advancing the ship. External teleports must not be reversed by project().
    private boolean externallyMoved(Member m) {
        // During login vanilla can still send falling positions until the client receives its
        // crew roster. The first session-tagged input confirms the local controls are active.
        if (!plan().starship() || m.seat != null || m.player.isPassenger()
                || !m.controlling) return false;
        var at = pose().world(m.body.feet());
        return m.player.distanceToSqr(at.x(), at.y(), at.z()) > .25;
    }

    private boolean valid(Member m) {
        var p = m.player;
        return p.level() == level() && !p.isRemoved() && !p.hasDisconnected() && admits(p)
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
        if (m.departure != null || !valid(m) || input.session() != m.session) return;
        if (m.chair != null) {
            if (input.action() != CabinInput.DRIVE || input.sequence() != leg() || !isPilot(p) || p.isPassenger()
                    || (input.keys() & ~(Keys.MASK | CabinInput.DISMOUNT)) != 0) {
                input.reject(p);
                return;
            }
            m.controlling = true;
            m.yaw = Mth.wrapDegrees(input.yaw());
            m.pitch = input.pitch();
            if ((input.keys() & CabinInput.DISMOUNT) != 0 || !canPilot(p)) stand(m);
            else flight.steer(p.containerMenu == p.inventoryMenu ? input.keys() : Keys.BRAKE);
            return;
        }
        if ((input.keys() & ~Walker.KEYS) != 0) return;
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
        m.controlling = true;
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
        if (input.action() == CabinInput.USE && (input.keys() & CabinInput.SECONDARY) == 0 && helm(hit)) {
            if (plan().starship()) {
                takeChair(member, plan().chair(hit));
                return;
            }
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

    private boolean canPilot(ServerPlayer p) {
        return plan().starship() && ShipAccess.passenger(p) && ShipAccess.hasFlightKey(p);
    }

    private void takeChair(Member m, BridgeChair chair) {
        var p = m.player;
        boolean permitted = canPilot(p);
        if (!permitted || pilot != null || p.isPassenger() || !flight.navigation.canReclaim(p.getUUID())
                || (plan() == CabinPlan.GUNGNIR && GungnirDeck.room(m.body.feet()) != 0) || wellRider() != -1) {
            p.displayClientMessage(Component.translatable(!permitted ? "starship.g1.key_required" : "starship.g1.busy"), true);
            return;
        }
        flight.stop();
        m.chair = chair;
        pilot = p.getUUID();
        m.yaw = plan() == CabinPlan.DAYLIGHT ? 0 : GungnirHelm.BOW;
        m.pitch = 0;
        if (p.getAbilities().flying) {
            p.getAbilities().flying = false;
            p.onUpdateAbilities();
        }
        changeSeat(m, chair.feet());
    }

    private void stand(Member m) {
        if (!flight.navigation.autopilot(m.player.getUUID()) || !canPilot(m.player)) flight.stop();
        var exit = plan() == CabinPlan.DAYLIGHT ? DaylightDeck.bridgeExit(m.chair.aisle(), this::freePad)
                : GungnirDeck.bridgeExit(m.chair.aisle(), this::freePad);
        m.chair = null;
        pilot = null;
        if (!flight.navigation.autopilot(m.player.getUUID())) m.pitch = 8;
        changeSeat(m, exit);
    }

    private void changeSeat(Member m, Point at) {
        resetInput(m);
        m.liftKeys = Walker.JUMP | Walker.SNEAK;
        m.player.closeContainer();
        m.stepped = false;
        m.body.restore(new Walker.State(at, 0, 0, 0, true, false, false, 0));
        // During automatic cruise the aisle has moved by the time a vanilla position
        // acknowledgement comes back. As for a moving lift, publish only the local
        // deck position and a fresh input session. A real external teleport still wins.
        project(m, flight.navigation.autopilot(m.player.getUUID()) ? Placement.DECK : Placement.RELOCATE);
        publishCrew(false);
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
        if (entity instanceof ServerPlayer player) project(crew.get(player.getUUID()), Placement.FOLLOW);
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

    private void resetInput(Member m) {
        m.dig.cancel(this);
        for (var click : m.deferred) click.input().reject(m.player);
        m.deferred.clear();
        m.passed = null;
        m.inputs.reset();
        m.session = m.player.getRandom().nextInt(Integer.MAX_VALUE) + 1;
    }

    /** Native passenger packets own seated input. Discard pending steps across each transition. */
    private boolean ride(Member m, boolean relocate) {
        var p = m.player;
        var seat = CabinSeat.of(p.getVehicle());
        if (seat != m.seat) {
            resetInput(m);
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

    private enum Placement { FOLLOW, DECK, RELOCATE, KEEP_LOOK }

    static void teleportKeepingLook(ServerPlayer p, double x, double y, double z) {
        // The listener subtracts its current angles. Send zero *relative* turn so a mouse
        // movement made while the position packet is in flight is never undone.
        p.connection.teleport(x, y, z, p.getYRot(), p.getXRot(), RelativeMovement.ROTATION);
        p.connection.resetPosition();
    }

    private void project(Member m, Placement placement) {
        boolean relocate = placement != Placement.FOLLOW;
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
        if (placement == Placement.KEEP_LOOK) {
            teleportKeepingLook(p, world.x(), world.y(), world.z());
        } else if (placement == Placement.RELOCATE) {
            // A teleport can be acknowledged before the next listener tick resets its movement origin.
            p.connection.teleport(world.x(), world.y(), world.z(), facing, m.pitch);
            p.connection.resetPosition();
        } else {
            p.setPos(world.x(), world.y(), world.z());
            p.setYRot(facing);
            p.setXRot(m.pitch);
            // The crew snapshot already delivers the new local feet and input ack.
            // A separate vanilla ack could restore a world position the ship has left.
            if (placement == Placement.DECK) p.connection.resetPosition();
        }
        p.setYHeadRot(facing);
        // ChunkMap.move visits every tracked entity. Never walk that list for a stationary cabin.
        if (relocate || (moved && ((tickCount & 3) == 0 || !SectionPos.of(p).equals(p.getLastSectionPos()))))
            p.serverLevel().getChunkSource().move(p);
    }

    private void stepOff(Member m, Pose before) {
        var p = m.player;
        if (plan() == CabinPlan.DAYLIGHT && running()) {
            // A moving carrier must not transfer its velocity or physical
            // departure anchor to someone crossing the side hatch.
            ShipDescent.drop(this, p, m.body.feet());
            return;
        }
        var after = pose();
        var out = after.world(m.body.feet());
        if (plan() == CabinPlan.DAYLIGHT) ShipDescent.begin(this, p, out, false);
        leave(p, false);
        if (plan() == CabinPlan.DAYLIGHT) teleportKeepingLook(p, out.x(), out.y(), out.z());
        else {
            p.connection.teleport(out.x(), out.y(), out.z(), heading() + m.yaw, m.pitch);
            p.connection.resetPosition();
        }
        applyFooting(p, false);
        ExitMotion.send(this, p, before, m.body.state());
    }

    @Override public void onAddedToLevel() {
        super.onAddedToLevel();
        if (!level().isClientSide || plan().exterior()) CabinColumns.of(level()).docks.update(this);
    }

    @Override public void tick() {
        super.tick();
        if (level().isClientSide) {
            boolean moved = target != null || getYRot() != entityData.get(HEADING);
            if (target != null) { setPos(target); target = null; }
            setYRot(entityData.get(HEADING));
            if (moved && plan().exterior()) CabinColumns.of(level()).docks.update(this);
            return;
        }
        if (plan() == CabinPlan.GUNGNIR) well.tick(this);
        residents.restore();
        interior.tick(!crew.isEmpty() || residents.occupied() || navigation().overflight());
        // Publish the contact pose for one tick before returning control to vanilla. Otherwise the
        // client receives a later ship transform and integrates its release velocity in the same frame.
        var passengers = List.copyOf(crew.values());
        for (Member m : passengers) {
            if (!valid(m)) leave(m.player, false);
            else if (externallyMoved(m)) {
                var p = m.player;
                leave(p, false);
                // A client can receive an external teleport a frame before the roster change,
                // project its old feet once more and walk straight back into the previous room.
                // Publish the authoritative position after releasing the local controls.
                p.connection.teleport(p.getX(), p.getY(), p.getZ(), p.getYRot(), p.getXRot());
                p.connection.resetPosition();
            } else if (m.chair != null && (!canPilot(m.player) || m.player.isPassenger())) stand(m);
            else if (m.departure != null) stepOff(m, m.departure);
        }
        boolean needsDeparturePose = plan().opening != null || (plan() == CabinPlan.DAYLIGHT && !crew.isEmpty());
        var before = needsDeparturePose || !drops.empty() || residents.occupied() ? pose() : null;
        boolean committed = flight.tick(crew.keySet());
        if (plan() == CabinPlan.DAYLIGHT) {
            boolean closed = running();
            if (closed) for (var m : crew.values()) {
                if (DaylightDeck.approaching(m.body.feet())) { closed = false; break; }
            }
            entityData.set(HATCH_CLOSED, closed);
        }
        if (committed) entityData.set(EPOCH, epoch() + 1);
        residents.carry(before, committed);
        // Vanilla's normal entity tracking can lag the player teleport by several ticks.
        // Move the tracked hull for this crew on the same connection, before relocating the camera.
        var hullUpdate = committed && plan().starship()
                ? new net.minecraft.network.protocol.game.ClientboundTeleportEntityPacket(this) : null;
        var placement = !committed ? Placement.FOLLOW : hullUpdate != null ? Placement.KEEP_LOOK : Placement.RELOCATE;
        for (var m : plan() == CabinPlan.GUNGNIR ? List.copyOf(crew.values()) : crew.values()) {
            if (committed) {
                if (navigation() == NavMode.REJOIN) CabinMenus.carry(m.player, this);
                if (hullUpdate != null) m.player.connection.send(hullUpdate);
                m.controlling = false;
                m.inputs.reset();
                m.deferred.clear();
            }
            if (m.chair != null) {
                project(m, placement);
                continue;
            }
            if (!ride(m, committed)) {
                int ack = m.inputs.acknowledged();
                boolean g1 = plan() == CabinPlan.GUNGNIR;
                Point feet = g1 ? m.body.feet() : null;
                boolean grounded = m.body.supported();
                m.stepped = m.inputs.advance(m.body, layout.deck);
                if (g1 && ack != m.inputs.acknowledged() && lift(m, feet, grounded)) continue;
                if ((hatchOpen() && DaylightDeck.outside(m.body.feet()))
                        || (plan().opening != null && plan().opening.outside(m.body.feet()))) {
                    m.departure = committed ? pose() : before;
                    m.deferred.clear();
                    project(m, placement);
                    continue;
                }
                project(m, placement);
            }
            queuedClick(m);
            m.dig.tick(this, interior, m.yaw, m.pitch);
        }
        var room = workshop();
        if (room != null && !travelling() && !committed) {
            // A block callback can change membership or replace the very block being touched.
            for (var m : passengers) if (m.departure == null && m.chair == null && !m.player.isPassenger() && crew.get(m.player.getUUID()) == m)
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
        if (!level().isClientSide) well.clear(this);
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
