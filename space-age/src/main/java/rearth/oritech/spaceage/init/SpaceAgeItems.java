package rearth.oritech.spaceage.init;

import net.minecraft.world.food.FoodProperties;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.SpawnEggItem;
import net.minecraft.world.level.block.Block;
import net.neoforged.neoforge.registries.DeferredBlock;
import net.neoforged.neoforge.registries.DeferredItem;
import net.neoforged.neoforge.registries.DeferredRegister;
import rearth.oritech.init.BlockContent;
import rearth.oritech.spaceage.OritechSpaceAge;
import rearth.oritech.spaceage.block.basic.CornCropBlock;
import rearth.oritech.spaceage.block.cubesat.CubeSatItem;
import rearth.oritech.spaceage.block.launch_ramp.ParticleLauncherItem;
import rearth.oritech.spaceage.block.mission_control.MissionControlItem;
import rearth.oritech.spaceage.block.robot_arm.ActionCardItem;
import rearth.oritech.spaceage.block.robot_arm.RobotArmItem;
import rearth.oritech.spaceage.block.trophy.SpaceTrophyItem;
import rearth.oritech.spaceage.block.vacuum_crafter.IndustrialProcessorItem;
import rearth.oritech.spaceage.item.DroneVehicleItem;
import rearth.oritech.spaceage.item.MissionCardItem;
import rearth.oritech.util.RegistryReflectionUtil;

import java.util.List;

public final class SpaceAgeItems {

    public static final DeferredRegister.Items ITEMS = DeferredRegister.createItems(OritechSpaceAge.MOD_ID);

    public static final DeferredItem<Item> MISSION_CARD =
            ITEMS.registerItem("mission_card", MissionCardItem::new, () -> new Item.Properties().stacksTo(1));

    public static final DeferredItem<Item> ACTION_CARD = ITEMS.registerItem("action_card", ActionCardItem::new, () -> new Item.Properties().stacksTo(1));

    public static final DeferredItem<DroneVehicleItem> DRONE_VEHICLE =
            ITEMS.registerItem("drone_vehicle", DroneVehicleItem::new, () -> new Item.Properties().stacksTo(1));

    public static final DeferredItem<SpawnEggItem> ALIEN_DEITY_SPAWN_EGG =
            ITEMS.registerItem("alien_deity_spawn_egg", properties -> new SpawnEggItem(properties.spawnEgg(SpaceAgeEntityTypes.ALIEN_DEITY.get())));

    public static final CornItems CORN_TALL = registerCorn(SpaceAgeBlocks.CORN_TALL, 3);
    public static final CornItems CORN_RED = registerCorn(SpaceAgeBlocks.CORN_RED, 3);
    public static final CornItems CORN_GOLDEN = registerCorn(SpaceAgeBlocks.CORN_GOLDEN, 4);
    public static final CornItems CORN_ASTRAL = registerCorn(SpaceAgeBlocks.CORN_ASTRAL, 2);
    public static final List<CornItems> CORN = List.of(CORN_TALL, CORN_RED, CORN_GOLDEN, CORN_ASTRAL);

    private SpaceAgeItems() {
    }

    private static CornItems registerCorn(DeferredBlock<CornCropBlock> block, int nutrition) {

        var name = block.getId().getPath();
        var seeds = ITEMS.registerItem(name + "_seeds", properties -> new BlockItem(block.get(), properties));
        var ear = ITEMS.registerSimpleItem(name + "_ear",
                properties -> properties.food(new FoodProperties.Builder().nutrition(nutrition).saturationModifier(0.3F).build()));
        return new CornItems(block, seeds, ear, ITEMS.registerSimpleItem(name + "_plant_matter"));
    }

    @SuppressWarnings("unchecked")
    public static void addBlockItems() {

        RegistryReflectionUtil.IterateFields(SpaceAgeBlocks.class, DeferredBlock.class, (field, identifier, value) -> {
            if (field.isAnnotationPresent(BlockContent.NoBlockItem.class)) return;

            var block = (DeferredBlock<? extends Block>) value;
            var name = block.unwrapKey().orElseThrow().identifier().getPath();
            // Each cube-sat holds a whole rocket.
            if (block == SpaceAgeBlocks.CUBE_SAT)
                ITEMS.registerItem(name, properties -> new CubeSatItem(block.get(), properties),
                        () -> new Item.Properties().stacksTo(1).useBlockDescriptionPrefix());
            else if (block == SpaceAgeBlocks.INDUSTRIAL_VACUUM_PROCESSOR)
                ITEMS.registerItem(name, properties -> new IndustrialProcessorItem(block.get(), properties),
                        () -> new Item.Properties().useBlockDescriptionPrefix());
            else if (block == SpaceAgeBlocks.SPACE_TROPHY)
                ITEMS.registerItem(name, properties -> new SpaceTrophyItem(block.get(), properties),
                        () -> new Item.Properties().stacksTo(1).useBlockDescriptionPrefix());
            else if (block == SpaceAgeBlocks.MISSION_CONTROL)
                ITEMS.registerItem(name, properties -> new MissionControlItem(block.get(), properties),
                        () -> new Item.Properties().useBlockDescriptionPrefix());
            else if (block == SpaceAgeBlocks.ROBOT_ARM)
                ITEMS.registerItem(name, properties -> new RobotArmItem(block.get(), properties),
                        () -> new Item.Properties().useBlockDescriptionPrefix());
            else if (block == SpaceAgeBlocks.LAUNCH_RAMP)
                ITEMS.registerItem(name, properties -> new ParticleLauncherItem(block.get(), properties),
                        () -> new Item.Properties().useBlockDescriptionPrefix());
            else ITEMS.registerSimpleBlockItem(name, block);
        });
    }

    public record CornItems(DeferredBlock<CornCropBlock> block, DeferredItem<BlockItem> seeds,
                            DeferredItem<Item> ear, DeferredItem<Item> plantMatter) {
    }
}
