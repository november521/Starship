package dev.starship.smoke;

import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.channels.FileChannel;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import net.minecraft.client.Minecraft;
import org.lwjgl.opengl.GL11;
import org.lwjgl.opengl.GL30;

/** Unmodified frames from the test client's framebuffer, only when -PtransitCapture is supplied. */
final class FlightCapture implements AutoCloseable {
    private static final boolean VIDEO = Boolean.getBoolean("starship.transitCapture");
    private final String name;
    private FileChannel video;
    private ByteBuffer pixels;
    private ReelBuffer reel;
    private int width, height;

    FlightCapture(String name) { this.name = name; }

    void record(Minecraft mc) throws IOException {
        if (!VIDEO) return;
        var screen = mc.getMainRenderTarget();
        if (video == null) {
            video = FileChannel.open(Path.of(name + ".rgba"), StandardOpenOption.CREATE,
                    StandardOpenOption.TRUNCATE_EXISTING, StandardOpenOption.WRITE);
            width = screen.width;
            height = screen.height;
            if (System.getProperty("starship.g0", "").contains("-reel-"))
                reel = new ReelBuffer(video, width, height);
            else pixels = ByteBuffer.allocateDirect(screen.width * screen.height * 4);
            Files.writeString(Path.of("size.txt"), screen.width + "x" + screen.height);
        }
        if (screen.width != width || screen.height != height) throw new IOException("Capture was resized");
        int previous = GL11.glGetInteger(GL30.GL_READ_FRAMEBUFFER_BINDING);
        try {
            GL30.glBindFramebuffer(GL30.GL_READ_FRAMEBUFFER, screen.frameBufferId);
            if (reel != null) reel.enqueue();
            else GL11.glReadPixels(0, 0, screen.width, screen.height, GL11.GL_RGBA, GL11.GL_UNSIGNED_BYTE, pixels.clear());
        } finally {
            GL30.glBindFramebuffer(GL30.GL_READ_FRAMEBUFFER, previous);
        }
        if (pixels != null) while (pixels.hasRemaining()) video.write(pixels);
    }

    @Override public void close() throws IOException {
        try {
            if (reel != null) reel.close();
        } finally {
            reel = null;
            if (video != null) video.close();
        }
    }
}
