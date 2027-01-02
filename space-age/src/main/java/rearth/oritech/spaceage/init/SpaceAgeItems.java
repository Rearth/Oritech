package rearth.oritech.spaceage.init;

import net.minecraft.world.item.Item;
import net.minecraft.world.item.SpawnEggItem;
import net.minecraft.world.item.equipment.ArmorType;
import net.minecraft.world.level.block.Block;
import net.neoforged.neoforge.registries.DeferredBlock;
import net.neoforged.neoforge.registries.DeferredItem;
import net.neoforged.neoforge.registries.DeferredRegister;
import rearth.oritech.init.BlockContent;
import rearth.oritech.spaceage.OritechSpaceAge;
import rearth.oritech.spaceage.block.addon.AstralAddonBlock;
import rearth.oritech.spaceage.block.basic.StellarCoreItem;
import rearth.oritech.spaceage.block.cubesat.CubeSatItem;
import rearth.oritech.spaceage.block.launch_ramp.ParticleLauncherItem;
import rearth.oritech.spaceage.block.mission_control.MissionControlItem;
import rearth.oritech.spaceage.block.deity_siphon.DeitySiphonItem;
import rearth.oritech.spaceage.block.robot_arm.ActionCardItem;
import rearth.oritech.spaceage.block.robot_arm.RobotArmItem;
import rearth.oritech.spaceage.block.trophy.SpaceTrophyItem;
import rearth.oritech.spaceage.block.vacuum_crafter.IndustrialProcessorItem;
import rearth.oritech.spaceage.item.AstralAddonItem;
import rearth.oritech.spaceage.item.AstralArmorItem;
import rearth.oritech.spaceage.item.MissionCardItem;
import rearth.oritech.util.RegistryReflectionUtil;

public final class SpaceAgeItems {

    public static final DeferredRegister.Items ITEMS = DeferredRegister.createItems(OritechSpaceAge.MOD_ID);

    public static final DeferredItem<Item> MISSION_CARD =
            ITEMS.registerItem("mission_card", MissionCardItem::new, () -> new Item.Properties().stacksTo(1));

    public static final DeferredItem<Item> ACTION_CARD = ITEMS.registerItem("action_card", ActionCardItem::new, () -> new Item.Properties().stacksTo(1));
    public static final DeferredItem<Item> MOON_DUST = ITEMS.registerSimpleItem("moon_dust");

    public static final DeferredItem<AstralArmorItem> ASTRAL_HELMET = astralArmor(ArmorType.HELMET);
    public static final DeferredItem<AstralArmorItem> ASTRAL_CHESTPLATE = astralArmor(ArmorType.CHESTPLATE);
    public static final DeferredItem<AstralArmorItem> ASTRAL_LEGGINGS = astralArmor(ArmorType.LEGGINGS);
    public static final DeferredItem<AstralArmorItem> ASTRAL_BOOTS = astralArmor(ArmorType.BOOTS);

    public static final DeferredItem<SpawnEggItem> ALIEN_DEITY_SPAWN_EGG =
            ITEMS.registerItem("alien_deity_spawn_egg", properties -> new SpawnEggItem(properties.spawnEgg(SpaceAgeEntityTypes.ALIEN_DEITY.get())));

    private SpaceAgeItems() {
    }

    private static DeferredItem<AstralArmorItem> astralArmor(ArmorType type) {

        return ITEMS.registerItem("astral_" + type.getName(), properties -> new AstralArmorItem(type, properties));
    }

    @SuppressWarnings("unchecked")
    public static void addBlockItems() {

        RegistryReflectionUtil.IterateFields(SpaceAgeBlocks.class, DeferredBlock.class, (field, identifier, value) -> {
            if (field.isAnnotationPresent(BlockContent.NoBlockItem.class)) return;

            var block = (DeferredBlock<? extends Block>) value;
            // Oritech's ion thruster already places this block.
            if (block == SpaceAgeBlocks.ION_BOOSTER_ROCKET) return;
            var name = block.unwrapKey().orElseThrow().identifier().getPath();
            // Each cube-sat holds a whole rocket.
            if (block == SpaceAgeBlocks.CUBE_SAT)
                ITEMS.registerItem(name, properties -> new CubeSatItem(block.get(), properties),
                        () -> new Item.Properties().stacksTo(1).useBlockDescriptionPrefix());
            else if (block == SpaceAgeBlocks.STELLAR_CORE)
                ITEMS.registerItem(name, properties -> new StellarCoreItem(block.get(), properties),
                        () -> new Item.Properties().useBlockDescriptionPrefix());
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
            else if (block == SpaceAgeBlocks.DEITY_SIPHON)
                ITEMS.registerItem(name, properties -> new DeitySiphonItem(block.get(), properties),
                        () -> new Item.Properties().useBlockDescriptionPrefix());
            else if (block == SpaceAgeBlocks.LAUNCH_RAMP)
                ITEMS.registerItem(name, properties -> new ParticleLauncherItem(block.get(), properties),
                        () -> new Item.Properties().useBlockDescriptionPrefix());
            else if (name.startsWith("astral_") && name.endsWith("_addon"))
                ITEMS.registerItem(name, properties -> new AstralAddonItem((AstralAddonBlock) block.get(), properties),
                        () -> new Item.Properties().useBlockDescriptionPrefix());
            else ITEMS.registerSimpleBlockItem(name, block);
        });
    }
}
