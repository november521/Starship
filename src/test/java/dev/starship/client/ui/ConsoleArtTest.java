package dev.starship.client.ui;

import static org.junit.jupiter.api.Assertions.*;

import java.awt.image.BufferedImage;
import java.io.IOException;
import java.util.jar.JarFile;
import javax.imageio.ImageIO;
import org.junit.jupiter.api.Test;

class ConsoleArtTest {
    private static BufferedImage atlas() throws IOException {
        try (var jar = new JarFile(System.getProperty("starship.jar"))) {
            var entry = jar.getJarEntry("assets/starship/textures/gui/console.png");
            assertNotNull(entry);
            try (var stream = jar.getInputStream(entry)) {
                var image = ImageIO.read(stream);
                assertNotNull(image);
                assertEquals(1024, image.getWidth());
                assertEquals(1024, image.getHeight());
                assertTrue(image.getColorModel().hasAlpha());
                return image;
            }
        }
    }

    private static int visiblePixels(BufferedImage image, int x, int y, int width, int height) {
        int pixels = 0;
        for (int j = y; j < y + height; j++)
            for (int i = x; i < x + width; i++)
                if ((image.getRGB(i, j) >>> 24) >= 128) pixels++;
        return pixels;
    }

    @Test void everyIndicatorAndButtonHasAnAtlasSlot() throws IOException {
        var image = atlas();
        for (var glyph : Glyph.values()) {
            int i = glyph.ordinal();
            assertTrue(visiblePixels(image, i % 21 * 48, 928 + i / 21 * 48, 48, 48) > 10, glyph.name());
        }
        for (int i = 0; i < Console.DIGITS.length(); i++) {
            assertTrue(visiblePixels(image, i * 22, 896, 22, 32) > 3, "missing " + Console.DIGITS.charAt(i));
        }
        assertEquals(0xffffffff, image.getRGB(1016, 1016), "solid quad texel");
    }

    @Test void bothHullProjectionsAreVisibleAndContained() throws IOException {
        var image = atlas();
        for (int x : new int[]{0, 384}) {
            int opaque = visiblePixels(image, x, 512, 384, 384);
            assertTrue(opaque > 4000);
            assertEquals(opaque, visiblePixels(image, x + 2, 514, 380, 380), "clipped ship");
        }
    }

    @Test void haloEdgesFadeBelowTheTintedShadersCutoff() throws IOException {
        var image = atlas();
        for (var glow : Console.Glow.values()) {
            int x = 832 + glow.ordinal() % 2 * 128;
            int y = 576 + glow.ordinal() / 2 * 128;
            assertTrue((image.getRGB(x, y) >>> 24) > 26);
            int edge = image.getRGB(x + 49, y) >>> 24;
            assertTrue(edge > 0 && edge < 26, glow.name());
            assertEquals(0, image.getRGB(x + 63, y) >>> 24);
        }
    }
}
