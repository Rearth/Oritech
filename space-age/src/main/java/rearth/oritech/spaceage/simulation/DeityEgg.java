package rearth.oritech.spaceage.simulation;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.resources.Identifier;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.EntitySpawnReason;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.Vec3;
import rearth.oritech.spaceage.init.SpaceAgeEntityTypes;
import rearth.oritech.spaceage.simulation.SpaceObjects.AsteroidMaterial;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

// The chamber narrows at mantle height so the deity detects a cage even at the center.
public final class DeityEgg {

    public static final float RADIUS = 11;
    static final int HEIGHT = 22;
    static final List<Cell> CELLS = build();
    public static final List<AsteroidMaterial> MATERIALS = List.of(material("obsidian", 2), material("calcite", 1));

    private DeityEgg() {
    }

    private static AsteroidMaterial material(String block, int layer) {

        var count = CELLS.stream().filter(cell -> cell.layer == layer).count();
        return new AsteroidMaterial(Identifier.withDefaultNamespace(block), (int) count);
    }

    private static List<Cell> build() {

        var volume = new LinkedHashSet<BlockPos>();
        for (var y = 0; y < HEIGHT; y++) {
            var t = (y - 10.5) / 11;
            var radius = 8.6 * Math.sqrt(1 - t * t) * (1 - .22 * t);
            if (y >= 13) radius = Math.min(radius, 7.6 - .8 * (y - 13));
            for (var x = -9; x <= 9; x++) {
                for (var z = -9; z <= 9; z++) {
                    var edge = Math.hypot(x - .35 * t, z * 1.04) + .25 * Math.sin(x + y * .5 + z * .7);
                    if (edge <= radius) volume.add(new BlockPos(x, y, z));
                }
            }
        }
        // Peel whole voxel surfaces so even the steep ends have two unbroken layers.
        var cells = new ArrayList<Cell>(volume.size());
        for (var layer = 2; layer > 0; layer--) {
            var surface = volume.stream().filter(pos -> exposed(volume, pos)).toList();
            for (var pos : surface) cells.add(new Cell(pos, layer));
            volume.removeAll(surface);
        }
        for (var pos : volume) cells.add(new Cell(pos, 0));
        return List.copyOf(cells);
    }

    private static boolean exposed(Set<BlockPos> volume, BlockPos pos) {

        for (var face : Direction.values()) {
            if (!volume.contains(pos.relative(face))) return true;
        }
        return false;
    }

    record Cell(BlockPos offset, int layer) {

        boolean place(ServerLevel level, BlockPos origin, boolean cracked) {

            var pos = origin.offset(offset);
            if (!level.hasChunkAt(pos)) return false;
            if (!level.getWorldBorder().isWithinBounds(pos)) return true;
            var old = level.getBlockState(pos);
            if (old.hasBlockEntity() || old.getDestroySpeed(level, pos) < 0) return true;
            var fracture = cracked && offset.getZ() > 0 && offset.getY() > 3
                    && Math.abs(offset.getX() - Math.sin(offset.getY() * .7)) < 1.4;
            var block = fracture || layer == 0 ? Blocks.AIR : layer == 1 ? Blocks.CALCITE : Blocks.OBSIDIAN;
            if (!old.is(block)) level.setBlock(pos, block.defaultBlockState(), Block.UPDATE_CLIENTS);
            return true;
        }
    }

    static boolean hatch(ServerLevel level, BlockPos origin) {

        if (!level.hasChunkAt(origin)) return false;
        var deity = SpaceAgeEntityTypes.ALIEN_DEITY.get().create(level, EntitySpawnReason.EVENT);
        if (deity == null) return false;
        deity.setPos(Vec3.atBottomCenterOf(origin.above(2)));
        return level.addFreshEntity(deity);
    }
}
