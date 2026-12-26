package rearth.oritech.init.world.features;

import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.levelgen.feature.Feature;
import net.minecraft.world.level.levelgen.feature.FeaturePlaceContext;
import net.minecraft.world.level.levelgen.feature.configurations.NoneFeatureConfiguration;
import rearth.oritech.block.blocks.interaction.CornCropBlock;
import rearth.oritech.init.BlockContent;

public final class WildCornFeature extends Feature<NoneFeatureConfiguration> {

    public WildCornFeature() {

        super(NoneFeatureConfiguration.CODEC);
    }

    @Override
    public boolean place(FeaturePlaceContext<NoneFeatureConfiguration> context) {

        var level = context.level();
        var root = context.origin();
        if (!level.getBlockState(root.below()).is(Blocks.GRASS_BLOCK)) return false;

        var random = context.random();
        var corn = BlockContent.CORN_TALL.get();
        var age = random.nextIntBetweenInclusive(1, CornCropBlock.RIPE_AGE);
        for (var section = 0; section < corn.heightAtAge(age); section++) {
            var pos = root.above(section);
            if (!level.isInsideBuildHeight(pos) || !level.isEmptyBlock(pos)) return false;
        }

        corn.placeStalk(level, root, corn.getStateForAge(age).setValue(CornCropBlock.ROTATION, random.nextInt(3)));
        return true;
    }
}
