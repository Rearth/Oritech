package rearth.oritech.spaceage.client.rocket;

import com.mojang.blaze3d.vertex.PoseStack;
import net.minecraft.client.renderer.SubmitNodeCollector;
import net.minecraft.client.renderer.block.BlockModelRenderState;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.util.Mth;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.Vec3;
import rearth.oritech.spaceage.simulation.AsteroidShape;
import rearth.oritech.spaceage.simulation.SpaceObjects.AsteroidMaterial;
import rearth.oritech.spaceage.simulation.rocket.CarriedAsteroid;

import java.util.ArrayList;
import java.util.List;
import java.util.function.Function;

/**
 * Rough shell of an asteroid carried by a landing rocket, built from oversized blocks.
 *
 * @param origin shape origin in the rocket's block space.
 */
record AsteroidVisual(CarriedAsteroid source, List<Cube> cubes, int scale, Vec3 origin) {

    // Cubes along the longest side. Only the surface is drawn, a few hundred models at most.
    private static final int DETAIL = 12;

    static AsteroidVisual of(CarriedAsteroid asteroid, Function<BlockState, BlockModelRenderState> models) {

        var volume = AsteroidShape.volume(asteroid.materials());
        var surface = AsteroidShape.surface(volume, DETAIL);
        var cubes = new ArrayList<Cube>();
        for (var cube : surface.cubes())
            cubes.add(new Cube(cube, models.apply(material(asteroid.materials(), volume, cube).defaultBlockState())));
        var origin = Vec3.atLowerCornerOf(asteroid.support().above().subtract(surface.contact()));
        return new AsteroidVisual(asteroid, List.copyOf(cubes), surface.step(), origin);
    }

    private static Block material(List<AsteroidMaterial> materials, int volume, BlockPos cube) {

        var choice = (int) Math.floorMod(Mth.getSeed(cube), (long) volume);
        for (var material : materials) {
            choice -= material.amount();
            if (choice < 0) return BuiltInRegistries.BLOCK.getValue(material.block());
        }
        return BuiltInRegistries.BLOCK.getValue(materials.getLast().block());
    }

    /**
     * Farthest horizontal distance from the rocket's axis.
     */
    double radius() {

        return cubes.stream().mapToDouble(cube -> Math.max(Math.abs(origin.x + (cube.position().getX() + .5) * scale),
                Math.abs(origin.z + (cube.position().getZ() + .5) * scale)) + scale / 2d).max().orElse(0);
    }

    double top() {

        return cubes.stream().mapToDouble(cube -> origin.y + (cube.position().getY() + 1) * scale).max().orElse(0);
    }

    void submit(PoseStack stack, SubmitNodeCollector collector, int light) {

        stack.pushPose();
        stack.translate(origin.x, origin.y, origin.z);
        stack.scale(scale, scale, scale);
        for (var cube : cubes) {
            stack.pushPose();
            stack.translate(cube.position().getX(), cube.position().getY(), cube.position().getZ());
            cube.model().submitMultiLayer(stack, collector, light, OverlayTexture.NO_OVERLAY, 0);
            stack.popPose();
        }
        stack.popPose();
    }

    record Cube(BlockPos position, BlockModelRenderState model) {
    }
}
