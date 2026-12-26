package dev.starship.cabin.mixin;

import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import dev.starship.cabin.CabinEntity;
import dev.starship.cabin.ShipDescent;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.network.ServerGamePacketListenerImpl;
import org.objectweb.asm.Opcodes;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;

/** Vanilla caches the result of a terrain-only check between movement packets. A passenger
 * can land on the moving deck without sending another world-space position for many ticks.
 * Check server-side footing aboard and measured free fall after leaving the deck. */
@Mixin(ServerGamePacketListenerImpl.class)
abstract class DeckSupport {
    @Shadow public ServerPlayer player;

    @ModifyExpressionValue(method = "tick", at = @At(value = "FIELD", opcode = Opcodes.GETFIELD,
            target = "Lnet/minecraft/server/network/ServerGamePacketListenerImpl;clientIsFloating:Z"))
    private boolean starship$deckUnderfoot(boolean floating) {
        if (!floating) return false;
        var ship = CabinEntity.current(player);
        if (ship == null) return !ShipDescent.descending(player);
        if (!ship.plan().starship() || !ship.supported(player)) return true;
        var at = ship.pose().world(ship.feet(player));
        return player.distanceToSqr(at.x(), at.y(), at.z()) > .01;
    }
}
