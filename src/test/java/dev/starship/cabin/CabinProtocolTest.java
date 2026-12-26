package dev.starship.cabin;

import dev.starship.core.geometry.Cell;
import dev.starship.core.geometry.Point;
import dev.starship.space.cabin.Walker;
import io.netty.buffer.Unpooled;
import io.netty.handler.codec.DecoderException;
import java.util.HexFormat;
import java.util.List;
import java.util.UUID;
import java.util.stream.IntStream;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

/** Fixed protocol 22 payloads. A matching change in reader and writer must still fail these tests. */
class CabinProtocolTest {
    private static final UUID SHIP = UUID.fromString("00112233-4455-6677-8899-aabbccddeeff");
    private static final UUID PLAYER = UUID.fromString("ffeeddcc-bbaa-9988-7766-554433221100");
    private static final String SHIP_BYTES = "00112233445566778899aabbccddeeff";
    private static final String PLAYER_BYTES = "ffeeddccbbaa99887766554433221100";
    private static final int SESSION = 0x10203040;
    private static final String HEADER = "ac02" + SHIP_BYTES + "0701";
    private static final String ENTRY = PLAYER_BYTES + "10203040810141f40000c1480000"
            + "3ff40000000000004004000000000000c010000000000000";
    private final FriendlyByteBuf buf = new FriendlyByteBuf(Unpooled.buffer());

    @AfterEach void release() { buf.release(); }

    // Exercise the actual registered codecs without making their fields public for tests.
    @SuppressWarnings("unchecked")
    private static <T> StreamCodec<FriendlyByteBuf, T> codec(Class<T> type) throws ReflectiveOperationException {
        var field = type.getDeclaredField("CODEC");
        field.setAccessible(true);
        return (StreamCodec<FriendlyByteBuf, T>) field.get(null);
    }

    private <T> void sample(StreamCodec<FriendlyByteBuf, T> codec, T expected, String hex) {
        buf.clear();
        buf.writeBytes(HexFormat.of().parseHex(hex));
        assertEquals(expected, codec.decode(buf));
        assertEquals(0, buf.readableBytes());
        buf.clear();
        codec.encode(buf, expected);
        assertEquals(hex, io.netty.buffer.ByteBufUtil.hexDump(buf));
    }

    @Test void movementAndClickTailsAreActionSpecific() throws ReflectiveOperationException {
        assertEquals("22", CabinInput.VERSION);
        var codec = codec(CabinInput.class);
        String head = "ac0207102030408101";
        String normal = head + "0541f40000c1480000";
        for (int action : new int[]{CabinInput.MOVE, CabinInput.ABORT, CabinInput.DRIVE}) {
            boolean driving = action == CabinInput.DRIVE;
            var msg = new CabinInput(300, 7, SESSION, 129, driving ? CabinInput.DISMOUNT : 5,
                    30.5f, -12.5f, action, 0, 0, 0, 0, 0);
            assertEquals("starship:cabin", msg.type().id().toString());
            sample(codec, msg, driving ? head + "8041f40000c148000006" : normal + (action == CabinInput.MOVE ? "00" : "04"));
        }
        sample(codec, click(CabinInput.USE, 42, 0), normal + "01800181028080012a");
        sample(codec, click(CabinInput.USE_OFF, 42, 0), normal + "05800181028080012a");
        sample(codec, click(CabinInput.BREAK, 0, 259), normal + "02800181028080018302");
        sample(codec, click(CabinInput.FINISH, 0, 259), normal + "03800181028080018302");

        buf.clear().writeBytes(HexFormat.of().parseHex(normal + "07"));
        assertThrows(DecoderException.class, () -> codec.decode(buf));
        buf.clear().writeBytes(HexFormat.of().parseHex(normal + "0180018102808001"));
        assertThrows(IndexOutOfBoundsException.class, () -> codec.decode(buf));
    }

    private static CabinInput click(int action, int neighbour, int prediction) {
        return new CabinInput(300, 7, SESSION, 129, 5, 30.5f, -12.5f, action, 128, 257, 16384, neighbour, prediction);
    }

    @Test void crewMotionAndSeatFlagsIncludeZeroBasedSeatAddress() throws ReflectiveOperationException {
        var codec = codec(CrewDelta.class);
        var feet = new Point(1.25, 2.5, -4);
        var walk = new Walker.State(feet, .125, -.25, .5, true, false, true, 4);
        var rest = new Walker.State(feet, 0, 0, 0, true, true, false, 0);
        var pilot = new CrewDelta.Entry(PLAYER, SESSION, 129, true, 30.5f, -12.5f, walk, null);
        var update = new CrewDelta(300, SHIP, 7, false, List.of(pilot));
        assertEquals("starship:crew", update.type().id().toString());
        sample(codec, update, "ac02" + SHIP_BYTES + "070001" + ENTRY + "1d04"
                + "3fc0000000000000bfd00000000000003fe0000000000000");
        for (int i = 0; i < 2; ++i) {
            var cell = i == 0 ? new Cell(-34, 0, -32) : new Cell(34, 21, 31);
            var seat = new CabinSeat.Link(301, cell);
            var passenger = new CrewDelta.Entry(PLAYER, SESSION, 129, false, 30.5f, -12.5f, rest, seat);
            sample(codec, new CrewDelta(300, SHIP, 7, true, List.of(passenger)),
                    HEADER + "01" + ENTRY + "2300ad02" + (i == 0 ? "00" : "fff605"));
        }
        buf.clear().writeBytes(HexFormat.of().parseHex(HEADER + "01" + ENTRY + "2300ad0280f705"));
        assertThrows(DecoderException.class, () -> codec.decode(buf));
    }

    @Test void acceptsEightMembersAndRejectsNineBeforeReadingEntries() throws ReflectiveOperationException {
        var codec = codec(CrewDelta.class);
        var state = new Walker.State(new Point(0, 0, 0), 0, 0, 0, true, false, false, 0);
        var members = IntStream.rangeClosed(1, 8).mapToObj(i ->
                new CrewDelta.Entry(new UUID(0, i), i, 0, i == 1, 0, 0, state, null)).toList();
        var all = new CrewDelta(300, SHIP, 7, true, members);
        codec.encode(buf, all);
        assertEquals(all, codec.decode(buf));
        assertEquals(0, buf.readableBytes());
        buf.clear().writeBytes(HexFormat.of().parseHex(HEADER + "09"));
        assertThrows(DecoderException.class, () -> codec.decode(buf));
    }

    @Test void navigationPreservesLegTargetAndUtf8Name() throws ReflectiveOperationException {
        var codec = codec(NavIntent.class);
        String head = "ac02" + SHIP_BYTES + "10203040078101";
        var mark = new NavIntent(300, SHIP, SESSION, 7, 129, NavIntent.Action.CRUISE,
                NavIntent.Target.MARK, 1.25, -4, 42, true, PLAYER, "");
        assertEquals("starship:navigation", mark.type().id().toString());
        sample(codec, mark, head + "002a033ff4000000000000c01000000000000001" + PLAYER_BYTES);
        sample(codec, new NavIntent(300, SHIP, SESSION, 7, 129, NavIntent.Action.RENAME,
                NavIntent.Target.OPEN, 0, 0, 42, false, PLAYER, "白昼"),
                head + "072a" + PLAYER_BYTES + "06e799bde698bc");
        sample(codec, new NavIntent(300, SHIP, SESSION, 7, 129, NavIntent.Action.DISEMBARK,
                NavIntent.Target.OPEN, 0, 0, 0, false, new UUID(0, 0), ""), head + "0a00");
    }

    @Test void emptyCabinAndInvalidHeadersNeedNoBlockRegistry() throws ReflectiveOperationException {
        var codec = codec(CabinDelta.class);
        String id = "ac02" + SHIP_BYTES;
        sample(codec, new CabinDelta(300, SHIP, -1, CabinPlan.DAYLIGHT, 11, true, 0, 0, List.of()),
                id + "00050000000b01000000");
        for (String header : List.of(
                "00050000000b00000000", // incremental frame without a slot
                "01ff0000000b01000000", // unknown plan
                "01050000000b01020101", // offset past the end
                "01040000000b010081088108")) { // 1025 changes in a single page
            buf.clear().writeBytes(HexFormat.of().parseHex(id + header));
            assertThrows(DecoderException.class, () -> codec.decode(buf));
        }
    }

    @Test void inputAddressesReserveZeroForMissingOrInvalidCells() {
        assertEquals(0, CabinInput.code(null));
        assertEquals(0, CabinInput.code(new Cell(0, 22, 0)));
        assertEquals(1, CabinInput.code(new Cell(-34, 0, -32)));
        assertEquals(2243, CabinInput.code(new Cell(0, 0, 0)));
        assertEquals(97152, CabinInput.code(new Cell(34, 21, 31)));
    }
}
