package dev.starship.storage;

import dev.starship.core.design.DaylightSpec;
import dev.starship.core.design.GungnirSpec;
import dev.starship.core.geometry.Cell;
import java.util.Map;
import net.minecraft.nbt.CompoundTag;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class ShipSaveTest {
    // Literal fixture matching alpha.1. Keep independent of the production encoder.
    private static final String KEY = "549755772928"; // BlockPos(1, 0, -10)
    private static final String SHELF = "minecraft:bookshelf";
    private static final Map<Cell, String> EXPECTED = Map.of(new Cell(1, 0, -10), SHELF);
    private final ShipSave save = new ShipSave();

    @Test void fourDeckOffsetsRoundTripAndTheOriginalBridgeStaysReadable() {
        var spec = GungnirSpec.INSTANCE;
        var old = Map.of(new Cell(1, 0, -14), SHELF);
        var tag = new CompoundTag();
        save.write(tag, old);
        assertEquals(old, save.read(tag, spec));
        assertFalse(save.readOnly());
        var cells = new java.util.HashMap<Cell, String>();
        for (int x = -4; x <= 4; x++) {
            for (int y = -19; y <= 1; y++) {
                for (int z = -35; z <= 15; z++) {
                    Cell cell = new Cell(x, y, z);
                    if (spec.accepts(cell)) cells.put(cell, SHELF);
                }
            }
        }
        assertEquals(410, cells.size());
        save.write(tag, cells);
        assertEquals(1, tag.getInt("StarshipFormat"));
        assertEquals(cells, save.read(tag, spec));
        assertFalse(save.readOnly());
        assertTrue(DecorCodec.decode(tag.getCompound("Decor"), DaylightSpec.INSTANCE)
                .keySet().stream().noneMatch(c -> c.y() < 0));
    }

    @Test void bayACollisionPreservesOriginalDecorAndLocksEdits() {
        var valid = new Cell(1, -12, -10);
        var railing = new Cell(3, -12, 1);
        var input = new CompoundTag();
        save.write(input, Map.of(valid, SHELF, railing, SHELF));
        var original = input.copy();
        assertEquals(Map.of(valid, SHELF), save.read(input, GungnirSpec.INSTANCE));
        assertTrue(save.readOnly());
        var output = new CompoundTag();
        save.write(output, Map.of());
        assertEquals(original, output);
    }

    private static CompoundTag fixture() {
        var tag = new CompoundTag();
        var decor = new CompoundTag();
        decor.putString(KEY, SHELF);
        tag.putInt("StarshipFormat", 1);
        tag.put("Decor", decor);
        return tag;
    }

    @Test void knownV1ReadsAndWritesExactlyTheLegacyFields() {
        var input = fixture();
        var blocks = save.read(input, DaylightSpec.INSTANCE);
        assertEquals(EXPECTED, blocks);
        assertFalse(save.readOnly());
        var output = new CompoundTag();
        save.write(output, blocks);
        assertEquals(input, output);
    }

    @Test void missingVersionIsLegacyAndAnEmptyShipIsWritable() {
        var input = fixture();
        input.remove("StarshipFormat");
        assertEquals(EXPECTED, save.read(input, DaylightSpec.INSTANCE));
        assertFalse(save.readOnly());
        assertTrue(save.read(new CompoundTag(), DaylightSpec.INSTANCE).isEmpty());
        assertFalse(save.readOnly());
    }

    @Test void futureFormatSurvivesRoundTripWithoutCopyingVanillaFields() {
        var input = fixture();
        input.putInt("StarshipFormat", 2);
        input.putString("StarshipNext", "opaque");
        var expected = input.copy();
        input.putInt("Fire", 123);
        assertTrue(save.read(input, DaylightSpec.INSTANCE).isEmpty());
        assertTrue(save.readOnly());
        input.getCompound("Decor").remove(KEY);
        var output = new CompoundTag();
        output.putInt("Fire", 4);
        save.write(output, Map.of());
        expected.putInt("Fire", 4);
        assertEquals(expected, output);
        assertEquals(EXPECTED, save.read(fixture(), DaylightSpec.INSTANCE));
        assertFalse(save.readOnly());
    }

    @Test void partialDecodeKeepsValidCellsAndWritesOriginalDataLosslessly() {
        var input = fixture();
        var tag = input.getCompound("Decor");
        tag.putString("malformed", SHELF);
        tag.putString("0" + KEY, SHELF);
        tag.putString("0", SHELF); // aisle
        tag.putString("274877906944", "example:missing");
        tag.putInt("900", 17);
        assertEquals(EXPECTED, save.read(input, DaylightSpec.INSTANCE));
        assertTrue(save.readOnly());
        var output = new CompoundTag();
        save.write(output, Map.of());
        assertEquals(input, output);
    }

    @Test void sameVersionWithUnknownFieldsDoesNotSilentlyLoseData() {
        var input = fixture();
        input.putString("StarshipExtra", "opaque");
        assertEquals(EXPECTED, save.read(input, DaylightSpec.INSTANCE));
        assertTrue(save.readOnly());
        var output = fixture();
        output.getCompound("Decor").putString("stale", SHELF);
        save.write(output, Map.of());
        assertEquals(input, output);
        output.getCompound("Decor").remove(KEY);
        save.write(output, Map.of());
        assertEquals(input, output);
    }

    @Test void rejectInvalidTagTypesWithoutResettingThem() {
        for (String key : new String[]{"StarshipFormat", "Decor"}) {
            var input = fixture();
            input.putString(key, "unrecognized");
            assertTrue(save.read(input, DaylightSpec.INSTANCE).isEmpty());
            assertTrue(save.readOnly());
            var output = new CompoundTag();
            save.write(output, Map.of());
            assertEquals(input, output);
        }
    }
}
