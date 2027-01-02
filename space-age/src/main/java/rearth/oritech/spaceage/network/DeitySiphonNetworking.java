package rearth.oritech.spaceage.network;

import io.netty.buffer.ByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.neoforged.neoforge.network.registration.PayloadRegistrar;
import rearth.oritech.client.ui.UpgradableOritechScreenHandler;
import rearth.oritech.spaceage.OritechSpaceAge;
import rearth.oritech.spaceage.block.deity_siphon.DeitySiphonBlockEntity;

public final class DeitySiphonNetworking {

    private DeitySiphonNetworking() {
    }

    public static void register(PayloadRegistrar registrar) {

        registrar.playToServer(ToggleMode.TYPE, ToggleMode.CODEC, (payload, context) -> {
            if (context.player().containerMenu instanceof UpgradableOritechScreenHandler menu
                    && menu.blockEntity instanceof DeitySiphonBlockEntity siphon) siphon.toggleMode();
        });
    }

    /**
     * Switches the siphon whose screen the player has open.
     */
    public record ToggleMode() implements CustomPacketPayload {

        public static final ToggleMode INSTANCE = new ToggleMode();
        public static final Type<ToggleMode> TYPE = new Type<>(OritechSpaceAge.id("siphon_mode"));
        public static final StreamCodec<ByteBuf, ToggleMode> CODEC = StreamCodec.unit(INSTANCE);

        @Override
        public Type<? extends CustomPacketPayload> type() {

            return TYPE;
        }
    }
}
