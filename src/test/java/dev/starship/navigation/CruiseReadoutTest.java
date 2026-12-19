package dev.starship.navigation;

import dev.starship.core.geometry.Pose;
import dev.starship.cruise.ChunkArea;
import dev.starship.cruise.CruiseDrive;
import dev.starship.cruise.Voyage;
import java.util.UUID;
import net.minecraft.nbt.CompoundTag;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class CruiseReadoutTest {
    @Test void roundTripUsesExactServerChunkRangeAndPreservesNavigation() {
        var start = new Pose(-351, 142, 15, 17.125);
        var trip = new Voyage(new CruiseDrive(512, 128, 65536, 100, 80), start, CruiseDrive.ahead(start, 2000));
        trip.tick(() -> fail("no arrival expected"), false);
        var display = CruiseReadout.from(UUID.randomUUID(), trip, new ChunkArea(-60, 118, -57, 121));
        assertEquals(display, CruiseReadout.decode(display.encode()));
        assertNull(CruiseReadout.decode(new CompoundTag()));
    }
}
