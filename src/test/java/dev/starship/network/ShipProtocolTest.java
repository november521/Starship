package dev.starship.network;

import dev.starship.core.controls.Keys;
import dev.starship.network.ShipProtocol.Controls;
import dev.starship.network.ShipProtocol.Edit;
import io.netty.buffer.Unpooled;
import java.util.UUID;
import net.minecraft.network.FriendlyByteBuf;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class ShipProtocolTest {
    private final FriendlyByteBuf buffer = new FriendlyByteBuf(Unpooled.buffer());

    @AfterEach void releaseBuffer() {
        buffer.release();
    }

    @Test void v1ControlBitsAndChannelsStayStable() {
        assertEquals("1", ShipProtocol.VERSION);
        assertEquals("starship:input", Controls.TYPE.id().toString());
        assertEquals("starship:edit", Edit.TYPE.id().toString());
        assertArrayEquals(new int[]{1, 2, 4, 8, 16, 32, 64},
                new int[]{Keys.FORWARD, Keys.BACK, Keys.LEFT, Keys.RIGHT, Keys.UP, Keys.DOWN, Keys.BRAKE});
        for (int value = 0; value < 256; value++) {
            buffer.clear();
            buffer.writeByte(value);
            var command = Controls.CODEC.decode(buffer);
            assertEquals(value & 127, command.keys());
            assertEquals(0, buffer.readableBytes());
            Controls.CODEC.encode(buffer, command);
            assertEquals(1, buffer.readableBytes());
            assertEquals(value & 127, buffer.readUnsignedByte());
        }
    }

    @Test void editIsOnlyAOneByteIntent() {
        for (boolean place : new boolean[]{false, true}) {
            Edit.CODEC.encode(buffer, new Edit(place));
            assertEquals(1, buffer.readableBytes());
            assertEquals(place ? 1 : 0, buffer.getUnsignedByte(buffer.readerIndex()));
            assertEquals(place, Edit.CODEC.decode(buffer).place());
            assertEquals(0, buffer.readableBytes());
        }
    }

    @Test void arrivalAcknowledgementCarriesOnlyTheVoyageId() {
        var ready = new CruiseProtocol.Ready(UUID.randomUUID());
        assertEquals("starship:cruise_ready", ready.type().id().toString());
        CruiseProtocol.Ready.CODEC.encode(buffer, ready);
        assertEquals(16, buffer.readableBytes());
        assertEquals(ready, CruiseProtocol.Ready.CODEC.decode(buffer));
        assertEquals(0, buffer.readableBytes());
    }
}
