package rearth.oritech.spaceage.init;

import net.minecraft.core.component.DataComponents;
import net.minecraft.core.registries.Registries;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceKey;
import net.minecraft.world.item.CreativeModeTab;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.Block;
import net.neoforged.neoforge.registries.DeferredRegister;
import rearth.oritech.spaceage.OritechSpaceAge;

import java.util.List;
import java.util.function.Supplier;

public final class SpaceAgeCreativeTabs {

    public static final DeferredRegister<CreativeModeTab> TABS =
            DeferredRegister.create(Registries.CREATIVE_MODE_TAB, OritechSpaceAge.MOD_ID);

    private static final List<Supplier<? extends Block>> ROCKET_PART_BLOCKS = List.of(
            SpaceAgeBlocks.BASIC_BOOSTER_ROCKET,
            SpaceAgeBlocks.ION_BOOSTER_ROCKET,
            SpaceAgeBlocks.ELITE_BOOSTER_ROCKET,
            SpaceAgeBlocks.EXOTIC_BOOSTER_ROCKET,
            SpaceAgeBlocks.NAVIGATION_COMPUTER,
            SpaceAgeBlocks.SPACE_SCANNER,
            SpaceAgeBlocks.ROCKET_COUPLING,
            SpaceAgeBlocks.PARACHUTE,
            SpaceAgeBlocks.ASTEROID_ANCHOR,
            SpaceAgeBlocks.CARGO,
            SpaceAgeBlocks.VACUUM_CRAFTER,
            SpaceAgeBlocks.INDUSTRIAL_VACUUM_PROCESSOR
    );

    public static final Supplier<CreativeModeTab> MAIN = TABS.register("main", () -> CreativeModeTab.builder()
            .title(Component.translatable("itemgroup.oritech_space_age.main"))
            .icon(() -> new ItemStack(SpaceAgeBlocks.ROCKET_ASSEMBLER.get()))
            .displayItems((parameters, output) -> {
                var rocketParts = ROCKET_PART_BLOCKS.stream().map(block -> block.get().asItem()).toList();
                for (var entry : SpaceAgeItems.ITEMS.getEntries()) {
                    var item = entry.get();
                    // The splicer creates cube-sats with the rocket data they need to work.
                    if (item != SpaceAgeBlocks.CUBE_SAT.get().asItem() && !rocketParts.contains(item)) {
                        output.accept(item);
                    }
                }
                var paintings = parameters.holders().lookupOrThrow(Registries.PAINTING_VARIANT);
                for (var name : List.of("earth", "mars", "earth_from_space", "satellite", "solar_horizon")) {
                    var painting = new ItemStack(Items.PAINTING);
                    painting.set(DataComponents.PAINTING_VARIANT,
                            paintings.getOrThrow(ResourceKey.create(Registries.PAINTING_VARIANT, OritechSpaceAge.id(name))));
                    output.accept(painting);
                }
            })
            .build());

    public static final Supplier<CreativeModeTab> ROCKET_PARTS = TABS.register("rocket_parts", () -> CreativeModeTab.builder()
            .title(Component.translatable("itemgroup.oritech_space_age.rocket_parts"))
            .icon(() -> new ItemStack(SpaceAgeBlocks.BASIC_BOOSTER_ROCKET.get()))
            .displayItems((parameters, output) -> {
                for (var part : ROCKET_PART_BLOCKS) {
                    output.accept(part.get());
                }
            })
            .build());

    private SpaceAgeCreativeTabs() {
    }

    public static boolean isRocketPart(Block block) {

        for (var part : ROCKET_PART_BLOCKS) {
            if (part.get() == block) return true;
        }
        return false;
    }
}
