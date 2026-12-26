package dev.starship.client;

import dev.starship.Starship;
import dev.starship.cabin.CabinEntity;
import dev.starship.cabin.CabinInput;
import dev.starship.cabin.CabinPlan;
import dev.starship.cabin.GungnirDeck;
import dev.starship.cabin.NavMode;
import dev.starship.core.controls.Keys;
import dev.starship.core.geometry.Cell;
import dev.starship.core.geometry.Point;
import dev.starship.core.geometry.Pose;
import dev.starship.space.cabin.Deck;
import dev.starship.space.cabin.Walker;
import dev.starship.space.motion.SpaceMotion;
import java.util.Collections;
import java.util.IdentityHashMap;
import java.util.Map;
import java.util.Set;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Camera;
import net.minecraft.client.Minecraft;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.util.Mth;
import net.minecraft.tags.FluidTags;
import net.minecraft.world.level.material.FogType;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.phys.Vec3;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.EventPriority;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.neoforge.client.event.sound.PlaySoundEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.CalculateDetachedCameraDistanceEvent;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import net.neoforged.neoforge.client.event.ViewportEvent;
import net.neoforged.neoforge.client.event.MovementInputUpdateEvent;
import net.neoforged.neoforge.client.event.RegisterKeyMappingsEvent;
import org.lwjgl.glfw.GLFW;
import net.neoforged.neoforge.event.entity.EntityJoinLevelEvent;
import net.neoforged.neoforge.event.entity.EntityLeaveLevelEvent;
import net.neoforged.neoforge.event.level.LevelEvent;
import net.neoforged.neoforge.network.PacketDistributor;

@EventBusSubscriber(modid = Starship.ID, value = Dist.CLIENT)
public final class CabinClient {
    static final KeyMapping PANEL = ClientEvents.key("panel", GLFW.GLFW_KEY_V);
    private static final Set<CabinEntity> TRACKED = Collections.newSetFromMap(new IdentityHashMap<>());
    private static final Map<Player, CrewProjection> PREVIOUS = new IdentityHashMap<>();
    private static Deck.Hit hover;
    private static int hoveredShip;
    private static CabinEntity current;
    private static Pose lastPose;
    private static int previous, epoch, liftKeys;
    private static float lastYaw, lastPitch;

    @SubscribeEvent public static void keys(RegisterKeyMappingsEvent event) { event.register(PANEL); }

    @SubscribeEvent public static void shaders(net.neoforged.neoforge.client.event.RegisterShadersEvent event) {
        FlightBackdrop.register(event);
        FlightWake.register(event);
    }

    @SubscribeEvent public static void joined(EntityJoinLevelEvent event) {
        if (event.getLevel().isClientSide && event.getEntity() instanceof CabinEntity cabin) TRACKED.add(cabin);
    }

    @SubscribeEvent public static void left(EntityLeaveLevelEvent event) {
        if (!event.getLevel().isClientSide) return;
        if (event.getEntity() instanceof CabinEntity cabin) {
            CabinMeshes.release(cabin);
            TRACKED.remove(cabin);
            PREVIOUS.values().removeIf(entry -> entry.ship == cabin);
        }
        if (event.getEntity() instanceof Player player) PREVIOUS.remove(player);
    }

    @SubscribeEvent public static void unloaded(LevelEvent.Unload event) {
        if (event.getLevel().isClientSide()) {
            FlightGround.release(event.getLevel());
            FlightWake.close();
            CabinShell.releaseModels();
            TRACKED.removeIf(ship -> {
                if (ship.level() != event.getLevel()) return false;
                CabinMeshes.release(ship);
                return true;
            });
            PREVIOUS.keySet().removeIf(p -> p.level() == event.getLevel());
            if (current != null && current.level() == event.getLevel()) current = null;
        }
    }

    @SubscribeEvent(priority = EventPriority.HIGHEST)
    public static void blockSound(PlaySoundEvent event) { CabinDigging.sound(event); }

    public static CabinEntity active() {
        var mc = Minecraft.getInstance();
        if (current == null || current.isRemoved() || mc.player == null || current.level() != mc.level
                || !current.contains(mc.player) || mc.player.isPassenger() && !current.seated(mc.player))
            return null;
        if (current.nearby(mc.player, 6)) return current;
        // The ship may move farther than the cabin's radius while a client builds a model.
        // Resume only if the local player never left the prior projected position.
        var previousPose = PREVIOUS.get(mc.player);
        return previousPose != null && previousPose.atPreviousPosition(current, mc.player) ? current : null;
    }

    @SubscribeEvent public static void pre(ClientTickEvent.Pre event) {
        liftKeys = 0;
        var mc = Minecraft.getInstance();
        var aboard = active();
        while (PANEL.consumeClick()) {
            if (aboard != null && mc.screen == null) mc.setScreen(new CabinPanel(aboard));
        }
        if (aboard != null) return;
        current = null;
        hover = null;
        lastPose = null;
        previous = -1;
        if (mc.player != null && mc.level != null) {
            for (var cabin : TRACKED) {
                if (cabin.level() == mc.level && cabin.contains(mc.player)) { current = cabin; break; }
            }
        }
    }

    public static Vec3 wellMotion(Player player, Vec3 motion) {
        if (TRACKED.isEmpty()) return motion;
        var effect = player.getEffect(MobEffects.LEVITATION);
        if (effect == null || effect.getAmplifier() != 3 || player.isPassenger()) return motion;
        for (var ship : TRACKED) {
            if (ship.level() != player.level() || ship.wellRider() != player.getId() || ship.isRemoved()) continue;
            var step = ship.guideWell(player, motion);
            player.setDeltaMovement(step);
            return step;
        }
        return motion;
    }

    @SubscribeEvent public static void movement(MovementInputUpdateEvent event) {
        var cabin = active();
        if (cabin == null || event.getEntity() != Minecraft.getInstance().player || event.getEntity().isPassenger()) return;
        if (cabin.driving(event.getEntity())) {
            var input = event.getInput();
            input.forwardImpulse = input.leftImpulse = 0;
            input.up = input.down = input.left = input.right = input.jumping = input.shiftKeyDown = false;
            return;
        }
        var input = event.getInput();
        if ((input.jumping || input.shiftKeyDown) && cabin.plan() == CabinPlan.GUNGNIR) {
            var state = cabin.motion(event.getEntity());
            if (state.supported() && (GungnirDeck.lift(state.feet()) >= 0
                    || input.shiftKeyDown && GungnirDeck.exit(state.feet()))) {
                // Keep the ordered key edge, without triggering vanilla double-tap flight
                // or a one-frame sneak camera dip while the server validates the pad.
                liftKeys = (input.jumping ? Walker.JUMP : 0) | (input.shiftKeyDown ? Walker.SNEAK : 0);
                input.jumping = input.shiftKeyDown = false;
                return;
            }
        }
        // Preserve keyboard, controller and mod input for LocalPlayer.aiStep, including double taps.
        if (!event.getEntity().getAbilities().flying && !cabin.standingFits(event.getEntity()))
            event.getInput().shiftKeyDown = true;
    }

    @SubscribeEvent public static void after(ClientTickEvent.Post event) {
        var mc = Minecraft.getInstance();
        if (mc.level == null || TRACKED.isEmpty()) return;
        PREVIOUS.entrySet().removeIf(e -> !e.getValue().ship.contains(e.getKey()) || e.getKey().isRemoved());
        // Vanilla smooths remote player packets on a different clock from the cabin.
        // Finish the tick in the same reference frame for *all* visible crew, including onlookers.
        for (var ship : TRACKED) {
            if (ship.level() != mc.level || ship.isRemoved()) continue;
            ship.finishDeparture(mc.player);
            ship.expireRemovals(mc.player);
            ship.cargo.project(ship);
            for (var other : mc.level.players()) {
                if (!ship.contains(other)) continue;
                if (other.isPassenger()) {
                    PREVIOUS.remove(other);
                    ship.carryRider(other);
                } else if (other != mc.player) project(ship, other);
            }
        }
        var cabin = active();
        if (cabin == null) return;
        var p = mc.player;
        var pose = cabin.pose();
        if (lastPose != null && epoch == cabin.epoch() && lastPose.yaw() != pose.yaw()) {
            float turn = (float) new SpaceMotion(lastPose, pose).yawDeltaDegrees();
            p.setYRot(p.getYRot() + turn);
            p.yRotO += turn;
        }
        send(cabin, CabinInput.MOVE);
        if (!p.isPassenger()) project(cabin, p);
        lastPose = pose;
    }

    public static boolean projected(Player player) {
        var projection = PREVIOUS.get(player);
        return projection != null && projection.applies(projection.ship, player);
    }

    private static void project(CabinEntity ship, Player player) {
        var projection = PREVIOUS.get(player);
        if (projection == null || !projection.applies(ship, player)) {
            projection = new CrewProjection(ship, player);
            PREVIOUS.put(player, projection);
        }
        projection.update(player);
    }

    @SubscribeEvent public static void descent(net.neoforged.neoforge.client.event.RenderLevelStageEvent event) {
        FlightGround.falling(event);
        FlightGround.afterWorld(event);
    }

    @SubscribeEvent public static void camera(ViewportEvent.ComputeCameraAngles event) {
        var cabin = active();
        if (cabin == null || event.getCamera().getEntity() != Minecraft.getInstance().player
                || lastPose == null || cabin.epoch() != epoch) return;
        if (event.getCamera().isDetached() && cabin.driving(Minecraft.getInstance().player)) {
            float pitch = Minecraft.getInstance().options.getCameraType().isMirrored() ? -15 : 15;
            event.setPitch(Mth.clamp(event.getPitch() + pitch, -89, 89));
            float scale = Minecraft.getInstance().options.screenEffectScale().get().floatValue();
            event.setRoll(event.getRoll() + 2.35f * scale * FlightGround.bank(cabin, (float)event.getPartialTick()));
        }
        // LocalPlayer normally displays mouse yaw immediately. Interpolate only the platform's turn.
        float turn = Mth.wrapDegrees(cabin.heading() - cabin.yRotO);
        event.setYaw(event.getYaw() - turn * (1f - (float) event.getPartialTick()));
    }

    @SubscribeEvent public static void thirdPerson(CalculateDetachedCameraDistanceEvent event) {
        var ship = active();
        var camera = event.getCamera();
        float scale = event.getEntityScalingFactor();
        if (ship == null || camera.getEntity() != Minecraft.getInstance().player || scale <= 0) return;
        if (ship.driving(Minecraft.getInstance().player)) {
            float power = FlightGround.power(ship, camera.getPartialTickTime());
            float effects = Minecraft.getInstance().options.screenEffectScale().get().floatValue();
            float pullback = 1 + .085f * power * effects;
            event.setDistance((ship.plan() == CabinPlan.DAYLIGHT ? 39 : 89) * pullback / scale);
            return;
        }
        var eye = localCamera(ship, camera);
        double yaw = Mth.rotLerp(camera.getPartialTickTime(), ship.yRotO, ship.heading());
        double d = ship.cameraDistance(eye, camera.getYRot() - yaw, camera.getXRot(), event.getDistance() * scale);
        event.setDistance((float) (d / scale));
    }

    static Pose renderPose(CabinEntity ship, float f) {
        double yaw = Mth.rotLerp(f, ship.yRotO, ship.heading());
        return new Pose(Mth.lerp(f, ship.xOld, ship.getX()), Mth.lerp(f, ship.yOld, ship.getY()),
                Mth.lerp(f, ship.zOld, ship.getZ()), yaw);
    }

    private static Point localCamera(CabinEntity ship, Camera camera) {
        var pos = camera.getPosition();
        return renderPose(ship, camera.getPartialTickTime()).local(new Point(pos.x, pos.y, pos.z));
    }

    /** Use the actual interpolated camera. In third person it may be above the swimmer. */
    public static FogType liquid(Camera camera) {
        var ship = active();
        if (ship == null || !ship.hasFluids() || camera.getEntity() != Minecraft.getInstance().player) return null;
        var eye = localCamera(ship, camera);
        var c = new Cell(Mth.floor(eye.x() + .5), Mth.floor(eye.y()), Mth.floor(eye.z()));
        var pos = ship.storage(c);
        if (pos == null) return null;
        var state = ship.level().getFluidState(pos);
        if (state.isEmpty() || eye.y() - c.y() >= state.getHeight(ship.level(), pos)) return null;
        if (state.is(FluidTags.WATER)) return FogType.WATER;
        return state.is(FluidTags.LAVA) ? FogType.LAVA : null;
    }

    /** Compare hits at their real distance. Only the winner returns to storage coordinates. */
    private static final class Candidate extends BlockHitResult {
        final BlockHitResult local;

        Candidate(net.minecraft.world.phys.Vec3 world, BlockHitResult local) {
            super(world, local.getDirection(), local.getBlockPos(), local.isInside());
            this.local = local;
        }
    }

    public static HitResult pick(Player player, double range, float partial) {
        var cabin = active();
        if (cabin == null || player != Minecraft.getInstance().player) return null;
        hoveredShip = cabin.getId();
        hover = cabin.driving(player) ? null : cabin.look(player, player.getYRot() - cabin.heading(), player.getXRot());
        var eye = player.getEyePosition(partial);
        var view = player.getViewVector(partial);
        if (hover == null) {
            var end = eye.add(view.scale(range));
            return BlockHitResult.miss(end, Direction.UP, BlockPos.containing(end));
        }
        var feet = cabin.feet(player);
        var point = hover.contact();
        double distance = new net.minecraft.world.phys.Vec3(feet.x(), feet.y() + player.getEyeHeight(), feet.z())
                .distanceTo(new net.minecraft.world.phys.Vec3(point.x(), point.y(), point.z()));
        var world = eye.add(view.scale(distance));
        var block = cabin.target(hover);
        return block == null || cabin.cellAt(block.getBlockPos()) == null
                ? BlockHitResult.miss(world, Direction.UP, BlockPos.containing(world))
                : new Candidate(world, block);
    }

    public static HitResult resolve(HitResult hit) {
        if (hit instanceof Candidate candidate) return candidate.local;
        if (hit.getType() == HitResult.Type.ENTITY) hover = null;
        return hit;
    }

    public static Deck.Hit hovered(CabinEntity ship) {
        return ship.getId() == hoveredShip ? hover : null;
    }

    /** The hull supports placement, but its backing glass must never be mined or middle-clicked. */
    public static HitResult support(HitResult hit) {
        if (hit == null || hit.getType() != HitResult.Type.MISS || hover == null) return hit;
        var ship = active();
        if (ship == null || hovered(ship) == null || !ship.supportsPlacement(hover)) return hit;
        if (!ship.prepareUse()) return hit;
        var support = ship.target(hover);
        return support == null ? hit : support;
    }

    private static void send(CabinEntity cabin, int action) { send(cabin, action, null, 0); }

    public static boolean send(CabinEntity cabin, int action, BlockPos target, int request) {
        var mc = Minecraft.getInstance();
        var p = mc.player;
        if (!mc.level.hasChunk(cabin.chunkPosition().x, cabin.chunkPosition().z)) return false;
        int keys = p.isSecondaryUseActive() ? CabinInput.SECONDARY : 0;
        float yaw = Mth.wrapDegrees(p.getYRot() - cabin.heading()), pitch = p.getXRot();
        if (cabin.driving(p)) {
            if (action != CabinInput.MOVE) return false;
            // Never predict a walking step for a helm command. The server advances exactly once per tick.
            if (!mc.isWindowActive()) keys = Keys.BRAKE;
            else if (mc.screen instanceof CabinPanel && cabin.navigation() != NavMode.MANUAL) keys = 0;
            else if (mc.screen != null) keys = Keys.BRAKE;
            else keys = mc.options.keyShift.isDown() ? CabinInput.DISMOUNT : ClientEvents.flightKeys(mc);
            PacketDistributor.sendToServer(CabinInput.of(cabin, p, cabin.leg(), keys, yaw, pitch, CabinInput.DRIVE, null));
            previous = -1;
            epoch = cabin.epoch();
            return true;
        }
        int sequence = action == CabinInput.MOVE ? 0 : cabin.latestInput(p);
        if (action == CabinInput.MOVE) {
            keys |= liftKeys;
            var input = p.input;
            if (input.forwardImpulse > 0) keys |= Walker.FORWARD;
            if (input.forwardImpulse < 0) keys |= Walker.BACK;
            if (input.leftImpulse > 0) keys |= Walker.LEFT;
            if (input.leftImpulse < 0) keys |= Walker.RIGHT;
            if (input.jumping) keys |= Walker.JUMP;
            if (p.isSprinting()) keys |= Walker.SPRINT;
            var state = cabin.motion(p);
            boolean moving = keys != 0 || previous != 0 || !state.supported() || state.sprinting()
                    || state.crouching() || state.vx() != 0 || state.vy() != 0 || state.vz() != 0 || state.jumpDelay() != 0;
            // A rider still aims and acknowledges transfers, but does not take walking steps.
            if (moving && !p.isPassenger()) sequence = cabin.predict(p, keys, yaw);
            else if (epoch == cabin.epoch() && Math.abs(yaw - lastYaw) < .001 && pitch == lastPitch
                    && p.tickCount % 5 != 0) return false;
        }
        var hit = switch (action) {
            case CabinInput.MOVE, CabinInput.ABORT -> null;
            default -> cabin.look(p, yaw, pitch);
        };
        if (target != null) {
            var actual = cabin.target(hit);
            if (actual == null || !target.equals(actual.getBlockPos())) return false;
        }
        PacketDistributor.sendToServer(CabinInput.of(cabin, p, sequence, keys, yaw, pitch, action, hit, request));
        if (action != CabinInput.MOVE) return true;
        previous = keys;
        epoch = cabin.epoch();
        lastYaw = yaw;
        lastPitch = pitch;
        return true;
    }

    private CabinClient() {}
}
