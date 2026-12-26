import java.awt.image.BufferedImage;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Random;
import javax.imageio.ImageIO;

/** Rebuild the periodic scalar fields for the high-flight shader with Java 21.
 * R = soft weather, G = broken cloud, B = rough ground, A = cell jitter.
 * This is numeric texture data, independent of the world seed and camera. */
public final class AirFields {
    private static final int N = 512;
    private static final float[] VALUES = new float[N * N];

    private static double field(double u, double v, int cells) {
        double x = u * cells, y = v * cells;
        int i = (int)Math.floor(x), j = (int)Math.floor(y);
        double s = x - i, t = y - j;
        s = s * s * (3 - 2 * s);
        t = t * t * (3 - 2 * t);
        int a = (i & (cells-1)), b = (i + 1 & (cells-1));
        int c = (j & (cells-1)) * N, d = (j + 1 & (cells-1)) * N;
        return (1-t) * ((1-s) * VALUES[c+a] + s * VALUES[c+b])
                + t * ((1-s) * VALUES[d+a] + s * VALUES[d+b]);
    }

    private static int byteValue(double n) {
        return Math.clamp((int)Math.round(255 * n), 0, 255);
    }

    public static void main(String[] args) throws IOException {
        var random = new Random(2356711);
        for (int i = 0; i < VALUES.length; i++) VALUES[i] = random.nextFloat();
        var image = new BufferedImage(N, N, BufferedImage.TYPE_INT_ARGB);
        for (int y = 0; y < N; y++) for (int x = 0; x < N; x++) {
            double u = (x + .5) / N, v = (y + .5) / N;
            double wu = u + .07 * field(u + .17, v, 8), wv = v + .055 * field(v - .03, u, 8);
            double weather = .55 * field(wu, wv, 4) + .26 * field(u, v, 8) + .19 * field(wv, wu, 16);
            double cloud = .43 * field(wu, wv, 8) + .26 * field(u, v, 16) + .16 * field(wv, wu, 32)
                    + .095 * field(u, v, 64) + .055 * field(u, v, 128);
            double relief = .40 * field(u, v, 32) + .27 * field(v, u, 64)
                    + .19 * field(u, v, 128) + .14 * field(v, u, 256);
            image.setRGB(x, y, byteValue(VALUES[x + y * N]) << 24 | byteValue(weather) << 16
                    | byteValue(.5 + (cloud - .5) * 1.43) << 8 | byteValue(.5 + (relief - .5) * 1.48));
        }
        var file = Path.of("src/main/resources/assets/starship/textures/flight/fields.png");
        Files.createDirectories(file.getParent());
        ImageIO.write(image, "png", file.toFile());
    }
}
