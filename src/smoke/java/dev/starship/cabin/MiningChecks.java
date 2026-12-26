package dev.starship.cabin;

import dev.starship.Starship;
import dev.starship.core.geometry.Cell;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.Container;
import net.minecraft.world.entity.ExperienceOrb;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.Blocks;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.entity.player.PlayerEvent;
import net.neoforged.neoforge.event.entity.player.PlayerInteractEvent;
import net.neoforged.neoforge.event.level.BlockEvent;
import net.neoforged.neoforge.event.tick.ServerTickEvent;

/** Server thread observations. Only armed by the isolated mining scenario for its own hangar. */
@EventBusSubscriber(modid = Starship.ID)
public final class MiningChecks {
    private static CabinEntity ship;
    private static BlockPos protectedBlock;
    private static int vetoes, cancels, events, flips;
    private static boolean changing, airborne, standing;

    public static void arm(CabinEntity cabin, Cell cell) {
        if (cabin == null || cabin.plan() != CabinPlan.HANGAR || cabin.workshop() == null)
            throw new IllegalStateException("Not the mining fixture");
        ship = cabin;
        protectedBlock = ship.storage(cell);
    }

    public static void permit() {
        check(vetoes == 1, "BreakEvent did not veto exactly once " + vetoes);
        protectedBlock = null;
    }

    private static void check(boolean pass, String message) {
        if (!pass) throw new IllegalStateException("Mining server: " + message);
    }

    @SubscribeEvent public static void action(PlayerInteractEvent.LeftClickBlock event) {
        if (ship != null && event.getEntity().level() == ship.level() && ship.cellAt(event.getPos()) != null
                && event.getAction() == PlayerInteractEvent.LeftClickBlock.Action.ABORT) cancels++;
    }

    @SubscribeEvent public static void speed(PlayerEvent.BreakSpeed event) {
        var p = event.getEntity();
        if (ship == null || p.level() != ship.level() || !ship.contains(p)
                || !event.getState().is(Blocks.DIAMOND_ORE) || !p.getMainHandItem().is(Items.IRON_PICKAXE)) return;
        if (!ship.supported(p) && !p.onGround() && Math.abs(event.getNewSpeed() - 1.2) < .001) airborne = true;
        if (ship.supported(p) && p.onGround() && event.getNewSpeed() == 6) standing = true;
    }

    @SubscribeEvent public static void breaking(BlockEvent.BreakEvent event) {
        if (ship == null || event.getLevel() != ship.level() || ship.cellAt(event.getPos()) == null) return;
        events++;
        if (event.getPos().equals(protectedBlock)) {
            vetoes++;
            event.setCanceled(true);
        }
    }

    public static void changing(boolean enabled) { changing = enabled; }

    @SubscribeEvent public static void tick(ServerTickEvent.Pre event) {
        if (!changing || ship == null || ship.level().getServer() != event.getServer()) return;
        var state = (++flips % 2 == 0 ? Blocks.STONE : Blocks.SMOOTH_QUARTZ).defaultBlockState();
        check(ship.level().setBlockAndUpdate(ship.storage(new Cell(12, 2, 25)), state), "remote edit");
    }

    private static int count(ServerPlayer p, Item item) {
        int total = p.getInventory().countItem(item);
        var level = (ServerLevel) ship.level();
        for (var e : level.getAllEntities())
            if (e instanceof ItemEntity drop && e.isAlive() && drop.getItem().is(item)) {
                check(ship.nearby(drop, 2), "drop outside cabin " + drop.position());
                total += drop.getItem().getCount();
            }
        for (var pos : ship.blocks().keySet())
            if (ship.workshop().machine(pos) instanceof Container container) total += container.countItem(item);
        return total;
    }

    public static int ore(ServerPlayer p) {
        check(airborne && standing, "missing grounded or airborne sample " + airborne + "/" + standing);
        check(cancels >= 3, "missing native abandon " + cancels);
        check(flips > 15, "unrelated edits " + flips);
        int diamonds = count(p, Items.DIAMOND);
        check(diamonds == 1, "wrong diamond count " + diamonds);
        int experience = p.totalExperience;
        for (var e : p.serverLevel().getAllEntities()) {
            if (e instanceof ExperienceOrb xp && xp.isAlive()) {
                check(ship.nearby(xp, 2), "detached experience");
                experience += xp.getValue();
            }
        }
        check(experience >= 3 && experience <= 7, "unexpected ore XP " + experience);
        return experience;
    }

    public static void chest(ServerPlayer p, int halves) {
        int emeralds = count(p, Items.EMERALD), gold = count(p, Items.GOLD_INGOT);
        check(emeralds == 7 && gold == 13, "chest loot " + emeralds + " / " + gold);
        var pos = ship.storage(HangarChecks.CHEST);
        var second = ship.storage(HangarChecks.SECOND);
        check((pos.getZ() >> 4) != (second.getZ() >> 4), "not a seam");
        int actual = (ship.workshop().machine(HangarChecks.CHEST) == null ? 0 : 1)
                + (ship.workshop().machine(HangarChecks.SECOND) == null ? 0 : 1);
        check(actual == halves, "chest entities " + actual + " != " + halves);
    }

    public static String finish() {
        ship = null;
        return "BreakEvent=" + events + " protected=" + vetoes + " abort=" + cancels + " unrelatedEdits=" + flips;
    }

    private MiningChecks() {}
}
