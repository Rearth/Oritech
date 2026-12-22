package rearth.oritech.spaceage.datagen.tags;

import net.minecraft.core.HolderLookup;
import net.minecraft.data.PackOutput;
import net.minecraft.tags.BlockTags;
import net.minecraft.world.level.block.Block;
import net.neoforged.neoforge.common.Tags;
import net.neoforged.neoforge.common.data.BlockTagsProvider;
import net.neoforged.neoforge.registries.DeferredBlock;
import rearth.oritech.spaceage.OritechSpaceAge;
import rearth.oritech.spaceage.block.basic.CornCropBlock;
import rearth.oritech.spaceage.simulation.DenseOres;
import net.minecraft.core.registries.BuiltInRegistries;
import rearth.oritech.spaceage.init.SpaceAgeBlocks;
import rearth.oritech.util.RegistryReflectionUtil;

import java.util.concurrent.CompletableFuture;

public class SpaceAgeBlockTagProvider extends BlockTagsProvider {

    public SpaceAgeBlockTagProvider(PackOutput output, CompletableFuture<HolderLookup.Provider> lookupProvider) {

        super(output, lookupProvider, OritechSpaceAge.MOD_ID);
    }

    @Override
    @SuppressWarnings("unchecked")
    protected void addTags(HolderLookup.Provider provider) {

        tag(Tags.Blocks.GLASS_BLOCKS).add(SpaceAgeBlocks.CRYSTAL_GLASS.get());
        var pickaxeTag = tag(BlockTags.MINEABLE_WITH_PICKAXE);
        var ironToolTag = tag(BlockTags.NEEDS_IRON_TOOL);

        RegistryReflectionUtil.IterateFields(SpaceAgeBlocks.class, DeferredBlock.class, (field, identifier, value) -> {
            var block = ((DeferredBlock<? extends Block>) value).get();
            if (block == SpaceAgeBlocks.STABLE_FARMLAND.get()) {
                tag(BlockTags.MINEABLE_WITH_SHOVEL).add(block);
                tag(BlockTags.SUPPORTS_CROPS).add(block);
                tag(BlockTags.GROWS_CROPS).add(block);
                tag(BlockTags.SUPPORTS_VEGETATION).add(block);
                tag(BlockTags.SUPPORTS_BIG_DRIPLEAF).add(block);
                tag(BlockTags.SUPPORT_OVERRIDE_CACTUS_FLOWER).add(block);
                tag(Tags.Blocks.VILLAGER_FARMLANDS).add(block);
                return;
            }
            if (block instanceof CornCropBlock) {
                tag(BlockTags.CROPS).add(block);
                return;
            }
            pickaxeTag.add(block);
            var family = DenseOres.family(BuiltInRegistries.BLOCK.getKey(block));
            if (family != null && family.diamondTool) tag(BlockTags.NEEDS_DIAMOND_TOOL).add(block);
            else if (block != SpaceAgeBlocks.CRYSTAL_GLASS.get() && block != SpaceAgeBlocks.STELLAR_GEMS.get()) ironToolTag.add(block);
        });
    }
}
