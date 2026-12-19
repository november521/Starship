package dev.starship.client;

import dev.starship.Starship;
import dev.starship.cabin.CabinEntity;
import dev.starship.cabin.CabinInput;
import dev.starship.core.geometry.Pose;
import dev.starship.space.cabin.Walker;
import dev.starship.space.motion.SpaceMotion;
import java.util.Collections;
import java.util.IdentityHashMap;
import java.util.Set;
import net.minecraft.client.Minecraft;
import net.minecraft.util.Mth;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.phys.Vec3;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import net.neoforged.neoforge.client.event.InputEvent;
import net.neoforged.neoforge.client.event.MovementInputUpdateEvent;
import net.neoforged.neoforge.event.entity.EntityJoinLevelEvent;
import net.neoforged.neoforge.event.entity.EntityLeaveLevelEvent;
import net.neoforged.neoforge.event.level.LevelEvent;
import net.neoforged.neoforge.network.PacketDistributor;

@EventBusSubscriber(modid = Starship.ID, value = Dist.CLIENT)
public final class CabinClient {
    private static final Set<CabinEntity> TRACKED = Collections.newSetFromMap(new IdentityHashMap<>());
    private static CabinEntity current;
    private static Pose lastPose;
    private static int previous, epoch;
    private static float lastYaw, lastPitch;

    @SubscribeEvent public static void joined(EntityJoinLevelEvent event) {
        if (event.getLevel().isClientSide && event.getEntity() instanceof CabinEntity cabin) TRACKED.add(cabin);
    }

    @SubscribeEvent public static void left(EntityLeaveLevelEvent event) {
        if (event.getLevel().isClientSide && event.getEntity() instanceof CabinEntity cabin) TRACKED.remove(cabin);
    }

    @SubscribeEvent public static void unloaded(LevelEvent.Unload event) {
        if (event.getLevel().isClientSide()) {
            TRACKED.removeIf(ship -> ship.level() == event.getLevel());
            if (current != null && current.level() == event.getLevel()) current = null;
        }
    }

    public static CabinEntity active() {
        var mc = Minecraft.getInstance();
        if (current == null || current.isRemoved() || mc.player == null || current.level() != mc.level
                || mc.player.isPassenger() || !current.contains(mc.player) || current.distanceToSqr(mc.player) > 256)
            return null;
        return current;
    }

    @SubscribeEvent public static void pre(ClientTickEvent.Pre event) {
        var mc = Minecraft.getInstance();
        if (active() != null) return;
        current = null;
        lastPose = null;
        previous = -1;
        if (mc.player != null && mc.level != null && !mc.player.isPassenger()) {
            for (var cabin : TRACKED) {
                if (cabin.level() == mc.level && cabin.contains(mc.player)) { current = cabin; break; }
            }
        }
    }

    @SubscribeEvent public static void movement(MovementInputUpdateEvent event) {
        if (active() == null || event.getEntity() != Minecraft.getInstance().player) return;
        var in = event.getInput();
        in.forwardImpulse = in.leftImpulse = 0;
        in.jumping = in.shiftKeyDown = in.up = in.down = in.left = in.right = false;
    }

    @SubscribeEvent public static void after(ClientTickEvent.Post event) {
        var mc = Minecraft.getInstance();
        if (mc.level == null || TRACKED.isEmpty()) return;
        // Vanilla smooths remote player packets on a different clock from the cabin.
        // Finish the tick in the same reference frame for *all* visible crew, including onlookers.
        for (var ship : TRACKED) {
            if (ship.level() != mc.level || ship.isRemoved()) continue;
            for (var other : mc.level.players()) {
                if (other == mc.player || other.isPassenger() || !ship.contains(other)) continue;
                var pos = ship.pose().world(ship.feet(other));
                boolean discontinuity = other.distanceToSqr(pos.x(), pos.y(), pos.z()) > 16;
                other.setPos(pos.x(), pos.y(), pos.z());
                other.setOnGround(ship.supported(other));
                if (discontinuity) other.setOldPosAndRot();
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
        var at = pose.world(cabin.feet(p));
        p.setPos(at.x(), at.y(), at.z());
        p.setDeltaMovement(Vec3.ZERO);
        p.setOnGround(cabin.supported(p));
        p.resetFallDistance();
        if (lastPose == null || epoch != cabin.epoch()) p.setOldPosAndRot();
        lastPose = pose;
        send(cabin, CabinInput.MOVE);
    }

    @SubscribeEvent public static void click(InputEvent.InteractionKeyMappingTriggered event) {
        var cabin = active();
        if (cabin == null || (!event.isUseItem() && !event.isAttack())) return;
        var p = Minecraft.getInstance().player;
        var hit = cabin.look(p, p.getYRot() - cabin.heading(), p.getXRot());
        if (!cabin.handles(p, hit, event.isUseItem())) return;
        event.setCanceled(true);
        event.setSwingHand(true);
        if (event.getHand() == InteractionHand.MAIN_HAND)
            send(cabin, event.isUseItem() ? CabinInput.USE : CabinInput.BREAK);
    }

    static void send(CabinEntity cabin, int action) {
        var mc = Minecraft.getInstance();
        var p = mc.player;
        if (!mc.level.hasChunk(cabin.chunkPosition().x, cabin.chunkPosition().z)) return;
        int keys = 0;
        if (mc.screen == null) {
            if (mc.options.keyUp.isDown()) keys |= Walker.FORWARD;
            if (mc.options.keyDown.isDown()) keys |= Walker.BACK;
            if (mc.options.keyLeft.isDown()) keys |= Walker.LEFT;
            if (mc.options.keyRight.isDown()) keys |= Walker.RIGHT;
            if (mc.options.keyJump.isDown()) keys |= Walker.JUMP;
        }
        float yaw = Mth.wrapDegrees(p.getYRot() - cabin.heading()), pitch = p.getXRot();
        if (action == CabinInput.MOVE && epoch == cabin.epoch() && previous == keys
                && Math.abs(yaw - lastYaw) < .001 && pitch == lastPitch && p.tickCount % 5 != 0) return;
        var hit = action == CabinInput.MOVE ? null : cabin.look(p, yaw, pitch);
        PacketDistributor.sendToServer(new CabinInput(cabin.getId(), cabin.epoch(), keys, yaw, pitch, action,
                hit == null ? 255 : CabinInput.code(hit.block()), hit == null ? 255 : CabinInput.code(hit.adjacent()),
                cabin.revision()));
        previous = keys;
        epoch = cabin.epoch();
        lastYaw = yaw;
        lastPitch = pitch;
    }

    private CabinClient() {}
}
