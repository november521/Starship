package dev.starship;

import dev.starship.command.ShipCommands;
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
    public static final DeferredHolder<EntityType<?>, EntityType<ShipEntity>> DAYLIGHT =
            registerShip("daylight", DaylightSpec.INSTANCE);
    public static final DeferredHolder<EntityType<?>, EntityType<ShipEntity>> GUNGNIR =
            registerShip("gungnir", GungnirSpec.INSTANCE);

    private static DeferredHolder<EntityType<?>, EntityType<ShipEntity>> registerShip(String id, ShipSpec spec) {
        return TYPES.register(id, () -> EntityType.Builder.<ShipEntity>of(
                    (type, level) -> new ShipEntity(type, level, spec,
                            new CruiseDrive(1024, 128, 1_000_000, 100, 600)), MobCategory.MISC)
                    .sized(1, 1).fireImmune().clientTrackingRange(12).updateInterval(1)
                    .build(ID + ":" + id));
    }

    public Starship(IEventBus bus) {
        TYPES.register(bus);
        bus.addListener(ShipProtocol::register);
        bus.addListener(CruiseProtocol::register);
        NeoForge.EVENT_BUS.addListener(Starship::onLeave);
        NeoForge.EVENT_BUS.addListener(new ShipCommands(DAYLIGHT, GUNGNIR)::register);
    }

    private static void onLeave(EntityLeaveLevelEvent event) {
        if (!event.getLevel().isClientSide && event.getEntity() instanceof ShipEntity ship) ship.releaseCruise();
    }
}
