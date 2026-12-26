package dev.starship.cabin;

import dev.starship.core.geometry.Box;
import dev.starship.space.cabin.RoofProfile;
import java.io.BufferedInputStream;
import java.io.DataInputStream;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.function.Consumer;
import java.util.zip.GZIPInputStream;

/** Immutable exterior shared by every G1 instance. Four-block pages match bake_gungnir_skin.py. */
final class HullSkin {
    private final Box bounds;
    private final int nx, ny, nz;
    private final List<List<Box>> pages;
    final RoofProfile roof;

    HullSkin(String name, Box bounds) {
        this.bounds = bounds;
        nx = (int) Math.ceil((bounds.maxX() - bounds.minX()) / 4);
        ny = (int) Math.ceil((bounds.maxY() - bounds.minY()) / 4);
        nz = (int) Math.ceil((bounds.maxZ() - bounds.minZ()) / 4);
        pages = read(name);
        roof = new RoofProfile(bounds, pages.stream().flatMap(List::stream));
    }

    private List<List<Box>> read(String name) {
        var pages = new ArrayList<List<Box>>(nx * ny * nz);
        for (int i = 0; i < nx * ny * nz; i++) pages.add(new ArrayList<>());
        try (var in = new DataInputStream(new BufferedInputStream(new GZIPInputStream(
                Objects.requireNonNull(HullSkin.class.getResourceAsStream(name + ".skin.gz")))))) {
            if (in.readInt() != 0x47315331) throw new IOException("Invalid G1 skin");
            in.skipNBytes(32); // Source mesh digest is verified by the distribution test.
            int count = in.readInt();
            if (count <= 0 || count > 100_000) throw new IOException("Invalid skin size");
            for (int i = 0; i < count; i++) {
                Box box = new Box(in.readShort() * .25, in.readShort() * .25, in.readShort() * .25,
                        in.readShort() * .25, in.readShort() * .25, in.readShort() * .25);
                if (!bounds.contains(box))
                    throw new IOException("Invalid skin box " + box);
                int page = index(x(box.minX()), y(box.minY()), z(box.minZ()));
                if (page != index(x(box.maxX() - 1e-6), y(box.maxY() - 1e-6), z(box.maxZ() - 1e-6)))
                    throw new IOException("Skin box crosses a 4-block page");
                pages.get(page).add(box);
            }
            if (in.read() != -1) throw new IOException("Trailing skin data");
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
        return pages;
    }

    private int index(int x, int y, int z) { return (x * ny + y) * nz + z; }
    private int x(double v) { return (int) Math.floor((v - bounds.minX()) / 4); }
    private int y(double v) { return (int) Math.floor((v - bounds.minY()) / 4); }
    private int z(double v) { return (int) Math.floor((v - bounds.minZ()) / 4); }

    void query(Box area, Consumer<Box> out) {
        for (int i = Math.max(0, x(area.minX())); i <= Math.min(nx - 1, x(area.maxX())); i++)
            for (int j = Math.max(0, y(area.minY())); j <= Math.min(ny - 1, y(area.maxY())); j++)
                for (int k = Math.max(0, z(area.minZ())); k <= Math.min(nz - 1, z(area.maxZ())); k++)
                    for (var part : pages.get(index(i, j, k)))
                        if (area.intersects(part)) out.accept(part);
    }
}
