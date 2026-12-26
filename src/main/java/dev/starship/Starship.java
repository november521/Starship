package dev.starship;

import dev.starship.command.ShipCommands;
import dev.starship.platform.FlightKey;
import net.neoforged.neoforge.registries.DeferredItem;
import dev.starship.cabin.CabinEntity;
import dev.starship.cabin.CabinColumns;
import dev.starship.cabin.CabinSeat;
import dev.starship.cabin.CabinInput;
import dev.starship.cabin.CrewReturn;
import dev.starship.cabin.DockIndex;
import dev.starship.cabin.DeckResidents;
import net.minecraft.server.level.ServerPlayer;
import net.neoforged.neoforge.event.entity.item.ItemTossEvent;
import net.neoforged.neoforge.event.tick.PlayerTickEvent;
import dev.starship.core.design.DaylightSpec;
import dev.starship.core.design.GungnirSpec;
import dev.starship.core.design.ShipSpec;
import dev.starship.cruise.CruiseDrive;
import dev.starship.network.CruiseProtocol;
import dev.starship.network.ShipProtocol;
import dev.starship.ship.ShipEntity;
import net.minecraft.core.registries.Registries;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.MobCategory;
import net.minecraft.world.item.CreativeModeTabs;
import net.minecraft.world.item.Item;
import net.neoforged.neoforge.event.BuildCreativeModeTabContentsEvent;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.fml.common.Mod;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.event.entity.EntityLeaveLevelEvent;
import net.neoforged.neoforge.registries.DeferredHolder;
import net.neoforged.neoforge.registries.DeferredRegister;

@Mod(Starship.ID)
public final class Starship {
    public static final String ID = "starship";
    private static final DeferredRegister<EntityType<?>> TYPES = DeferredRegister.create(Registries.ENTITY_TYPE, ID);
    private static final DeferredRegister.Items ITEMS = DeferredRegister.createItems(ID);
    public static final DeferredItem<FlightKey> FLIGHT_KEY =
            ITEMS.registerItem("flight_key", FlightKey::new, new Item.Properties().stacksTo(1));
    public static final DeferredHolder<EntityType<?>, EntityType<ShipEntity>> DAYLIGHT =
            registerShip("daylight", DaylightSpec.INSTANCE);
    public static final DeferredHolder<EntityType<?>, EntityType<ShipEntity>> GUNGNIR =
            registerShip("gungnir", GungnirSpec.INSTANCE);
    public static final DeferredHolder<EntityType<?>, EntityType<CabinEntity>> CABIN =
            TYPES.register("test_cabin", () -> EntityType.Builder.of(CabinEntity::new, MobCategory.MISC)
                    .sized(1, 1).fireImmune().clientTrackingRange(12).updateInterval(1).build(ID + ":test_cabin"));

    private static DeferredHolder<EntityType<?>, EntityType<ShipEntity>> registerShip(String id, ShipSpec spec) {
        return TYPES.register(id, () -> EntityType.Builder.<ShipEntity>of(
                    (type, level) -> new ShipEntity(type, level, spec,
                            new CruiseDrive(1024, 128, 1_000_000, 100, 600)), MobCategory.MISC)
                    .sized(1, 1).fireImmune().clientTrackingRange(12).updateInterval(1)
                    .build(ID + ":" + id));
    }

    public Starship(IEventBus bus) {
        TYPES.register(bus);
        ITEMS.register(bus);
        bus.addListener(Starship::creativeItems);
        bus.addListener(ShipProtocol::register);
        bus.addListener(CruiseProtocol::register);
        bus.addListener(CabinInput::register);
        NeoForge.EVENT_BUS.addListener(CabinColumns::onSpawn);
        NeoForge.EVENT_BUS.addListener(DeckResidents::ticked);
        NeoForge.EVENT_BUS.addListener(CabinSeat::onMount);
        NeoForge.EVENT_BUS.addListener(CrewReturn::login);
        NeoForge.EVENT_BUS.addListener(Starship::onToss);
        NeoForge.EVENT_BUS.addListener(Starship::onPlayerTick);
        NeoForge.EVENT_BUS.addListener(Starship::onLeave);
        NeoForge.EVENT_BUS.addListener(new ShipCommands(DAYLIGHT, GUNGNIR)::register);
    }

    private static void creativeItems(BuildCreativeModeTabContentsEvent event) {
        if (event.getTabKey() == CreativeModeTabs.TOOLS_AND_UTILITIES) event.accept(FLIGHT_KEY.get());
    }

    private static void onToss(ItemTossEvent event) {
        if (event.getPlayer() instanceof ServerPlayer p) {
            var cabin = CabinEntity.current(p);
            if (cabin != null) cabin.toss(p, event.getEntity());
        }
    }

    private static void onPlayerTick(PlayerTickEvent.Post event) {
        if (event.getEntity() instanceof ServerPlayer p) {
            if (CrewReturn.tick(p)) return;
            var cabin = CabinEntity.current(p);
            if (cabin == null) DockIndex.sample(p);
            // Player.doTick only sees terrain. Restore the deck contact for native game mode and movement.
            else if (!p.isPassenger()) CabinEntity.applyFooting(p, cabin.supported(p));
        }
    }

    private static void onLeave(EntityLeaveLevelEvent event) {
        DeckResidents.removed(event.getEntity());
        if (event.getEntity() instanceof ServerPlayer player) CrewReturn.leave(player, event.getLevel());
        if (!event.getLevel().isClientSide && event.getEntity() instanceof ShipEntity ship) ship.releaseCruise();
    }
}
