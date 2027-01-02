package rearth.oritech.spaceage.network;

import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.network.PacketDistributor;
import net.neoforged.neoforge.network.registration.PayloadRegistrar;
import rearth.oritech.api.networking.NetworkManager;
import rearth.oritech.spaceage.OritechSpaceAge;
import rearth.oritech.spaceage.client.AstralShieldRenderer;

public final class AstralShieldNetworking {

    private AstralShieldNetworking() {
    }

    public static void register(PayloadRegistrar registrar) {

        registrar.playToClient(Pulse.TYPE, NetworkManager.getAutoCodec(Pulse.class), (payload, context) ->
                context.enqueueWork(() -> AstralShieldRenderer.receive(payload)));
    }

    public static void show(Entity wearer, Vec3 direction) {

        PacketDistributor.sendToPlayersTrackingEntityAndSelf(wearer, new Pulse(wearer.getId(), direction));
    }

    /**
     * Lights up the shield around a direction, or the whole bubble when the direction is zero.
     */
    public record Pulse(int wearer, Vec3 direction) implements CustomPacketPayload {

        public static final Type<Pulse> TYPE = new Type<>(OritechSpaceAge.id("astral_shield"));

        @Override
        public Type<? extends CustomPacketPayload> type() {

            return TYPE;
        }
    }
}
