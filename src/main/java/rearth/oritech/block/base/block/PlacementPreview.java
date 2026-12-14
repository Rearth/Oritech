package rearth.oritech.block.base.block;

import net.minecraft.world.phys.shapes.VoxelShape;

/** Placement outline in block coordinates, relative to the clicked placement position. */
public interface PlacementPreview {

    VoxelShape placementPreview();
}
