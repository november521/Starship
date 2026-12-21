package dev.starship.smoke;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import net.minecraft.commands.arguments.blocks.BlockStateParser;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.Registries;
import net.minecraft.nbt.NbtAccounter;
import net.minecraft.nbt.NbtIo;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockState;

/** Optional local model check inside the disposable test world. Never bundled with the mod. */
final class SchematicSmoke {
    private static final Path MODELS = Path.of("../../Gungnir");

    static boolean available() {
        return Files.isRegularFile(MODELS.resolve("Gungnir-120.schem"))
                && Files.isRegularFile(MODELS.resolve("Gungnir-480.schem"));
    }

    static void check(ServerLevel level, int length, BlockPos centre) {
        try {
            var root = NbtIo.readCompressed(MODELS.resolve("Gungnir-" + length + ".schem"),
                    NbtAccounter.create(16L << 20));
            int width = root.getShort("Width");
            int height = root.getShort("Height");
            var palette = root.getCompound("Palette");
            var bytes = root.getByteArray("BlockData");
            if (root.getInt("Version") != 2 || root.getInt("DataVersion") != 3955
                    || width != length / 4 || height != width || length != root.getShort("Length")
                    || bytes.length != width * height * length || root.getInt("PaletteMax") != 22) {
                throw new IOException("Unexpected schematic dimensions or palette");
            }
            var lookup = level.holderLookup(Registries.BLOCK);
            var states = new BlockState[22];
            for (String name : palette.getAllKeys()) {
                states[palette.getInt(name)] = BlockStateParser.parseForBlock(lookup, name, false).blockState();
            }
            int blocks = 0;
            for (int i = 0; i < bytes.length; i++) {
                var state = states[Byte.toUnsignedInt(bytes[i])];
                if (state.isAir()) continue;
                blocks++;
                if (centre == null) continue;
                int x = i % width, z = i / width % length, y = i / width / length;
                var pos = centre.offset(length / 2 - z - 1, y - 14, x - width / 2);
                level.setBlock(pos, state, Block.UPDATE_CLIENTS | Block.UPDATE_KNOWN_SHAPE);
            }
            if (blocks != (length == 120 ? 22175 : 1205936)) throw new IOException("Unexpected block count");
            System.out.println("SCHEMATIC " + length + " PASS " + blocks + " blocks, placed=" + (centre != null));
        } catch (Exception e) {
            throw new IllegalStateException("Schematic check failed", e);
        }
    }

    private SchematicSmoke() {}
}
