package rearth.oritech.init.datamap;

import com.mojang.serialization.Codec;
import net.minecraft.core.registries.Registries;
import net.minecraft.world.level.block.Block;
import net.neoforged.neoforge.registries.datamaps.DataMapType;
import net.neoforged.neoforge.registries.datamaps.RegisterDataMapTypesEvent;
import rearth.oritech.Oritech;

public class DataMapContent {

    // Total m/s per pass, also used to scale the motor's RF cost and buffer.
    private static final Codec<Integer> MOTOR_SPEED = Codec.intRange(2, Integer.MAX_VALUE);
    public static final DataMapType<Block, Integer> ACCELERATOR_MODERATOR = DataMapType.builder(
            Oritech.id("accelerator_moderator"), Registries.BLOCK, MOTOR_SPEED).synced(MOTOR_SPEED, false).build();

    // attaches a quality multiplier to blocks that the unstable container can capture
    // data files are located at <namespace>/data_maps/block/schrodingers_safe_source.json
    public static final DataMapType<Block, SchrodingersSafeSource> SCHRODINGERS_SAFE_SOURCE = DataMapType.builder(
            Oritech.id("schrodingers_safe_source"),
            Registries.BLOCK,
            SchrodingersSafeSource.CODEC
    ).synced(SchrodingersSafeSource.CODEC, false).build();

    public static final DataMapType<Block, DestroyerCrop> DESTROYER_CROP_HEIGHT = DataMapType.builder(
            Oritech.id("destroyer_crop_height"), Registries.BLOCK, DestroyerCrop.CODEC).build();

    public static void registerDataMapTypes(RegisterDataMapTypesEvent event) {
        event.register(ACCELERATOR_MODERATOR);
        event.register(SCHRODINGERS_SAFE_SOURCE);
        event.register(DESTROYER_CROP_HEIGHT);
    }
}


