package rearth.oritech.datagen;

import net.minecraft.advancements.criterion.StatePropertiesPredicate;
import net.minecraft.core.HolderLookup;
import net.minecraft.data.PackOutput;
import net.minecraft.world.level.block.Blocks;
import net.neoforged.neoforge.common.data.DataMapProvider;
import net.neoforged.neoforge.registries.DeferredBlock;
import net.neoforged.neoforge.registries.DeferredItem;
import net.neoforged.neoforge.registries.datamaps.builtin.Compostable;
import net.neoforged.neoforge.registries.datamaps.builtin.NeoForgeDataMaps;
import rearth.oritech.block.blocks.interaction.CornCropBlock;
import rearth.oritech.init.BlockContent;
import rearth.oritech.init.ItemContent;
import rearth.oritech.init.datamap.DataMapContent;
import rearth.oritech.init.datamap.DestroyerCrop;
import rearth.oritech.util.RegistryReflectionUtil;

import java.util.Optional;
import java.util.concurrent.CompletableFuture;

public class OritechDataMapProvider extends DataMapProvider {

    public OritechDataMapProvider(PackOutput packOutput, CompletableFuture<HolderLookup.Provider> lookupProvider) {
        super(packOutput, lookupProvider);
    }

    @Override
    protected void gather(HolderLookup.Provider provider) {
        var moderators = builder(DataMapContent.ACCELERATOR_MODERATOR);
        moderators.add(Blocks.COPPER_BLOCK.builtInRegistryHolder(), 2, false);
        moderators.add(Blocks.WAXED_COPPER_BLOCK.builtInRegistryHolder(), 2, false);
        moderators.add(Blocks.IRON_BLOCK.builtInRegistryHolder(), 3, false);
        moderators.add(BlockContent.NICKEL.getId(), 4, false);
        moderators.add(Blocks.GOLD_BLOCK.builtInRegistryHolder(), 5, false);
        moderators.add(BlockContent.STEEL.getId(), 8, false);
        moderators.add(BlockContent.ELECTRUM.getId(), 10, false);
        moderators.add(BlockContent.PLATINUM.getId(), 15, false);
        moderators.add(BlockContent.BIOSTEEL.getId(), 20, false);
        moderators.add(Blocks.NETHERITE_BLOCK.builtInRegistryHolder(), 40, false);
        moderators.add(BlockContent.ADAMANT.getId(), 50, false);
        moderators.add(BlockContent.DURATIUM.getId(), 250, false);

        var crops = builder(DataMapContent.DESTROYER_CROP_HEIGHT);
        crops.add(Blocks.BAMBOO.builtInRegistryHolder(), new DestroyerCrop(2, Optional.empty()), false);
        crops.add(Blocks.CACTUS.builtInRegistryHolder(), new DestroyerCrop(3, Optional.empty()), false);
        crops.add(Blocks.SUGAR_CANE.builtInRegistryHolder(), new DestroyerCrop(3, Optional.empty()), false);
        var compostables = builder(NeoForgeDataMaps.COMPOSTABLES);
        for (var corn : ItemContent.CORN) {
            var height = corn.block().get().matureHeight();
            var ripeTop = StatePropertiesPredicate.Builder.properties()
                    .hasProperty(CornCropBlock.AGE, CornCropBlock.RIPE_AGE)
                    .hasProperty(CornCropBlock.SECTION, height - 1).build();
            crops.add(corn.block().getId(), new DestroyerCrop(height, ripeTop), false);
            compostables.add(corn.seeds().getId(), new Compostable(0.3F, false), false);
            compostables.add(corn.ear().getId(), new Compostable(0.65F, false), false);
        }

        RegistryReflectionUtil.IterateFields(ItemContent.class, DeferredItem.class, (field, identifier, value) -> {
            var annotation = field.getAnnotation(ItemContent.Compostable.class);
            if (annotation != null) {
                compostables.add(value.getId(), new Compostable(annotation.value()), false);
            }
        });

        RegistryReflectionUtil.IterateFields(BlockContent.class, DeferredBlock.class, (field, identifier, value) -> {
            var annotation = field.getAnnotation(ItemContent.Compostable.class);
            if (annotation != null) {
                compostables.add(value.getId(), new Compostable(annotation.value()), false);
            }
        });
    }
}
