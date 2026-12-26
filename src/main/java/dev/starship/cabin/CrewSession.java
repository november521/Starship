package dev.starship.cabin;

import dev.starship.core.geometry.Pose;
import dev.starship.space.cabin.MotionInbox;
import dev.starship.space.cabin.Walker;
import java.util.ArrayDeque;
import java.util.UUID;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.ItemStack;

/** One server-side boarding session. The ship schedules movement and sends the resulting snapshot. */
final class CrewSession {
    record Click(CabinInput input, ItemStack held, ItemStack offhand) {}

    final ServerPlayer player;
    final Walker body;
    final CabinMining dig;
    final MotionInbox inputs = new MotionInbox();
    final ArrayDeque<Click> deferred = new ArrayDeque<>(MotionInbox.CAPACITY);
    private int session;
    CabinSeat seat;
    BridgeChair chair;
    float yaw, pitch;
    int lastClick = -10, lastLaunch = -10, lastBook = -10;
    CabinInput passed;
    CrewDelta.Entry sent;
    boolean stepped, controlling;
    int liftKeys;
    Pose departure;

    CrewSession(ServerPlayer player, Walker body) {
        this.player = player;
        this.body = body;
        dig = new CabinMining(player);
        session = nextSession();
    }

    int sessionId() { return session; }

    private int nextSession() {
        return player.getRandom().nextInt(Integer.MAX_VALUE) + 1;
    }

    void defer(CabinInput input) {
        deferred.addLast(new Click(input, player.getMainHandItem().copy(), player.getOffhandItem().copy()));
    }

    void rejectClicks() {
        for (var click : deferred) click.input().reject(player);
        deferred.clear();
        passed = null;
    }

    /** Seat transitions invalidate any in-flight packets from the previous control mode. */
    void resetInput() {
        rejectClicks();
        inputs.reset();
        session = nextSession();
    }

    /** A whole-ship transfer changes the epoch, but keeps the same boarding session. */
    void transferred() {
        controlling = false;
        inputs.reset();
        deferred.clear();
    }

    CrewDelta.Entry snapshot(UUID pilot) {
        return new CrewDelta.Entry(player.getUUID(), session, inputs.acknowledged(),
                player.getUUID().equals(pilot), yaw, pitch, body.state(), seat == null ? null : seat.link());
    }
}
