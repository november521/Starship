package dev.starship.cabin;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class SurfaceChangesTest {
    @Test void firstSnapshotAndLightChangesAlwaysRebuild() {
        var changes = new SurfaceChanges();
        changes.replace(4095);
        assertEquals(0, changes.replacements());
        changes.uploaded(changes.revision());
        changes.replace(1);
        assertEquals(1, changes.replacements());
        changes.invalidate();
        changes.replace(7);
        assertEquals(0, changes.replacements());
        assertEquals(-1, changes.next(0));
        changes.uploaded(changes.revision());
        assertEquals(-1, changes.next(0));
        changes.replace(2);
        assertEquals(2, changes.next(0));
        assertEquals(-1, changes.next(3));
    }

    @Test void staleCompletionCannotForgetNewEdits() {
        var changes = new SurfaceChanges();
        changes.uploaded(0);
        changes.replace(4095);
        int stale = changes.revision();
        for (int i = 0; i < 500; i++) changes.replace(i & 1);
        changes.uploaded(stale);
        assertEquals(3, changes.replacements());
        assertEquals(0, changes.next(0));
        assertEquals(1, changes.next(1));
        assertEquals(4095, changes.next(2));
        assertEquals(-1, changes.next(4096));
        changes.uploaded(changes.revision());
        assertEquals(0, changes.replacements());
    }

    @Test void denseEditsCollapseIntoOneRebuildThenResume() {
        var changes = new SurfaceChanges();
        changes.uploaded(0);
        for (int i = 0; i < 32; i++) changes.replace(126 * i);
        assertEquals(32, changes.replacements());
        changes.replace(4095);
        assertEquals(0, changes.replacements());
        changes.uploaded(changes.revision());
        changes.replace(321);
        assertEquals(321, changes.next(0));
        assertEquals(-1, changes.next(322));
    }
}
