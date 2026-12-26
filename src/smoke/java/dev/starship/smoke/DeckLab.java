package dev.starship.smoke;

import dev.starship.Starship;
import dev.starship.cabin.CabinEntity;
import dev.starship.cabin.CabinPlan;
import dev.starship.client.CabinClient;
import dev.starship.core.geometry.Cell;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.UUID;
import net.minecraft.client.Minecraft;
import net.minecraft.core.Direction;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.Container;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.ChestBlock;
import net.minecraft.world.level.block.HopperBlock;
import net.minecraft.world.level.block.LadderBlock;
import net.minecraft.world.level.block.StandingSignBlock;
import net.minecraft.world.level.block.entity.SignBlockEntity;
import net.minecraft.world.level.block.entity.SignText;
import net.minecraft.world.level.block.state.BlockState;

/** Build a disposable single-player demonstration. The world uses ordinary blocks and the shipping mod only. */
final class DeckLab {
    private static DeckLab lab;
    private final CabinEntity ship;
    private final ServerLevel level;
    private final UUID captain;
    private int total;

    private static void check(boolean ok, String why) {
        if (!ok) throw new IllegalStateException("Practice deck " + why);
    }

    private void put(int x, int y, int z, Block block) { put(x, y, z, block.defaultBlockState()); }

    private void put(int x, int y, int z, BlockState state) {
        var cell = new Cell(x, y, z);
        var pos = ship.storage(cell);
        if (level.getBlockState(pos) != state)
            check(level.setBlock(pos, state, Block.UPDATE_CLIENTS | Block.UPDATE_KNOWN_SHAPE), "set " + cell);
    }

    private Container bin(int x, int y, int z) {
        return (Container) level.getBlockEntity(ship.storage(new Cell(x, y, z)));
    }

    private void sign(int x, int z, String... lines) {
        put(x, 1, z, Blocks.BIRCH_SIGN.defaultBlockState().setValue(StandingSignBlock.ROTATION, z > 0 ? 8 : 0));
        var pos = ship.storage(new Cell(x, 1, z));
        var sign = (SignBlockEntity) level.getBlockEntity(pos);
        var words = new SignText();
        for (int i = 0; i < lines.length; i++) words = words.setMessage(i, Component.literal(lines[i]));
        sign.setText(words, true);
        sign.setText(words, false);
        sign.setWaxed(true);
        sign.setChanged();
        level.sendBlockUpdated(pos, level.getBlockState(pos), level.getBlockState(pos), Block.UPDATE_CLIENTS);
    }

    private static Block surface(int x, int z) {
        int a = Math.abs(x);
        if (z >= 21 && z <= 25 && x >= 7 && x <= 11) return Blocks.SLIME_BLOCK;
        if (z >= 1 && z <= 18 && a > 2 && a <= 11 && a != 7) {
            if (x > 7) return Blocks.BLUE_ICE;
            if (x > 0) return z < 9 ? Blocks.PACKED_ICE : Blocks.SMOOTH_STONE;
            return x < -7 ? Blocks.HONEY_BLOCK : Blocks.SOUL_SAND;
        }
        if (a == 2 || a == 12 || a == 7 && z >= 0 && z <= 18)
            return Math.floorMod(z, 5) == 0 ? Blocks.SEA_LANTERN : Blocks.CYAN_TERRACOTTA;
        if (a < 2) return Blocks.SMOOTH_STONE;
        return a > 13 || z < -29 || z > 29 ? Blocks.POLISHED_DEEPSLATE : Blocks.SMOOTH_QUARTZ;
    }

    private DeckLab(ServerPlayer pilot) {
        level = pilot.serverLevel();
        captain = pilot.getUUID();
        ship = Starship.CABIN.get().create(level);
        ship.moveTo(.5, -40, .5, 0, 0);
        check(ship.prepare(false, CabinPlan.HANGAR) && level.addFreshEntity(ship)
                && ship.board(pilot) && ship.control(pilot, "course"), "spawn");
        ship.leave(pilot, false);
        for (var at : List.copyOf(ship.blocks().keySet())) put(at.x(), at.y(), at.z(), Blocks.AIR);
        for (int x = -15; x <= 15; x++) for (int z = -32; z < 32; z++) put(x, 0, z, surface(x, z));
        for (int z : new int[]{-28, -18, -5, 0, 19, 29}) {
            for (int x = -13; x <= 13; x++)
                put(x, 7, z, Math.abs(x) < 2 || Math.abs(x) == 10 ? Blocks.SEA_LANTERN : Blocks.SMOOTH_QUARTZ);
            for (int side : new int[]{-1, 1}) {
                for (int y = 1; y <= 6; y++) put(13 * side, y, z,
                        y == 4 ? Blocks.SEA_LANTERN : y == 1 ? Blocks.CYAN_TERRACOTTA : Blocks.QUARTZ_PILLAR);
                put(12 * side, 6, z, Blocks.SMOOTH_QUARTZ);
            }
        }
        for (int x = -2; x <= 2; x++) {
            for (int y = 1; y <= 5; y++) put(x, y, 25, Math.abs(x) == 1 ? Blocks.CYAN_TERRACOTTA
                    : y == 4 ? Blocks.SEA_LANTERN : Blocks.SMOOTH_QUARTZ);
            for (int z = 26; z <= 28; z++) put(x, 5, z, Blocks.SMOOTH_QUARTZ);
        }
        for (int y = 1; y <= 5; y++) put(0, y, 24,
                Blocks.LADDER.defaultBlockState().setValue(LadderBlock.FACING, Direction.NORTH));
        sign(7, 1, "01", "← 蓝冰", "浮冰转石面 →", "松开 W 滑行");
        sign(-7, 1, "02", "← 灵魂沙", "蜂蜜块 →", "边走边跳");
        sign(4, 21, "03", "← 黏液块", "攀爬梯 →", "潜行试试");

        for (int x = 4; x <= 8; x++) for (int y = 1; y <= 3; y++)
            put(x, y, -15, (x + y) % 3 == 0 ? Blocks.DIAMOND_ORE : Blocks.STONE);
        sign(6, -11, "04", "铁镐挖矿", "生存模式", "观察掉落物");
        put(-6, 1, -14, Blocks.CHEST.defaultBlockState().setValue(ChestBlock.FACING, Direction.SOUTH));
        put(-6, 1, -15, Blocks.HOPPER.defaultBlockState().setValue(HopperBlock.FACING, Direction.SOUTH));
        put(-6, 2, -15, Blocks.FURNACE.defaultBlockState()
                .setValue(net.minecraft.world.level.block.AbstractFurnaceBlock.FACING, Direction.SOUTH));
        put(-6, 3, -15, Blocks.HOPPER);
        put(-7, 2, -15, Blocks.HOPPER.defaultBlockState().setValue(HopperBlock.FACING, Direction.EAST));
        bin(-7, 2, -15).setItem(0, new ItemStack(Items.COAL, 4));
        sign(-6, -11, "05", "粗铜放顶漏斗", "侧面已有煤", "箱中取铜锭");
        put(0, 1, -8, Blocks.CHEST.defaultBlockState().setValue(ChestBlock.FACING, Direction.SOUTH));
        var chest = bin(0, 1, -8);
        chest.setItem(10, new ItemStack(Items.IRON_PICKAXE));
        chest.setItem(12, new ItemStack(Items.RAW_COPPER, 24));
        chest.setItem(14, new ItemStack(Items.STONE, 32));
        chest.setItem(16, new ItemStack(Items.TORCH, 12));
        sign(2, -8, "物资箱", "铁镐与粗铜", "石头与火把");
        for (int x = -2; x <= 2; x++) {
            put(x, 0, -24, Blocks.REDSTONE_LAMP);
            put(x, 1, -24, Blocks.STONE_PRESSURE_PLATE);
        }
    }

    static void step(Minecraft mc, int t) throws IOException {
        var server = mc.getSingleplayerServer();
        var uid = mc.player.getUUID();
        if (t == 15) mc.player.connection.sendCommand("tp @s 0.5 -60 0.5 0 0");
        if (t == 85) lab = server.submit(() -> new DeckLab(server.getPlayerList().getPlayer(uid))).join();
        if (t == 92) server.submit(() -> {
            check(lab.ship.board(server.getPlayerList().getPlayer(lab.captain)), "boarding");
            lab.total = lab.ship.blocks().size();
        }).join();
        if (t == 130 || t == 159 || t == 193) {
            var ship = CabinClient.active();
            check(ship != null && ship.isPilot(mc.player) && ship.supported(mc.player)
                    && ship.blocks().size() == lab.total && lab.total > 2100, "pilot or blocks");
            mc.player.setYRot(t == 159 ? 180 : 0);
            mc.player.setXRot(13);
        }
        if (t == 150) ClientSmoke.shot(mc, "deck-front");
        if (t == 182) ClientSmoke.shot(mc, "deck-workshop");
        if (t == 220) {
            server.submit(() -> {
                check(lab.bin(0, 1, -8).countItem(Items.IRON_PICKAXE) == 1
                        && lab.bin(0, 1, -8).countItem(Items.RAW_COPPER) == 24, "supplies");
                check(lab.bin(-7, 2, -15).countItem(Items.COAL) + lab.bin(-6, 2, -15).countItem(Items.COAL) == 4,
                        "fuel");
            }).join();
            Files.writeString(Path.of("deck-world.txt"), server.getWorldData().getLevelName());
            Files.writeString(Path.of("result.txt"), "PASS single-player deck lab, " + lab.total + " cells, "
                    + "ice, seam, soul sand, honey, slime, ladder, ore, furnace, 24 raw copper, 4 coal");
            mc.stop();
        }
    }

}
