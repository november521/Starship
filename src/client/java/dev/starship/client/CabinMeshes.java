package dev.starship.client;

import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.BufferBuilder;
import com.mojang.blaze3d.vertex.ByteBufferBuilder;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexBuffer;
import dev.starship.Starship;
import dev.starship.cabin.CabinEntity;
import dev.starship.cabin.CabinSurface;
import dev.starship.core.geometry.Cell;
import dev.starship.space.cabin.LocalLight;
import java.util.HashMap;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.BiConsumer;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.LightTexture;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.Sheets;
import net.minecraft.client.renderer.block.BlockRenderDispatcher;
import net.minecraft.client.renderer.block.model.BakedQuad;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.client.resources.model.SimpleBakedModel;
import net.minecraft.core.Direction;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.block.RenderShape;
import net.minecraft.world.level.block.state.BlockState;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.ModelEvent;
import net.neoforged.neoforge.client.model.data.ModelData;

/** Local-space solid meshes. Turning or translating a ship never rebuilds its vertices. */
@EventBusSubscriber(modid = Starship.ID, value = Dist.CLIENT)
final class CabinMeshes implements AutoCloseable {
    private static final Map<CabinEntity, CabinMeshes> LIVE = new IdentityHashMap<>();
    private static final Direction[] SIDES = Direction.values();
    private static final boolean PATCHES = !Boolean.getBoolean("starship.disableCabinPatches");
    private static final int MINIMUM = 64;
    private final CabinSurface source;
    private final Part[] parts;
    private final MeshDraw renderer = new MeshDraw();

    private CabinMeshes(CabinSurface source) {
        this.source = source;
        parts = new Part[source.count()];
        for (int i = 0; i < parts.length; i++) parts[i] = new Part();
    }

    @SubscribeEvent public static void reload(ModelEvent.BakingCompleted event) {
        if (!RenderSystem.isOnRenderThread()) RenderSystem.recordRenderCall(CabinMeshes::clear);
        else clear();
    }

    private static void clear() {
        for (var meshes : LIVE.values()) meshes.close();
        LIVE.clear();
        CabinShell.releaseModels();
    }

    static void release(CabinEntity ship) {
        if (!RenderSystem.isOnRenderThread()) {
            RenderSystem.recordRenderCall(() -> release(ship));
            return;
        }
        var old = LIVE.remove(ship);
        if (old != null) old.close();
    }

    static void render(CabinEntity ship, BlockRenderDispatcher blocks, PoseStack stack,
                       BiConsumer<Cell, BlockState> draw) {
        var surface = ship.surface();
        if (!MeshDraw.ENABLED || surface == null || ship.blocks().size() < MINIMUM) {
            if (LIVE.containsKey(ship)) release(ship);
            ship.blocks().forEach(draw);
            return;
        }
        var cache = LIVE.get(ship);
        if (cache == null || cache.source != surface) {
            release(ship);
            cache = new CabinMeshes(surface);
            LIVE.put(ship, cache);
        }
        cache.render(ship, blocks, stack);
        for (var part : cache.parts) part.fallback.forEach(draw);
        surface.dynamic().forEach(draw);
    }

    private void render(CabinEntity ship, BlockRenderDispatcher blocks, PoseStack stack) {
        boolean visible = false;
        for (int i = 0; i < parts.length; i++) {
            var page = source.page(i);
            var part = parts[i];
            if (part.revision != page.revision()) part.update(page, ship, blocks);
            visible |= part.vertices != null;
        }
        if (!visible) return;
        renderer.draw(Sheets.solidBlockSheet(), stack, this::drawPages);
    }

    private void drawPages() {
        for (var part : parts) {
            if (part.vertices == null) continue;
            part.vertices.bind();
            part.vertices.draw();
            if (MeshStats.ENABLED) MeshStats.blockDraws++;
        }
    }

    @Override public void close() { for (var part : parts) part.close(); }

    private static final class Part implements AutoCloseable {
        private final Map<Cell, BlockState> fallback = new HashMap<>();
        private VertexBuffer vertices;
        private int revision = -1;

        private QuadRanges ranges;

        void update(CabinSurface.Page page, CabinEntity ship, BlockRenderDispatcher blocks) {
            int version = page.revision();
            if (!PATCHES || page.replacements() == 0 || ranges == null || !patch(page, ship, blocks)) {
                rebuild(page, ship, blocks);
            }
            revision = version;
            page.uploaded(version);
        }

        private boolean patch(CabinSurface.Page page, CabinEntity ship, BlockRenderDispatcher blocks) {
            try (var storage = new ByteBufferBuilder(4096)) {
                var patch = new MeshPatch(page.replacements());
                var builder = MeshDraw.builder(storage);
                var bake = new Bake(ship.surface().lighting(), ship.surface().ambient(), blocks, builder);
                int cells = 0;
                for (int i = page.nextEdit(0); i >= 0; i = page.nextEdit(i + 1)) {
                    var cell = page.cell(i);
                    var state = ship.blocks().get(cell);
                    if (state == null || fallback.containsKey(cell)) return false;
                    int before = bake.quads;
                    if (!bake.add(cell, state)) return false;
                    int size = bake.quads - before;
                    int first = ranges.match(i, size);
                    if (first < 0) return false;
                    patch.add(first, size);
                    cells++;
                }
                try (var data = builder.build()) {
                    if (cells == 0 || !patch.apply(vertices, data)) return false;
                }
                if (MeshStats.ENABLED) {
                    MeshStats.patches++;
                    MeshStats.cells += cells;
                }
                return true;
            }
        }

        private void rebuild(CabinSurface.Page page, CabinEntity ship, BlockRenderDispatcher blocks) {
            close();
            if (MeshStats.ENABLED) MeshStats.rebuilds++;
            if (page.empty()) return;
            try (var storage = new ByteBufferBuilder(64 * 1024)) {
                var builder = MeshDraw.builder(storage);
                var bake = new Bake(ship.surface().lighting(), ship.surface().ambient(), blocks, builder);
                var index = PATCHES ? new QuadRanges() : null;
                page.visit(cell -> {
                    var state = ship.blocks().get(cell);
                    if (!bake.add(cell, state)) fallback.put(cell, state);
                    else if (index != null) index.append(page.slot(cell), bake.quads);
                    if (MeshStats.ENABLED) MeshStats.visits++;
                });
                var data = builder.build();
                if (data == null) return;
                if (index != null && data.drawState().vertexCount() == index.total() * 4
                        && data.indexBuffer() == null) ranges = index;
                vertices = MeshDraw.upload(data);
            }
        }

        @Override public void close() {
            if (vertices != null) vertices.close();
            vertices = null;
            ranges = null;
            fallback.clear();
        }
    }

    private static final class Bake {
        private final LocalLight field;
        private final int ambient;
        private final BlockRenderDispatcher blocks;
        private final BufferBuilder output;
        private int quads;
        private final float[] shade = new float[4];
        private final int[] lights = new int[4];
        private final RandomSource random = RandomSource.create(42);
        private final PoseStack poses = new PoseStack();
        private final Map<BlockState, Boolean> cacheable = new IdentityHashMap<>();

        Bake(LocalLight field, int ambient, BlockRenderDispatcher blocks, BufferBuilder output) {
            this.field = field;
            this.ambient = ambient;
            this.blocks = blocks;
            this.output = output;
        }

        private boolean simple(BlockState state) {
            if (state.getRenderShape() != RenderShape.MODEL || state.getBlock().hasDynamicShape()) return false;
            var model = blocks.getBlockModel(state);
            if (!(model instanceof SimpleBakedModel)) return false;
            random.setSeed(42);
            var types = model.getRenderTypes(state, random, ModelData.EMPTY);
            return types.contains(RenderType.solid()) && types.asList().size() == 1;
        }

        private boolean occludes(Cell cell, Direction side) {
            return field.opaque(cell.x() + side.getStepX(), cell.y() + side.getStepY(), cell.z() + side.getStepZ());
        }

        boolean add(Cell cell, BlockState state) {
            if (!cacheable.computeIfAbsent(state, this::simple)) return false;
            var model = blocks.getBlockModel(state);
            poses.pushPose();
            poses.translate(cell.x() - .5, cell.y(), cell.z());
            for (var side : SIDES) {
                if (occludes(cell, side)) continue;
                random.setSeed(42);
                emit(cell, state, model.getQuads(state, side, random, ModelData.EMPTY, RenderType.solid()));
            }
            random.setSeed(42);
            emit(cell, state, model.getQuads(state, null, random, ModelData.EMPTY, RenderType.solid()));
            poses.popPose();
            return true;
        }

        private void emit(Cell cell, BlockState state, List<BakedQuad> quads) {
            this.quads += quads.size();
            for (var quad : quads) {
                int rgb = quad.isTinted() ? Minecraft.getInstance().getBlockColors()
                        .getColor(state, null, null, quad.getTintIndex()) : -1;
                illuminate(cell, quad);
                output.putBulkData(poses.last(), quad, shade, (rgb >> 16 & 255) / 255f, (rgb >> 8 & 255) / 255f,
                        (rgb & 255) / 255f, 1, lights, OverlayTexture.NO_OVERLAY, true);
            }
        }

        // The pressure hull is opaque. A small emergency light floor keeps the deck navigable.
        private void illuminate(Cell cell, BakedQuad quad) {
            var side = quad.getDirection();
            int x = cell.x() + side.getStepX(), y = cell.y() + side.getStepY(), z = cell.z() + side.getStepZ();
            int base = field.get(x, y, z);
            int self = field.get(cell.x(), cell.y(), cell.z());
            int[] data = quad.getVertices();
            for (int i = 0; i < 4; i++) {
                int start = i * (data.length / 4);
                int dx = Float.intBitsToFloat(data[start]) >= .5f ? 1 : -1;
                int dy = Float.intBitsToFloat(data[start + 1]) >= .5f ? 1 : -1;
                int dz = Float.intBitsToFloat(data[start + 2]) >= .5f ? 1 : -1;
                // Two tangents in the plane of the face and their common corner.
                int ax = side.getStepX() == 0 ? dx : 0, ay = ax == 0 ? dy : 0;
                int bz = side.getStepZ() == 0 ? dz : 0, by = bz == 0 ? dy : 0;
                boolean a = field.opaque(x + ax, y + ay, z);
                boolean b = field.opaque(x, y + by, z + bz);
                boolean corner = field.opaque(x + ax, y + ay + by, z + bz);
                int shadow = a && b ? 3 : (a ? 1 : 0) + (b ? 1 : 0) + (corner ? 1 : 0);
                int sum = base + (a ? base : field.get(x + ax, y + ay, z))
                        + (b ? base : field.get(x, y + by, z + bz))
                        + (corner || a && b ? base : field.get(x + ax, y + ay + by, z + bz));
                shade[i] = self == 15 || !quad.isShade() ? 1 : 1 - shadow * .14f;
                lights[i] = LightTexture.pack(Math.max(ambient, Math.max(self, (sum + 2) / 4)), 0);
            }
        }
    }
}
