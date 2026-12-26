package rearth.oritech.block.logistics.payload;

import io.netty.buffer.ByteBuf;
import io.netty.handler.codec.DecoderException;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.fluids.FluidStack;
import rearth.oritech.Oritech;

import java.util.ArrayList;
import java.util.List;

// the two stacks identify item and fluid deliveries
// energy also sends one thin-axis code per segment because its mounted profile is rectangular
public record PipeMovementPayload(List<Vec3> path, List<Byte> thinAxes, ItemStack item, FluidStack fluid, int amount, int period, long tick)
    implements CustomPacketPayload {
    public static final Type<PipeMovementPayload> TYPE = new Type<>(Oritech.id("ribbon_movement"));
    public static final int MAX_POINTS = 4096;
    private static final int X_CHANGED = 1;
    private static final int Y_CHANGED = 2;
    private static final int Z_CHANGED = 4;
    private static final StreamCodec<ByteBuf, List<Vec3>> PATH_CODEC =
        StreamCodec.of(PipeMovementPayload::writePath, PipeMovementPayload::readPath);

    public static final StreamCodec<RegistryFriendlyByteBuf, PipeMovementPayload> CODEC = StreamCodec.composite(
        PATH_CODEC, PipeMovementPayload::path,
        ByteBufCodecs.BYTE.apply(ByteBufCodecs.list(MAX_POINTS - 1)), PipeMovementPayload::thinAxes,
        ItemStack.OPTIONAL_STREAM_CODEC, PipeMovementPayload::item,
        FluidStack.OPTIONAL_STREAM_CODEC, PipeMovementPayload::fluid,
        ByteBufCodecs.VAR_INT, PipeMovementPayload::amount,
        ByteBufCodecs.VAR_INT, PipeMovementPayload::period,
        ByteBufCodecs.VAR_LONG, PipeMovementPayload::tick, PipeMovementPayload::new);

    // The route already skips intermediate straight points. Most remaining legs change just one coordinate.
    private static void writePath(ByteBuf buffer, List<Vec3> points) {
        ByteBufCodecs.writeCount(buffer, points.size(), MAX_POINTS);
        if (points.isEmpty()) return;

        var previous = points.getFirst();
        Vec3.STREAM_CODEC.encode(buffer, previous);
        for (int i = 1; i < points.size(); i++) {
            var point = points.get(i);
            int axes = (Double.compare(point.x, previous.x) != 0 ? X_CHANGED : 0)
                | (Double.compare(point.y, previous.y) != 0 ? Y_CHANGED : 0)
                | (Double.compare(point.z, previous.z) != 0 ? Z_CHANGED : 0);
            buffer.writeByte(axes);
            if ((axes & X_CHANGED) != 0) buffer.writeDouble(point.x);
            if ((axes & Y_CHANGED) != 0) buffer.writeDouble(point.y);
            if ((axes & Z_CHANGED) != 0) buffer.writeDouble(point.z);
            previous = point;
        }
    }

    private static List<Vec3> readPath(ByteBuf buffer) {
        int count = ByteBufCodecs.readCount(buffer, MAX_POINTS);
        if (count < 0) throw new DecoderException("Negative ribbon path length");
        if (count == 0) return List.of();

        var points = new ArrayList<Vec3>(count);
        var previous = Vec3.STREAM_CODEC.decode(buffer);
        points.add(previous);
        for (int i = 1; i < count; i++) {
            int axes = buffer.readUnsignedByte();
            if (axes > (X_CHANGED | Y_CHANGED | Z_CHANGED)) throw new DecoderException("Invalid ribbon path axes");
            previous = new Vec3(
                (axes & X_CHANGED) != 0 ? buffer.readDouble() : previous.x,
                (axes & Y_CHANGED) != 0 ? buffer.readDouble() : previous.y,
                (axes & Z_CHANGED) != 0 ? buffer.readDouble() : previous.z);
            points.add(previous);
        }
        return points;
    }

    @Override
    public Type<PipeMovementPayload> type() {
        return TYPE;
    }
}
