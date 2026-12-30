package rearth.oritech.spaceage.simulation.rocket;

import com.mojang.serialization.Codec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import net.minecraft.core.BlockPos;
import rearth.oritech.spaceage.simulation.SpaceObjects.AsteroidMaterial;
import rearth.oritech.spaceage.simulation.SpaceSimulation.SpaceObjectData;

import java.util.List;

/**
 * What clients need to draw an asteroid landing on top of its rocket.
 *
 * @param support rocket cell below the asteroid's lowest point.
 */
public record CarriedAsteroid(BlockPos support, List<AsteroidMaterial> materials) {

    public static final Codec<CarriedAsteroid> CODEC = RecordCodecBuilder.create(i -> i.group(
            BlockPos.CODEC.fieldOf("support").forGetter(CarriedAsteroid::support),
            AsteroidMaterial.CODEC.listOf().fieldOf("materials").forGetter(CarriedAsteroid::materials)
    ).apply(i, CarriedAsteroid::new));

    public CarriedAsteroid {

        materials = List.copyOf(materials);
    }

    public static CarriedAsteroid of(BlockPos support, SpaceObjectData asteroid) {

        // Strange asteroids keep what is inside a surprise and only show their shell.
        var materials = asteroid.strange() ? asteroid.materials().stream().limit(1).toList() : asteroid.materials();
        return new CarriedAsteroid(support, materials);
    }
}
