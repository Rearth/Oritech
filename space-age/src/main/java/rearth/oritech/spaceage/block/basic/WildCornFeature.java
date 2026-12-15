package rearth.oritech.spaceage.block.basic;

import net.minecraft.core.registries.Registries;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.levelgen.feature.Feature;
import net.minecraft.world.level.levelgen.feature.FeaturePlaceContext;
import net.minecraft.world.level.levelgen.feature.configurations.NoneFeatureConfiguration;
import net.neoforged.neoforge.registries.DeferredRegister;
import rearth.oritech.spaceage.OritechSpaceAge;
import rearth.oritech.spaceage.init.SpaceAgeBlocks;

public final class WildCornFeature extends Feature<NoneFeatureConfiguration> {

    public static final DeferredRegister<Feature<?>> FEATURES = DeferredRegister.create(Registries.FEATURE, OritechSpaceAge.MOD_ID);

    static {
        FEATURES.register("wild_corn", WildCornFeature::new);
    }

    private WildCornFeature() {

        super(NoneFeatureConfiguration.CODEC);
    }

    @Override
    public boolean place(FeaturePlaceContext<NoneFeatureConfiguration> context) {

        var level = context.level();
        var root = context.origin();
        if (!level.getBlockState(root.below()).is(Blocks.GRASS_BLOCK)) return false;

        var random = context.random();
        var corn = SpaceAgeBlocks.CORN_TALL.get();
        var age = random.nextIntBetweenInclusive(1, CornCropBlock.RIPE_AGE);
        for (var section = 0; section < corn.heightAtAge(age); section++) {
            var pos = root.above(section);
            if (!level.isInsideBuildHeight(pos) || !level.isEmptyBlock(pos)) return false;
        }

        corn.placeStalk(level, root, corn.getStateForAge(age).setValue(CornCropBlock.ROTATION, random.nextInt(3)));
        return true;
    }
}
