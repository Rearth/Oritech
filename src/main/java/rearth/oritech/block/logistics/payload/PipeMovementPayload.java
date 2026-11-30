package rearth.oritech.block.logistics.payload;

import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.fluids.FluidStack;
import rearth.oritech.Oritech;

import java.util.List;

// the two stacks identify item and fluid deliveries
// energy also sends one thin-axis code per segment because its mounted profile is rectangular
public record PipeMovementPayload(List<Vec3> path, List<Byte> thinAxes, ItemStack item, FluidStack fluid, int amount, int period, long tick)
    implements CustomPacketPayload {
    public static final Type<PipeMovementPayload> TYPE = new Type<>(Oritech.id("ribbon_movement"));
    public static final int MAX_POINTS = 4096;
    public static final StreamCodec<RegistryFriendlyByteBuf, PipeMovementPayload> CODEC = StreamCodec.composite(
        Vec3.STREAM_CODEC.apply(ByteBufCodecs.list(MAX_POINTS)), PipeMovementPayload::path,
        ByteBufCodecs.BYTE.apply(ByteBufCodecs.list(MAX_POINTS - 1)), PipeMovementPayload::thinAxes,
        ItemStack.OPTIONAL_STREAM_CODEC, PipeMovementPayload::item,
        FluidStack.OPTIONAL_STREAM_CODEC, PipeMovementPayload::fluid,
        ByteBufCodecs.VAR_INT, PipeMovementPayload::amount,
        ByteBufCodecs.VAR_INT, PipeMovementPayload::period,
        ByteBufCodecs.VAR_LONG, PipeMovementPayload::tick, PipeMovementPayload::new);

    @Override
    public Type<PipeMovementPayload> type() {
        return TYPE;
    }
}
