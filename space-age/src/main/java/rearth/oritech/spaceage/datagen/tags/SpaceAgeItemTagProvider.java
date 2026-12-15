package rearth.oritech.spaceage.datagen.tags;

import net.minecraft.core.HolderLookup;
import net.minecraft.data.PackOutput;
import net.neoforged.neoforge.common.Tags;
import net.neoforged.neoforge.common.data.ItemTagsProvider;
import rearth.oritech.init.TagContent;
import rearth.oritech.spaceage.OritechSpaceAge;
import rearth.oritech.spaceage.init.SpaceAgeItems;

import java.util.concurrent.CompletableFuture;

public final class SpaceAgeItemTagProvider extends ItemTagsProvider {

    public SpaceAgeItemTagProvider(PackOutput output, CompletableFuture<HolderLookup.Provider> lookupProvider) {

        super(output, lookupProvider, OritechSpaceAge.MOD_ID);
    }

    @Override
    protected void addTags(HolderLookup.Provider provider) {

        for (var corn : SpaceAgeItems.CORN) {
            tag(Tags.Items.SEEDS).add(corn.seeds().get());
            tag(TagContent.BIOMATTER).add(corn.plantMatter().get());
        }
    }
}
