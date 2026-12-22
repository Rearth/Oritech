package rearth.oritech.spaceage.simulation;

import net.minecraft.core.BlockPos;
import net.minecraft.nbt.NbtOps;
import com.mojang.serialization.JsonOps;
import rearth.oritech.spaceage.simulation.SpaceSimulation.SpaceObjectData;
import rearth.oritech.spaceage.simulation.SpaceObjects.ObjectType;
import rearth.oritech.spaceage.simulation.SpaceObjects.DetectionState;

import java.util.UUID;

import net.minecraft.resources.Identifier;
import org.junit.jupiter.api.Test;
import rearth.oritech.spaceage.simulation.AsteroidDeliveries.Job;
import rearth.oritech.spaceage.simulation.SpaceObjects.AsteroidMaterial;

import java.util.HashMap;
import java.util.HashSet;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class AsteroidDeliveryTest {

    @Test
    void physicalSizeAndRadiusMatchNormalDeliveryAndNormalizeOldSnapshots() {

        for (var volume : List.of(890, 50_000, 250_000)) {
            var materials = List.of(new AsteroidMaterial(DenseOres.Family.GOLD.id(), volume));
            var size = AsteroidShape.size(materials);
            var job = new Job(BlockPos.ZERO, volume, materials, materials, 0, 0, 0);
            assertEquals(size, AsteroidShape.measure(job.columns()));
            assertEquals(volume, job.columns().stream().mapToInt(AsteroidShape.Column::height).sum());
            assertTrue(size.radius() >= Math.max(size.width(), Math.max(size.height(), size.depth())) / 2.0);
            assertTrue(size.radius() < 100, "Physical radius is tens of blocks, never the old map-scale kilometres");
            var object = new SpaceObjectData(UUID.randomUUID(), ObjectType.ASTEROID, 0, 0, 0, 0,
                    4_098, 0, 74, DetectionState.PRECISE, "Test asteroid", materials);
            assertEquals(size.radius(), object.radius());
            assertEquals(DenseOres.mass(materials), object.mass());
            var encoded = SpaceObjectData.CODEC.encodeStart(JsonOps.INSTANCE, object).getOrThrow().getAsJsonObject();
            encoded.addProperty("radius", 4_098);
            encoded.addProperty("mass", 74);
            var loaded = SpaceObjectData.CODEC.parse(JsonOps.INSTANCE, encoded).getOrThrow();
            assertEquals(object, loaded, "Old stored observations and transfer snapshots use the physical size on reload");
        }
    }

    @Test
    void shapesUseExactVolumeAndHaveIrregularElongatedProfiles() {

        for (var volume : List.of(1, 3, 60, 1_000, 50_000, 250_000)) {
            var shape = AsteroidShape.columns(volume, 753);
            assertEquals(volume, shape.stream().mapToInt(AsteroidShape.Column::height).sum());
            assertEquals(0, shape.stream().mapToInt(AsteroidShape.Column::bottom).min().orElseThrow());
            assertEquals(shape, AsteroidShape.columns(volume, 753));
            var footprints = new HashSet<Long>();
            shape.forEach(column -> assertTrue(footprints.add((long) column.x() << 32 ^ column.z() & 0xffffffffL)));
            if (volume < 1_000) continue;
            assertTrue(shape.stream().mapToInt(AsteroidShape.Column::x).summaryStatistics().getMax()
                    > shape.stream().mapToInt(AsteroidShape.Column::z).summaryStatistics().getMax());
            assertTrue(shape.stream().map(AsteroidShape.Column::height).distinct().count() > 8);
            assertNotEquals(shape, AsteroidShape.columns(volume, 754));
        }
    }

    @Test
    void interruptedLargeDeliveryResumesWithoutRepeatedPositionsOrLostComposition() {

        var materials = List.of(new AsteroidMaterial(Identifier.parse("minecraft:stone"), 200_000),
                new AsteroidMaterial(DenseOres.Family.IRON.id(), 30_000),
                new AsteroidMaterial(Identifier.parse("minecraft:sculk"), 20_000));
        var job = new Job(new BlockPos(0, 100, 0), 37, materials, materials, 0, 0, 0);
        var positions = new HashSet<BlockPos>();
        var counts = new HashMap<Identifier, Integer>();
        for (var placed = 0; placed < 250_000; placed++) {
            assertFalse(job.finished());
            if (placed % 20_000 == 5_000) {
                var pos = job.position();
                var material = job.materialAt(pos);
                var encoded = Job.CODEC.encodeStart(NbtOps.INSTANCE, job).getOrThrow();
                job = Job.CODEC.parse(NbtOps.INSTANCE, encoded).getOrThrow();
                assertEquals(pos, job.position());
                assertEquals(material, job.materialAt(pos));
            }
            var pos = job.position();
            assertTrue(positions.add(pos), "No already-placed coordinate may be revisited after reload");
            var selected = job.materialAt(pos);
            counts.merge(job.materials.get(selected).block(), 1, Integer::sum);
            job.placed(selected);
        }
        assertTrue(job.finished());
        for (var material : materials) assertEquals(material.amount(), counts.get(material.block()));
        assertTrue(job.remaining().stream().allMatch(material -> material.amount() == 0));
    }

    @Test
    void attachedDepositsTouchTheSupportEvenWithAnOffCenterLowPoint() {

        var contact = new BlockPos(-9, 100, 25);
        var materials = List.of(new AsteroidMaterial(Identifier.parse("minecraft:stone"), 50000));
        for (var limit : List.of(10, 200)) {
            var job = Job.deposit(contact, materials, limit, true);
            var saved = Job.CODEC.encodeStart(NbtOps.INSTANCE, job).getOrThrow();
            var restored = Job.CODEC.parse(NbtOps.INSTANCE, saved).getOrThrow();
            assertTrue(restored.columns().stream().anyMatch(c -> restored.origin.offset(c.x(), c.bottom(), c.z()).equals(contact)));
            assertTrue(restored.columns().stream().allMatch(c -> restored.origin.getY() + c.bottom() >= contact.getY()));
            assertEquals(contact, Job.deposit(contact, materials, limit, false).origin);
        }
    }

    @Test
    void highAltitudeDepositsFlattenWithoutLosingVolume() {

        for (var limit : List.of(1, 10, 30)) {
            var shape = AsteroidShape.columns(50_000, 721, limit);
            assertEquals(50_000, shape.stream().mapToInt(AsteroidShape.Column::height).sum());
            assertTrue(shape.stream().allMatch(column -> column.bottom() >= 0 && column.bottom() + column.height() <= limit));
        }
    }

    @Test
    void densityDoesNotMultiplyPhysicalVolumeOrMiningLoot() {

        var stone = Identifier.parse("minecraft:stone");
        var materials = List.of(new AsteroidMaterial(stone, 80), new AsteroidMaterial(DenseOres.Family.IRON.id(), 20));
        assertEquals(100, materials.stream().mapToInt(AsteroidMaterial::amount).sum());
        assertEquals(160, DenseOres.mass(materials));
        assertEquals(100, AsteroidShape.columns(100, 1).stream().mapToInt(AsteroidShape.Column::height).sum());
        for (var host : List.of("minecraft:iron_ore", "minecraft:deepslate_iron_ore"))
            assertEquals(DenseOres.Family.IRON.id(), DenseOres.denseVariant(Identifier.parse(host)));
        assertEquals(DenseOres.Family.GOLD.id(), DenseOres.denseVariant(Identifier.parse("minecraft:nether_gold_ore")));
        assertEquals(DenseOres.Family.PLATINUM.id(), DenseOres.denseVariant(Identifier.parse("oritech:endstone_platinum_ore")));
        assertEquals(stone, DenseOres.denseVariant(stone));
        assertEquals(Identifier.parse("minecraft:sculk"), DenseOres.denseVariant(Identifier.parse("minecraft:sculk")));
    }
}
