package dev.starship.client;

import dev.starship.Starship;
import dev.starship.cabin.CabinEntity;
import dev.starship.cabin.CabinInput;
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
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.player.Player;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.EventPriority;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.neoforge.client.event.sound.PlaySoundEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.CalculateDetachedCameraDistanceEvent;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import net.neoforged.neoforge.client.event.InputEvent;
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
    private static int sprintWindow;
    private static boolean sprintLatched;
    private static Pose lastPose;
    private static int previous, epoch;
    private static float lastYaw, lastPitch;

    @SubscribeEvent public static void keys(RegisterKeyMappingsEvent event) { event.register(PANEL); }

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
                || mc.player.isPassenger() || !current.contains(mc.player))
            return null;
        if (current.nearby(mc.player, 6)) return current;
        // The ship may move farther than the cabin's radius while a client builds a model.
        // Resume only if the local player never left the prior projected position.
        var previousPose = PREVIOUS.get(mc.player);
        return previousPose != null && previousPose.atPreviousPosition(current, mc.player) ? current : null;
    }

    @SubscribeEvent public static void pre(ClientTickEvent.Pre event) {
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
        sprintWindow = 0;
        sprintLatched = false;
        if (mc.player != null && mc.level != null && !mc.player.isPassenger()) {
            for (var cabin : TRACKED) {
                if (cabin.level() == mc.level && cabin.contains(mc.player)) { current = cabin; break; }
            }
        }
    }

    @SubscribeEvent public static void movement(MovementInputUpdateEvent event) {
        var cabin = active();
        if (cabin == null || event.getEntity() != Minecraft.getInstance().player) return;
        var in = event.getInput();
        in.forwardImpulse = in.leftImpulse = 0;
        in.jumping = in.up = in.down = in.left = in.right = false;
        in.shiftKeyDown = (Minecraft.getInstance().screen == null && Minecraft.getInstance().options.keyShift.isDown())
                || !cabin.standingFits(event.getEntity());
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
                if (other == mc.player || other.isPassenger() || !ship.contains(other)) continue;
                project(ship, other);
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
        project(cabin, p);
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

    @SubscribeEvent public static void camera(ViewportEvent.ComputeCameraAngles event) {
        var cabin = active();
        if (cabin == null || event.getCamera().getEntity() != Minecraft.getInstance().player
                || lastPose == null || cabin.epoch() != epoch) return;
        // LocalPlayer normally displays mouse yaw immediately. Interpolate only the platform's turn.
        float turn = Mth.wrapDegrees(cabin.heading() - cabin.yRotO);
        event.setYaw(event.getYaw() - turn * (1f - (float) event.getPartialTick()));
    }

    @SubscribeEvent public static void thirdPerson(CalculateDetachedCameraDistanceEvent event) {
        var ship = active();
        var camera = event.getCamera();
        float scale = event.getEntityScalingFactor();
        if (ship == null || camera.getEntity() != Minecraft.getInstance().player || scale <= 0) return;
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

    /** Feed the chosen cabin block to vanilla attack, pick-block and client HUD code. */
    public static HitResult pick(Player player) {
        var cabin = active();
        if (cabin == null || player != Minecraft.getInstance().player) return null;
        hoveredShip = cabin.getId();
        hover = cabin.look(player, player.getYRot() - cabin.heading(), player.getXRot());
        var block = cabin.target(hover);
        if (block != null) return block;
        // Do not expose the synthetic support faces, or the terrain behind the hull.
        var end = player.getEyePosition().add(player.getLookAngle().scale(player.blockInteractionRange()));
        return BlockHitResult.miss(end, Direction.UP, BlockPos.containing(end));
    }

    static Deck.Hit hovered(CabinEntity ship) {
        return ship.getId() == hoveredShip ? hover : null;
    }

    @SubscribeEvent public static void click(InputEvent.InteractionKeyMappingTriggered event) {
        var cabin = active();
        if (cabin == null || (!event.isUseItem() && !event.isAttack())) return;
        if (event.isAttack() && Minecraft.getInstance().hitResult instanceof BlockHitResult hit
                && hit.getType() == HitResult.Type.BLOCK && cabin.cellAt(hit.getBlockPos()) != null) return;
        // Do not let an unsupported item click through the hull into terrain.
        event.setCanceled(true);
        event.setSwingHand(event.isUseItem());
        if (event.getHand() != InteractionHand.MAIN_HAND) return;
        if (event.isUseItem()) send(cabin, CabinInput.USE);
    }

    private static void send(CabinEntity cabin, int action) { send(cabin, action, null, 0); }

    static boolean send(CabinEntity cabin, int action, BlockPos target, int request) {
        var mc = Minecraft.getInstance();
        var p = mc.player;
        if (!mc.level.hasChunk(cabin.chunkPosition().x, cabin.chunkPosition().z)) return false;
        int keys = 0;
        if (mc.screen == null) {
            if (mc.options.keyUp.isDown()) keys |= Walker.FORWARD;
            if (mc.options.keyDown.isDown()) keys |= Walker.BACK;
            if (mc.options.keyLeft.isDown()) keys |= Walker.LEFT;
            if (mc.options.keyRight.isDown()) keys |= Walker.RIGHT;
            if (mc.options.keyJump.isDown()) keys |= Walker.JUMP;
            if (mc.options.keyShift.isDown()) keys |= CabinInput.SECONDARY;
        }
        float yaw = Mth.wrapDegrees(p.getYRot() - cabin.heading()), pitch = p.getXRot();
        int sequence = action == CabinInput.MOVE ? 0 : cabin.latestInput(p);
        if (action == CabinInput.MOVE) {
            if (sprintWindow > 0) sprintWindow--;
            if (mc.screen != null || (keys & (Walker.SNEAK | Walker.BACK)) != 0) {
                sprintWindow = 0;
                sprintLatched = false;
            } else if ((keys & Walker.FORWARD) == 0) {
                sprintLatched = false;
            } else {
                if ((previous & Walker.FORWARD) == 0) {
                    sprintLatched = sprintWindow > 0;
                    sprintWindow = sprintLatched ? 0 : 7;
                }
                if (mc.options.keySprint.isDown()) sprintLatched = true;
                if (sprintLatched) keys |= Walker.SPRINT;
            }
            var state = cabin.motion(p);
            boolean moving = keys != 0 || previous != 0 || !state.supported() || state.sprinting()
                    || state.crouching() || state.vx() != 0 || state.vy() != 0 || state.vz() != 0 || state.jumpDelay() != 0;
            if (moving) sequence = cabin.predict(p, keys, yaw);
            else if (epoch == cabin.epoch() && Math.abs(yaw - lastYaw) < .001 && pitch == lastPitch
                    && p.tickCount % 5 != 0) return false;
        }
        var hit = switch (action) {
            case CabinInput.MOVE, CabinInput.ABORT -> null;
            case CabinInput.USE -> cabin.useTarget(p, yaw, pitch);
            default -> cabin.look(p, yaw, pitch);
        };
        if (target != null && (hit == null || !target.equals(cabin.storage(hit.block())))) return false;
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
