package rearth.oritech.client.other;

import com.mojang.blaze3d.vertex.DefaultVertexFormat;
import com.mojang.blaze3d.vertex.VertexFormatElement;
import net.minecraft.client.renderer.block.model.BakedQuad;
import net.minecraft.client.resources.model.ModelResourceLocation;
import net.minecraft.core.Direction;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.Mth;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import rearth.oritech.Oritech;
import rearth.oritech.block.blocks.pipes.FramedPipe;
import rearth.oritech.init.BlockContent;

import java.util.function.Consumer;

public final class PipeFacadeQuads {
    public static final ResourceLocation FRAME = Oritech.id("block/framed_pipe");
    private static final int STRIDE = DefaultVertexFormat.BLOCK.getVertexSize() / Integer.BYTES;
    private static final int POSITION = DefaultVertexFormat.BLOCK.getOffset(VertexFormatElement.POSITION) / Integer.BYTES;
    private static final int UV0 = DefaultVertexFormat.BLOCK.getOffset(VertexFormatElement.UV0) / Integer.BYTES;

    private PipeFacadeQuads() {}

    public static boolean isFramedModel(ModelResourceLocation id) {
        return id.id().getNamespace().equals(Oritech.MOD_ID) && !id.variant().equals("inventory")
          && BuiltInRegistries.BLOCK.get(id.id()) instanceof FramedPipe;
    }

    public static Block[] framedBlocks() {
        return BuiltInRegistries.BLOCK.stream().filter(FramedPipe.class::isInstance).toArray(Block[]::new);
    }

    // Only clip exterior faces with a connected arm. The original model's vertices
    // are shared between chunks, so always write clipped vertices to a fresh array.
    public static void emit(BlockState state, BakedQuad quad, Consumer<int[]> output) {
        var face = quad.getDirection();
        if (!FramedPipe.connected(state, face)) {
            output.accept(quad.getVertices());
            return;
        }

        var axis = face.getAxis();
        var boundary = face.getAxisDirection() == Direction.AxisDirection.POSITIVE ? 1 : 0;
        for (int vertex = 0; vertex < 4; vertex++) {
            var position = position(quad.getVertices(), vertex);
            if (Math.abs(axis.choose(position.x, position.y, position.z) - boundary) > 1e-5) {
                output.accept(quad.getVertices());
                return;
            }
        }

        // Match the width of Oritech's pipe arms at the block boundary.
        var radius = switch (state.getBlock()) {
            case Block block when block == BlockContent.FRAMED_SUPERCONDUCTOR
                    || block == BlockContent.FRAMED_SUPERCONDUCTOR_CONNECTION -> 5;
            case Block block when block == BlockContent.FRAMED_FLUID_PIPE
                    || block == BlockContent.FRAMED_FLUID_PIPE_CONNECTION -> 3;
            default -> 2;
        };
        var min = (8 - radius) / 16.0;
        var max = (8 + radius) / 16.0;
        addStrip(output, quad, axis, 0, 0, min, 1);
        addStrip(output, quad, axis, max, 0, 1, 1);
        addStrip(output, quad, axis, min, 0, max, min);
        addStrip(output, quad, axis, min, max, max, 1);
    }

    private static void addStrip(Consumer<int[]> output, BakedQuad quad, Direction.Axis axis,
                                 double minU, double minV, double maxU, double maxV) {
        var bounds = switch (axis) {
            case X -> new AABB(0, minU, minV, 1, maxU, maxV);
            case Y -> new AABB(minU, 0, minV, maxU, 1, maxV);
            case Z -> new AABB(minU, minV, 0, maxU, maxV, 1);
        };
        var source = quad.getVertices();
        var vertices = source.clone();
        var origin = position(source, 0);
        var edge1 = position(source, 1).subtract(origin);
        var edge3 = position(source, 3).subtract(origin);
        var normal = edge1.cross(edge3);
        var areaSquared = normal.lengthSqr();
        if (areaSquared == 0) {
            return;
        }

        // Project each clipped corner onto the original face so rotated textures keep their scale.
        for (int i = 0; i < 4; i++) {
            var point = position(source, i);
            var clipped = new Vec3(Mth.clamp(point.x, bounds.minX, bounds.maxX),
                    Mth.clamp(point.y, bounds.minY, bounds.maxY), Mth.clamp(point.z, bounds.minZ, bounds.maxZ));
            var offset = i * STRIDE;
            vertices[offset + POSITION] = Float.floatToRawIntBits((float) clipped.x);
            vertices[offset + POSITION + 1] = Float.floatToRawIntBits((float) clipped.y);
            vertices[offset + POSITION + 2] = Float.floatToRawIntBits((float) clipped.z);
            var delta = clipped.subtract(origin);
            var a = delta.cross(edge3).dot(normal) / areaSquared;
            var b = edge1.cross(delta).dot(normal) / areaSquared;
            for (int uv = UV0; uv <= UV0 + 1; uv++) {
                var start = Float.intBitsToFloat(source[uv]);
                var value = start + a * (Float.intBitsToFloat(source[STRIDE + uv]) - start)
                        + b * (Float.intBitsToFloat(source[3 * STRIDE + uv]) - start);
                vertices[offset + uv] = Float.floatToRawIntBits((float) value);
            }
        }
        var first = position(vertices, 0);
        if (position(vertices, 1).subtract(first).cross(position(vertices, 3).subtract(first)).lengthSqr() > 0) {
            output.accept(vertices);
        }
    }

    private static Vec3 position(int[] vertices, int index) {
        var offset = index * STRIDE + POSITION;
        return new Vec3(Float.intBitsToFloat(vertices[offset]), Float.intBitsToFloat(vertices[offset + 1]),
                Float.intBitsToFloat(vertices[offset + 2]));
    }
}
