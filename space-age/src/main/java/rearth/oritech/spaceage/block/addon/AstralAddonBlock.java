package rearth.oritech.spaceage.block.addon;

import net.minecraft.core.Direction;
import net.minecraft.world.level.block.state.properties.AttachFace;
import net.minecraft.world.phys.shapes.Shapes;
import net.minecraft.world.phys.shapes.VoxelShape;
import net.neoforged.neoforge.event.BlockEntityTypeAddBlocksEvent;
import rearth.oritech.block.blocks.addons.PaintableMachineAddonBlock;
import rearth.oritech.init.BlockEntitiesContent;
import rearth.oritech.spaceage.init.SpaceAgeBlocks;
import rearth.oritech.util.Geometry;

/**
 * Endgame machine addon. Speed and efficiency multipliers below 1 improve the machine, and 1 changes nothing.
 */
public final class AstralAddonBlock extends PaintableMachineAddonBlock {

    public static final AddonSettings SPEED = settings(box(2, 2, 2, 14, 15, 14)).withSpeedMultiplier(-.5f).withEfficiencyMultiplier(1.2f);
    public static final AddonSettings EFFICIENCY = settings(box(2, 2, 2, 14, 9, 14)).withEfficiencyMultiplier(.4f);
    public static final AddonSettings PROCESSING = settings(box(1, 4, 3, 15, 13, 13))
            .withSpeedMultiplier(0).withEfficiencyMultiplier(1.5f).withChambers(1);
    public static final AddonSettings ENERGY = settings(box(2, 2, 2, 14, 15, 14)).withAddedCapacity(10_000_000).withAddedInsert(50_000);

    public AstralAddonBlock(Properties properties, AddonSettings settings) {

        super(properties, settings);
    }

    /**
     * Rotate the shared mounting foot and the addon housing separately to preserve the gap under the chamber.
     */
    private static AddonSettings settings(VoxelShape housing) {

        var foot = box(1, 0, 1, 15, 2, 15);
        var shapes = new VoxelShape[Direction.values().length][AttachFace.values().length];
        for (var facing : Direction.values()) {
            // Only the horizontal facings are used.
            if (facing.getAxis().isVertical()) continue;
            for (var face : AttachFace.values()) {
                shapes[facing.ordinal()][face.ordinal()] = Shapes.or(
                        Geometry.rotateVoxelShape(foot, facing, face),
                        Geometry.rotateVoxelShape(housing, facing, face));
            }
        }
        return AddonSettings.getDefaultSettings().withBoundingShape(shapes);
    }

    /**
     * Lets Oritech's shared addon entity belong to these blocks.
     */
    public static void addToAddonEntity(BlockEntityTypeAddBlocksEvent event) {

        event.modify(BlockEntitiesContent.ADDON.get(), SpaceAgeBlocks.ASTRAL_SPEED_ADDON.get(), SpaceAgeBlocks.ASTRAL_EFFICIENCY_ADDON.get(),
                SpaceAgeBlocks.ASTRAL_PROCESSING_ADDON.get(), SpaceAgeBlocks.ASTRAL_ENERGY_ADDON.get());
    }
}
