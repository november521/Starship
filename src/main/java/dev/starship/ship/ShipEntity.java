package dev.starship.ship;

import dev.starship.core.controls.Keys;
import dev.starship.core.design.DeckPlan;
import dev.starship.core.design.ShipSpec;
import dev.starship.core.geometry.Cell;
import dev.starship.core.geometry.Point;
import dev.starship.core.geometry.Pose;
import dev.starship.core.interior.Interior;
import dev.starship.core.simulation.ShipSimulation;
import dev.starship.core.simulation.ShipSimulation.Role;
import dev.starship.cruise.CruiseDrive;
import dev.starship.navigation.CruiseController;
import dev.starship.navigation.CruiseReadout;
import dev.starship.platform.ShipAccess;
import dev.starship.platform.ShipSpace;
import dev.starship.storage.DecorCodec;
import dev.starship.storage.ShipSave;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.function.Function;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.network.syncher.EntityDataAccessor;
import net.minecraft.network.syncher.EntityDataSerializers;
import net.minecraft.network.syncher.SynchedEntityData;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

/** Minecraft lifecycle and authority boundary. Only the logical server advances the simulation. */
public final class ShipEntity extends Entity {
    // Vanilla indexes ships by their small anchor. Include nearby anchors outside our hull.
    // Gungnir's furthest corner is 61.73 blocks from its anchor. Allow a block per hull.
    private static final int NEIGHBOUR_SEARCH_MARGIN = 64;
    private static final double SPAWN_CLEARANCE = 1;
    static final EntityDataAccessor<Integer> PILOT =
            SynchedEntityData.defineId(ShipEntity.class, EntityDataSerializers.INT);
    static final EntityDataAccessor<CompoundTag> DECK =
            SynchedEntityData.defineId(ShipEntity.class, EntityDataSerializers.COMPOUND_TAG);
    static final EntityDataAccessor<CompoundTag> BLOCKS =
            SynchedEntityData.defineId(ShipEntity.class, EntityDataSerializers.COMPOUND_TAG);
    private static final EntityDataAccessor<CompoundTag> CRUISE =
            SynchedEntityData.defineId(ShipEntity.class, EntityDataSerializers.COMPOUND_TAG);

    private final ShipSpec spec;
    private final ShipSpace space;
    private final ShipTracker tracker;
    private final ShipSimulation simulation;
    private final CruiseController cruise;
    private CruiseReadout readout;
    private final ShipSave save = new ShipSave();
    private int steps;
    private double tx, ty, tz;
    private float targetYaw;

    public ShipEntity(EntityType<? extends ShipEntity> type, Level level, ShipSpec spec) {
        this(type, level, spec, null);
    }

    public ShipEntity(EntityType<? extends ShipEntity> type, Level level, ShipSpec spec, CruiseDrive drive) {
        super(type, level);
        this.spec = spec;
        space = new ShipSpace(spec);
        tracker = new ShipTracker(spec);
        simulation = new ShipSimulation(spec);
        cruise = new CruiseController(this, space, drive, status ->
                entityData.set(CRUISE, status == null ? new CompoundTag() : status.encode()));
        setNoGravity(true);
    }

    @Override
    protected void defineSynchedData(SynchedEntityData.Builder data) {
        ShipTracker.define(data);
        data.define(CRUISE, new CompoundTag());
    }

    @Override
    protected void addAdditionalSaveData(CompoundTag tag) {
        save.write(tag, simulation.blocks());
    }

    @Override
    protected void readAdditionalSaveData(CompoundTag tag) {
        releaseCruise();
        simulation.restore(save.read(tag, spec));
        for (var passenger : getPassengers()) {
            if (passenger instanceof ServerPlayer) simulation.board(passenger.getId(), Role.PASSENGER);
        }
        tracker.publishCrew(entityData, simulation);
        publishDecor();
    }

    private void publishDecor() {
        entityData.set(BLOCKS, DecorCodec.encode(simulation.blocks()));
    }

    @Override
    public void onSyncedDataUpdated(EntityDataAccessor<?> key) {
        super.onSyncedDataUpdated(key);
        if (BLOCKS.equals(key) || DECK.equals(key)) tracker.refresh(key, entityData);
        if (CRUISE.equals(key)) readout = CruiseReadout.decode(entityData.get(CRUISE));
    }

    public ShipSpec spec() { return spec; }
    public Point cabinPosition(Entity rider) { return tracker.seat(rider.getId()); }
    public Map<Cell, BlockState> decorations() { return tracker.visible(); }
    private int pilotId() { return level().isClientSide ? entityData.get(PILOT) : simulation.pilot(); }
    public boolean isPilot(Entity player) { return pilotId() == player.getId(); }
    public boolean parked() { return pilotId() == ShipSimulation.VACANT; }
    public boolean readOnly() { return save.readOnly(); }
    public Pose pose() { return new Pose(getX(), getY(), getZ(), getYRot()); }
    private boolean clear(Pose next) { return space.clear(this, next); }
    private AABB hullBounds() { return space.worldBounds(pose()); }

    public boolean canSpawn() {
        return clear(pose()) && unoccupied(pose());
    }

    private boolean unoccupied(Pose target) {
        var bounds = space.worldBounds(target).inflate(SPAWN_CLEARANCE);
        return level().getEntitiesOfClass(ShipEntity.class, bounds.inflate(NEIGHBOUR_SEARCH_MARGIN),
                other -> other != this && other.hullBounds().inflate(SPAWN_CLEARANCE).intersects(bounds)).isEmpty();
    }

    @Override public boolean shouldRiderSit() { return false; }
    @Override public boolean shouldRenderAtSqrDistance(double d) { return d < 192 * 192; }
    @Override public AABB getBoundingBoxForCulling() { return hullBounds().inflate(1); }

    @Override
    protected boolean canAddPassenger(Entity entity) {
        return !cruise.active() && entity instanceof Player && getPassengers().size() < spec.capacity();
    }

    @Override
    protected void addPassenger(Entity passenger) {
        super.addPassenger(passenger);
        // Passengers restored by vanilla or /ride never automatically regain the helm.
        if (passenger instanceof ServerPlayer) {
            cruise.rosterChanged(passenger.getUUID());
            simulation.board(passenger.getId(), Role.PASSENGER);
            tracker.publishCrew(entityData, simulation);
        }
    }

    public boolean board(ServerPlayer player, Role role) {
        if (cruise.active() || !ShipAccess.operate(player) || !simulation.canBoard(player.getId(), role)) return false;
        if (player.getVehicle() != this && (player.isPassenger() || !player.startRiding(this))) return false;
        if (!simulation.board(player.getId(), role)) return false;
        tracker.publishCrew(entityData, simulation);
        positionRider(player);
        player.connection.teleport(player.getX(), player.getY(), player.getZ(), getYRot(), 0);
        return true;
    }

    @Override
    protected void removePassenger(Entity passenger) {
        super.removePassenger(passenger);
        if (!level().isClientSide) {
            cruise.rosterChanged(passenger.getUUID());
            simulation.leave(passenger.getId());
            tracker.publishCrew(entityData, simulation);
        }
    }

    @Override
    protected void positionRider(Entity passenger, MoveFunction move) {
        var p = pose().world(tracker.seat(passenger.getId()));
        move.accept(passenger, p.x(), p.y(), p.z());
    }

    @Override
    public Vec3 getDismountLocationForPassenger(LivingEntity passenger) {
        var p = pose().world(spec.deck().exit());
        return new Vec3(p.x(), p.y(), p.z());
    }

    public CruiseReadout cruiseStatus() { return readout; }
    public void releaseCruise() { cruise.release(); }
    public void cruiseReady(ServerPlayer player, UUID id) { cruise.acknowledge(player, id); }

    public boolean startCruise(ServerPlayer player, Pose destination) {
        if (player.getVehicle() != this || !isPilot(player) || !ShipAccess.operate(player)) return false;
        if (readOnly()) {
            player.displayClientMessage(Component.translatable("starship.read_only"), true);
            return false;
        }
        if (!cruise.start(player, pose(), destination, NEIGHBOUR_SEARCH_MARGIN)) return false;
        simulation.halt();
        return true;
    }

    public boolean cancelCruise(ServerPlayer player) {
        return player.getVehicle() == this && isPilot(player) && ShipAccess.operate(player) && cruise.cancel();
    }

    public void input(ServerPlayer player, int keys) {
        if (player.getVehicle() != this || !ShipAccess.operate(player)) return;
        if (cruise.active() && isPilot(player)) {
            if ((keys & Keys.BRAKE) != 0) cruise.cancel();
            return;
        }
        simulation.input(player.getId(), keys);
    }

    /** Client-side hint only. The server independently resolves and validates each Edit. */
    public Optional<Cell> previewPlacement(Player player) {
        if (!level().isClientSide || player.getVehicle() != this || isPilot(player)
                || !player.isCreative() || cruiseStatus() != null) return Optional.empty();
        var block = Block.byItem(player.getMainHandItem().getItem());
        if (!spec.palette().contains(BuiltInRegistries.BLOCK.getKey(block).toString())) return Optional.empty();
        var cells = decorations().keySet();
        var picked = space.pick(player, getYRot(), cabinPosition(player), cells, true);
        if (picked.isEmpty() || !spec.accepts(picked.get()) || cells.contains(picked.get())) return Optional.empty();
        var box = picked.get().bounds(spec.deck().floor());
        for (var rider : getPassengers()) {
            if (box.intersects(DeckPlan.playerBox(cabinPosition(rider)))) return Optional.empty();
        }
        return picked;
    }

    public void edit(ServerPlayer player, boolean place) {
        if (player.getVehicle() != this || !ShipAccess.operate(player) || isPilot(player)) return;
        if (save.readOnly()) {
            player.displayClientMessage(Component.translatable("starship.read_only"), true);
            return;
        }
        Function<Point, Optional<Cell>> pick =
                feet -> space.pick(player, getYRot(), feet, simulation.blocks().keySet(), place);
        Interior.Result result;
        if (place) {
            Block block = Block.byItem(player.getMainHandItem().getItem());
            String material = BuiltInRegistries.BLOCK.getKey(block).toString();
            result = simulation.place(player.getId(), material, pick);
        } else {
            result = simulation.remove(player.getId(), pick);
        }
        switch (result) {
            case APPLIED -> publishDecor();
            case UNSUPPORTED -> player.displayClientMessage(Component.translatable("starship.material"), true);
            case BLOCKED -> player.displayClientMessage(Component.translatable("starship.reserved"), true);
            case UNCHANGED -> { }
        }
    }

    @Override
    public void tick() {
        super.tick();
        if (level().isClientSide) {
            interpolate();
            return;
        }
        if (!isVehicle()) {
            releaseCruise();
            return;
        }
        var pilot = parked() ? null : level().getEntity(simulation.pilot());
        if (!parked() && (!(pilot instanceof ServerPlayer player)
                || player.getVehicle() != this || !ShipAccess.operate(player))) {
            if (pilot != null) cruise.rosterChanged(pilot.getUUID());
            else cruise.cancel();
            simulation.leave(simulation.pilot());
            if (pilot != null && pilot.getVehicle() == this) simulation.board(pilot.getId(), Role.PASSENGER);
        }

        Pose start = pose();
        if (cruise.active()) {
            simulation.tickCabin(start, this::heading);
            tracker.publishCrew(entityData, simulation);
            cruise.tick(start, this::unoccupied);
            return;
        }
        var step = simulation.tick(start, this::heading, next -> space.clearMotion(this, start, next));
        if (!step.pose().equals(start)) {
            var next = step.pose();
            setPos(next.x(), next.y(), next.z());
            setYRot((float) next.yaw());
        } else if (step.blocked() && tickCount % 10 == 0 && pilot instanceof ServerPlayer player) {
            player.displayClientMessage(Component.translatable("starship.braked"), true);
        }
        tracker.publishCrew(entityData, simulation);
    }

    private double heading(int passengerId) {
        Entity passenger = level().getEntity(passengerId);
        return passenger == null ? getYRot() : passenger.getYRot();
    }

    @Override
    public void lerpTo(double x, double y, double z, float yaw, float pitch, int ticks) {
        if (distanceToSqr(x, y, z) > 32 * 32) {
            steps = 0;
            moveTo(x, y, z, yaw, pitch);
            return;
        }
        tx = x;
        ty = y;
        tz = z;
        targetYaw = yaw;
        steps = 2;
    }

    @Override public double lerpTargetX() { return steps > 0 ? tx : getX(); }
    @Override public double lerpTargetY() { return steps > 0 ? ty : getY(); }
    @Override public double lerpTargetZ() { return steps > 0 ? tz : getZ(); }
    @Override public float lerpTargetYRot() { return steps > 0 ? targetYaw : getYRot(); }

    private void interpolate() {
        if (steps == 0) return;
        float before = getYRot();
        lerpPositionAndRotationStep(steps--, tx, ty, tz, targetYaw, 0);
        float delta = Mth.wrapDegrees(getYRot() - before);
        for (var passenger : getPassengers()) {
            if (passenger instanceof Player player && player.isLocalPlayer()) {
                player.setYRot(player.getYRot() + delta);
                player.yRotO += delta;
            }
        }
    }
}
