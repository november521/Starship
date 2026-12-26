package dev.starship.benchmark;

import io.netty.channel.ChannelHandlerContext;
import io.netty.channel.ChannelDuplexHandler;
import io.netty.channel.ChannelPromise;
import io.netty.util.ReferenceCountUtil;
import java.util.ArrayList;
import java.util.List;
import net.minecraft.client.Minecraft;
import net.minecraft.network.protocol.common.ClientboundCustomPayloadPacket;
import net.minecraft.network.protocol.common.ServerboundCustomPayloadPacket;

/**
 * In a disposable local world, hold room edits and confirmations and batch the last two mine inputs.
 * Drive the gate by client tick, not wall time. Other packets and every server action stay live.
 */
final class MiningDelay extends ChannelDuplexHandler {
    private record Write(Object packet, ChannelPromise promise) {}
    private final List<Write> outgoing = new ArrayList<>();
    private boolean batch;
    private final List<Object> held = new ArrayList<>();
    private ChannelHandlerContext context;
    private boolean hold;
    private int delivered;

    private void gate(boolean enabled) {
        if (context == null) throw new IllegalStateException("Missing mining delay handler");
        context.executor().submit(() -> {
            hold = enabled;
            if (enabled) return;
            if (held.isEmpty()) throw new IllegalStateException("Did not delay any block packets");
            delivered += held.size();
            for (var packet : held) context.fireChannelRead(packet);
            held.clear();
            context.fireChannelReadComplete();
        }).syncUninterruptibly();
    }

    @Override public void channelRead(ChannelHandlerContext ctx, Object message) {
        if (hold && message instanceof ClientboundCustomPayloadPacket packet) {
            var id = packet.payload().type().id();
            if (id.getNamespace().equals("starship") && (id.getPath().equals("room")
                    || id.getPath().equals("cracks") || id.getPath().equals("break_rejected"))) {
                held.add(message);
                return;
            }
        }
        ctx.fireChannelRead(message);
    }

    @Override public void write(ChannelHandlerContext ctx, Object message, ChannelPromise promise) {
        if (batch && message instanceof ServerboundCustomPayloadPacket packet
                && packet.payload().type().id().toString().equals("starship:cabin")) {
            outgoing.add(new Write(message, promise));
            return;
        }
        ctx.write(message, promise);
    }

    private void flushInputs() {
        batch = false;
        if (outgoing.size() < 2) throw new IllegalStateException("No consecutive mining inputs");
        System.out.println("Batched cabin inputs=" + outgoing.size());
        for (var entry : outgoing) context.write(entry.packet(), entry.promise());
        outgoing.clear();
        context.flush();
    }

    @Override public void handlerRemoved(ChannelHandlerContext ctx) {
        for (var entry : outgoing) {
            ReferenceCountUtil.release(entry.packet());
            entry.promise().cancel(false);
        }
        outgoing.clear();
        for (var packet : held) ReferenceCountUtil.release(packet);
        held.clear();
    }

    void step(Minecraft mc, Chamber room, int t, int serverMask) {
        if (t == 0) {
            var pipe = mc.player.connection.getConnection().channel().pipeline();
            pipe.addBefore("packet_handler", "starship_dig_delay", this);
            context = pipe.context(this);
        }
        switch (t) {
            case 24, 119, 304 -> gate(true);
            case 311 -> context.executor().submit(() -> { batch = true; }).syncUninterruptibly();
            case 313 -> context.executor().submit(this::flushInputs).syncUninterruptibly();
            case 41, 136, 317 -> {
                int expected = t == 136 ? 1 : 7;
                int actual = 0;
                for (int i = 0; i < 3; i++) {
                    if (!mc.level.isEmptyBlock(room.target(i))) actual |= 1 << i;
                }
                if (serverMask != 0 || actual != expected)
                    throw new IllegalStateException("Delayed dig at " + t + " server=" + serverMask + " mirror=" + actual);
                System.out.println("Delayed dig at " + t + " server=" + serverMask + " mirror=" + actual);
                gate(false);
            }
            case 340 -> {
                if (delivered < 14 || serverMask != 0 || !mc.level.isEmptyBlock(room.target(0)))
                    throw new IllegalStateException("Unconfirmed removals after " + delivered + " replies");
                System.out.println("Delayed mining packets=" + delivered);
                context.pipeline().remove(this);
            }
        }
    }
}
