package rearth.oritech.spaceage.datagen.tags;

import net.minecraft.core.HolderLookup;
import net.minecraft.data.PackOutput;
import net.minecraft.tags.ItemTags;
import net.neoforged.neoforge.common.data.ItemTagsProvider;
import rearth.oritech.spaceage.OritechSpaceAge;
import rearth.oritech.spaceage.init.SpaceAgeItems;

import java.util.concurrent.CompletableFuture;

public class SpaceAgeItemTagProvider extends ItemTagsProvider {

    public SpaceAgeItemTagProvider(PackOutput output, CompletableFuture<HolderLookup.Provider> lookupProvider) {

        super(output, lookupProvider, OritechSpaceAge.MOD_ID);
    }

    @Override
    protected void addTags(HolderLookup.Provider provider) {

        // Vanilla's enchantable and trimmable tags already include the slot tags.
        tag(ItemTags.HEAD_ARMOR).add(SpaceAgeItems.ASTRAL_HELMET.get());
        tag(ItemTags.CHEST_ARMOR).add(SpaceAgeItems.ASTRAL_CHESTPLATE.get());
        tag(ItemTags.LEG_ARMOR).add(SpaceAgeItems.ASTRAL_LEGGINGS.get());
        tag(ItemTags.FOOT_ARMOR).add(SpaceAgeItems.ASTRAL_BOOTS.get());
    }
}
