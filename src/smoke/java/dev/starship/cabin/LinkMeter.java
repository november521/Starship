package dev.starship.cabin;

import io.netty.buffer.ByteBuf;
import io.netty.channel.ChannelDuplexHandler;
import io.netty.channel.ChannelHandlerContext;
import io.netty.channel.ChannelOutboundHandlerAdapter;
import io.netty.channel.ChannelPromise;
import java.net.InetSocketAddress;
import net.minecraft.network.protocol.BundlePacket;
import net.minecraft.network.protocol.common.ClientboundCustomPayloadPacket;
import net.minecraft.server.level.ServerPlayer;

/** Test-only counters. Only on the two local test connections. Never retain a buffer or its contents. */
public final class LinkMeter {
    private final String role;
    private volatile long up, down, packets, blocks, resets, crew;
    private long up0, down0, packets0, blocks0, resets0, crew0;

    public LinkMeter(ServerPlayer player) {
        role = player.getGameProfile().getName();
        var channel = player.connection.getConnection().channel();
        if (!player.serverLevel().getServer().isDedicatedServer()
                || !(channel.remoteAddress() instanceof InetSocketAddress peer) || !peer.getAddress().isLoopbackAddress()
                || !(role.equals("G0Pilot") || role.equals("G0Mate"))) throw new IllegalStateException("Wrong test connection");

        // At the socket end count framed bytes, including compression and traffic from the base game.
        channel.pipeline().addFirst("g0_wire", new ChannelDuplexHandler() {
            @Override public void channelRead(ChannelHandlerContext ctx, Object msg) {
                if (msg instanceof ByteBuf bytes) up += bytes.readableBytes();
                ctx.fireChannelRead(msg);
            }

            @Override public void write(ChannelHandlerContext ctx, Object msg, ChannelPromise promise) {
                if (msg instanceof ByteBuf bytes) down += bytes.readableBytes();
                ctx.write(msg, promise);
            }
        });
        // At the object end count transmitted cell records. No re-encoding on the event loop.
        channel.pipeline().addBefore("packet_handler", "g0_messages", new ChannelOutboundHandlerAdapter() {
            @Override public void write(ChannelHandlerContext ctx, Object msg, ChannelPromise promise) {
                count(msg);
                ctx.write(msg, promise);
            }
        });
    }

    private void count(Object message) {
        if (message instanceof BundlePacket<?> group) {
            for (var packet : group.subPackets()) count(packet);
        } else if (message instanceof ClientboundCustomPayloadPacket packet) {
            if (packet.payload() instanceof CabinDelta room) {
                packets++;
                blocks += room.changes().size();
                if (room.reset() && room.offset() == 0) resets++;
            } else if (packet.payload() instanceof CrewDelta) crew++;
        }
    }

    public static StringBuilder header() {
        return new StringBuilder("phase,player,ticks,from_client_bytes,to_client_bytes,room_packets,room_cells,full_views,crew_packets\n");
    }

    public void sample(StringBuilder log, String name, int ticks, int expectedCells) {
        long u = up, d = down, p = packets, b = blocks, r = resets, c = crew;
        if (ticks > 0) {
            log.append(name).append(',').append(role).append(',').append(ticks).append(',')
                    .append(u - up0).append(',').append(d - down0).append(',').append(p - packets0)
                    .append(',').append(b - blocks0).append(',').append(r - resets0).append(',').append(c - crew0).append('\n');
            if (d <= down0 || u < up0 || p < packets0 || b < blocks0 || c < crew0 || r < resets0
                    || expectedCells < 0 && b - blocks0 < -expectedCells
                    || expectedCells >= 0 && (b - blocks0 != expectedCells || r != resets0))
                throw new IllegalStateException("Incorrect network totals\n" + log);
        }
        up0 = u;
        down0 = d;
        packets0 = p;
        blocks0 = b;
        resets0 = r;
        crew0 = c;
    }
}
