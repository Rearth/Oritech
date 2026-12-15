package rearth.oritech.spaceage.datagen;

import net.minecraft.advancements.criterion.StatePropertiesPredicate;
import net.minecraft.core.HolderLookup;
import net.minecraft.data.PackOutput;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.neoforged.neoforge.common.Tags;
import net.neoforged.neoforge.common.data.DataMapProvider;
import net.neoforged.neoforge.registries.datamaps.builtin.Compostable;
import net.neoforged.neoforge.registries.datamaps.builtin.NeoForgeDataMaps;
import rearth.oritech.init.BlockContent;
import rearth.oritech.init.datamap.DataMapContent;
import rearth.oritech.init.datamap.DestroyerCrop;
import rearth.oritech.spaceage.block.basic.CornCropBlock;
import rearth.oritech.spaceage.init.SpaceAgeBlocks;
import rearth.oritech.spaceage.init.SpaceAgeDataMaps;
import rearth.oritech.spaceage.init.SpaceAgeItems;
import rearth.oritech.spaceage.simulation.SpaceBalance;

import java.util.concurrent.CompletableFuture;

public final class SpaceAgeDataMapProvider extends DataMapProvider {

    public SpaceAgeDataMapProvider(PackOutput output, CompletableFuture<HolderLookup.Provider> registries) {

        super(output, registries);
    }

    @Override
    protected void gather(HolderLookup.Provider provider) {

        var crops = builder(DataMapContent.DESTROYER_CROP_HEIGHT);
        var compostables = builder(NeoForgeDataMaps.COMPOSTABLES);
        for (var corn : SpaceAgeItems.CORN) {
            var height = corn.block().get().matureHeight();
            var ripeTop = StatePropertiesPredicate.Builder.properties()
                    .hasProperty(CornCropBlock.AGE, CornCropBlock.RIPE_AGE)
                    .hasProperty(CornCropBlock.SECTION, height - 1).build();
            crops.add(corn.block().getId(), new DestroyerCrop(height, ripeTop), false);
            compostables.add(corn.seeds().getId(), new Compostable(0.3F, false), false);
            compostables.add(corn.ear().getId(), new Compostable(0.65F, false), false);
            compostables.add(corn.plantMatter().getId(), new Compostable(0.65F, false), false);
        }

        builder(SpaceAgeDataMaps.SPACE_SOLAR_GENERATORS).add(BlockContent.BIG_SOLAR_PANEL.getId(), 128.0, false);
        var glass = builder(SpaceAgeDataMaps.BEAM_APERTURE_MATERIALS);
        glass.add(Tags.Blocks.GLASS_BLOCKS_CHEAP, 1.0, false);
        glass.add(BlockContent.INDUSTRIAL_GLASS.getId(), 1.25, false);
        glass.add(SpaceAgeBlocks.CRYSTAL_GLASS.getId(), 4.0, false);
        var scorching = builder(SpaceAgeDataMaps.BEAM_SCORCHING);
        scorching.add(Blocks.GRASS_BLOCK.builtInRegistryHolder(), Blocks.DIRT.defaultBlockState(), false);
        scorching.add(Blocks.DIRT.builtInRegistryHolder(), Blocks.COARSE_DIRT.defaultBlockState(), false);
        scorching.add(Blocks.SAND.builtInRegistryHolder(), Blocks.GLASS.defaultBlockState(), false);
        scorching.add(Blocks.STONE.builtInRegistryHolder(), Blocks.BLACKSTONE.defaultBlockState(), false);
        var melting = builder(SpaceAgeDataMaps.BEAM_MELTING);
        for (var block : new Block[]{Blocks.STONE, Blocks.COBBLESTONE, Blocks.BLACKSTONE,
                Blocks.DEEPSLATE, Blocks.COBBLED_DEEPSLATE, Blocks.GRANITE, Blocks.DIORITE, Blocks.ANDESITE,
                Blocks.BASALT, Blocks.SMOOTH_BASALT, Blocks.OBSIDIAN, Blocks.NETHERRACK})
            melting.add(block.builtInRegistryHolder(), Blocks.LAVA.defaultBlockState(), false);
        for (var block : new Block[]{Blocks.WATER, Blocks.ICE, Blocks.PACKED_ICE,
                Blocks.BLUE_ICE, Blocks.SNOW, Blocks.SNOW_BLOCK})
            melting.add(block.builtInRegistryHolder(), Blocks.AIR.defaultBlockState(), false);
        melting.add(Blocks.SAND.builtInRegistryHolder(), Blocks.GLASS.defaultBlockState(), false);
        melting.add(Blocks.RED_SAND.builtInRegistryHolder(), Blocks.GLASS.defaultBlockState(), false);
        var explosives = builder(SpaceAgeDataMaps.ROCKET_EXPLOSIVES);
        explosives.add(Blocks.TNT.builtInRegistryHolder(), SpaceBalance.TNT_ENERGY_JOULES, false);
        explosives.add(BlockContent.LOW_YIELD_NUCLEAR_EXPLOSION_DEVICE.getId(), SpaceBalance.TNT_ENERGY_JOULES * 100, false);
        explosives.add(BlockContent.MANHATTAN_MODULE.getId(), SpaceBalance.TNT_ENERGY_JOULES * 1000, false);
    }
}
