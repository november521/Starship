package dev.starship.smoke;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.ByteBuffer;
import java.nio.channels.FileChannel;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.Executors;
import java.util.concurrent.ExecutorService;
import org.lwjgl.opengl.GL11;
import org.lwjgl.opengl.GL15;
import org.lwjgl.opengl.GL21;

/**
 * Smoke client only. Keep a short FIFO of GPU readbacks so capturing a long
 * cruise does not force the driver to drain the command queue every frame.
 * Only the render thread touches GL. The writer receives completed CPU copies.
 */
final class ReelBuffer implements AutoCloseable {
    private static final int CAPACITY = 4;
    private static final int TARGET = GL21.GL_PIXEL_PACK_BUFFER;

    private static final class Slot {
        final int id = GL15.glGenBuffers();
        final ByteBuffer bytes;
        CompletableFuture<Void> written = CompletableFuture.completedFuture(null);
        Slot(int size) {
            bytes = ByteBuffer.allocateDirect(size);
            GL15.glBindBuffer(TARGET, id);
            GL15.glBufferData(TARGET, size, GL15.GL_STREAM_READ);
        }
    }

    private final FileChannel out;
    private final Slot[] slots = new Slot[CAPACITY];
    private final ExecutorService writer = Executors.newSingleThreadExecutor(
            Thread.ofPlatform().name("Starship smoke recording").daemon(true).factory());
    private final int width, height;
    private int submitted, saved;

    ReelBuffer(FileChannel out, int width, int height) {
        this.out = out;
        this.width = width;
        this.height = height;
        int previous = GL11.glGetInteger(GL21.GL_PIXEL_PACK_BUFFER_BINDING);
        try {
            for (int i = 0; i < CAPACITY; i++) slots[i] = new Slot(width * height * 4);
        } finally {
            GL15.glBindBuffer(TARGET, previous);
        }
    }

    void enqueue() {
        int previous = GL11.glGetInteger(GL21.GL_PIXEL_PACK_BUFFER_BINDING);
        try {
            if (submitted - saved == CAPACITY) publish();
            GL15.glBindBuffer(TARGET, slots[submitted % CAPACITY].id);
            GL11.glReadPixels(0, 0, width, height, GL11.GL_RGBA, GL11.GL_UNSIGNED_BYTE, 0L);
            submitted++;
        } finally {
            GL15.glBindBuffer(TARGET, previous);
        }
    }

    private void publish() {
        var slot = slots[saved % CAPACITY];
        slot.written.join();
        GL15.glBindBuffer(TARGET, slot.id);
        GL15.glGetBufferSubData(TARGET, 0, slot.bytes.clear());
        slot.written = CompletableFuture.runAsync(() -> {
            try {
                while (slot.bytes.hasRemaining()) out.write(slot.bytes);
            } catch (IOException failure) {
                throw new UncheckedIOException(failure);
            }
        }, writer);
        saved++;
    }

    @Override public void close() {
        int previous = GL11.glGetInteger(GL21.GL_PIXEL_PACK_BUFFER_BINDING);
        try {
            while (saved < submitted) publish();
            for (var slot : slots) slot.written.join();
        } finally {
            GL15.glBindBuffer(TARGET, previous);
            for (var slot : slots) GL15.glDeleteBuffers(slot.id);
            writer.close();
        }
    }
}
