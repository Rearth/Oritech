package rearth.oritech.spaceage.simulation;

import com.mojang.serialization.Codec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.level.saveddata.SavedData;
import net.minecraft.world.level.saveddata.SavedDataType;
import rearth.oritech.spaceage.OritechSpaceAge;
import rearth.oritech.spaceage.simulation.SpaceObjects.AsteroidMaterial;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;

/**
 * One overworld queue, advanced only on physical ticks (never on mission time warp).
 */
public final class AsteroidDeliveries extends SavedData {

    public static final int BLOCKS_PER_TICK = 512;
    public static final Codec<AsteroidDeliveries> CODEC = Job.CODEC.listOf().xmap(AsteroidDeliveries::new, data -> data.jobs);
    private static final SavedDataType<AsteroidDeliveries> TYPE = new SavedDataType<>(
            OritechSpaceAge.id("asteroid_deliveries"), AsteroidDeliveries::new, CODEC, null);
    final List<Job> jobs = new ArrayList<>();
    private int nextJob;

    public AsteroidDeliveries() {
    }

    private AsteroidDeliveries(List<Job> jobs) {

        this.jobs.addAll(jobs);
    }

    public static AsteroidDeliveries get(ServerLevel level) {

        return level.getDataStorage().computeIfAbsent(TYPE);
    }

    public void enqueue(ServerLevel level, AsteroidImpactRules.ImpactPrediction impact, boolean explode, BlockPos rocketTop) {

        var x = rocketTop == null ? impact.landingX() : rocketTop.getX();
        var z = rocketTop == null ? impact.landingZ() : rocketTop.getZ();
        if (explode && impact.craterRadiusBlocks() > 0) {
            var surface = level.getHeight(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, x, z);
            level.explode(null, x + .5, surface, z + .5, Math.min(12, impact.craterRadiusBlocks()), Level.ExplosionInteraction.BLOCK);
        }
        // Crashes use the post-explosion floor. A recovered rocket supports the payload directly.
        var y = rocketTop == null ? level.getHeight(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, x, z) : rocketTop.getY() + 1;
        if (impact.strange()) {
            var ceiling = level.getMaxY() - DeityEgg.HEIGHT + 1;
            // A rocket at the build ceiling leaves no room directly above it.
            if (y > ceiling) {
                x += 20;
                y = Math.min(ceiling, level.getHeight(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, x, z));
            }
            jobs.add(new Job(new BlockPos(x, y, z), 0, List.of(), List.of(), 0, 0, 0, DeityEgg.HEIGHT,
                    impact.craterRadiusBlocks() > 0 ? Shape.CRACKED_EGG : Shape.EGG));
            setDirty();
            return;
        }
        if (impact.recoverableMaterials().isEmpty()) return;
        jobs.add(Job.deposit(new BlockPos(x, y, z), impact.recoverableMaterials(), Math.max(1, level.getMaxY() - y + 1), rocketTop != null));
        setDirty();
    }

    public void tick(ServerLevel level) {

        if (jobs.isEmpty()) return;
        var deadline = System.nanoTime() + 4_000_000;
        var stalled = 0;
        for (var work = 0; work < BLOCKS_PER_TICK && !jobs.isEmpty() && System.nanoTime() < deadline; work++) {
            nextJob = Math.floorMod(nextJob, jobs.size());
            var job = jobs.get(nextJob);
            if (job.step(level)) {
                stalled = 0;
                setDirty();
                if (job.finished()) jobs.remove(nextJob);
                else nextJob++;
            } else {
                nextJob++;
                if (++stalled >= jobs.size()) break;
            }
        }
    }

    private enum Shape {DEPOSIT, EGG, CRACKED_EGG}

    public static final class Job {

        public static final Codec<Job> CODEC = RecordCodecBuilder.create(i -> i.group(
                BlockPos.CODEC.fieldOf("origin").forGetter(job -> job.origin),
                Codec.LONG.fieldOf("seed").forGetter(job -> job.seed),
                AsteroidMaterial.CODEC.listOf().fieldOf("materials").forGetter(job -> job.materials),
                AsteroidMaterial.CODEC.listOf().fieldOf("remaining").forGetter(Job::remaining),
                Codec.INT.fieldOf("column").forGetter(job -> job.column),
                Codec.INT.fieldOf("height").forGetter(job -> job.height),
                Codec.INT.fieldOf("skipped").forGetter(job -> job.skipped),
                Codec.INT.fieldOf("height_limit").forGetter(job -> job.heightLimit),
                Codec.STRING.xmap(Shape::valueOf, Shape::name).fieldOf("shape").forGetter(job -> job.shape)
        ).apply(i, Job::new));
        final BlockPos origin;
        final long seed;
        final List<AsteroidMaterial> materials;
        final int[] amounts;
        private final Shape shape;
        private final int volume;
        private final int heightLimit;
        private List<AsteroidShape.Column> columns;
        private int column;
        private int height;
        private int skipped;

        Job(BlockPos origin, long seed, List<AsteroidMaterial> materials, List<AsteroidMaterial> remaining,
            int column, int height, int skipped) {

            this(origin, seed, materials, remaining, column, height, skipped, Integer.MAX_VALUE);
        }

        Job(BlockPos origin, long seed, List<AsteroidMaterial> materials, List<AsteroidMaterial> remaining,
            int column, int height, int skipped, int heightLimit) {

            this(origin, seed, materials, remaining, column, height, skipped, heightLimit, Shape.DEPOSIT);
        }

        private Job(BlockPos origin, long seed, List<AsteroidMaterial> materials, List<AsteroidMaterial> remaining,
                    int column, int height, int skipped, int heightLimit, Shape shape) {

            this.shape = shape;
            this.origin = origin;
            this.seed = seed;
            this.materials = List.copyOf(materials);
            volume = materials.stream().mapToInt(AsteroidMaterial::amount).sum();
            amounts = remaining.stream().mapToInt(AsteroidMaterial::amount).toArray();
            this.column = column;
            this.height = height;
            this.skipped = skipped;
            this.heightLimit = heightLimit;
        }

        static Job deposit(BlockPos bottom, List<AsteroidMaterial> materials, int heightLimit, boolean attached) {

            var volume = AsteroidShape.volume(materials);
            if (!attached) return new Job(bottom, volume, materials, materials, 0, 0, 0, heightLimit);

            // The lowest point of a bent asteroid can be several blocks off center.
            var columns = AsteroidShape.columns(volume, volume, heightLimit);
            var contact = columns.stream().filter(c -> c.bottom() == 0)
                    .min(Comparator.comparingInt(c -> c.x() * c.x() + c.z() * c.z())).orElseThrow();
            var origin = bottom.offset(-contact.x(), 0, -contact.z());
            var job = new Job(origin, volume, materials, materials, 0, 0, 0, heightLimit);
            job.columns = columns;
            return job;
        }

        List<AsteroidMaterial> remaining() {

            var result = new ArrayList<AsteroidMaterial>();
            for (var i = 0; i < materials.size(); i++)
                result.add(new AsteroidMaterial(materials.get(i).block(), amounts[i]));
            return result;
        }

        List<AsteroidShape.Column> columns() {

            if (columns == null) columns = AsteroidShape.columns(volume, seed, heightLimit);
            return columns;
        }

        boolean finished() {

            if (shape != Shape.DEPOSIT) return column > DeityEgg.CELLS.size();
            return column >= columns().size();
        }

        BlockPos position() {

            var c = columns().get(column);
            return origin.offset(c.x(), c.bottom() + height + skipped, c.z());
        }

        /**
         * Spatially coherent pockets use the original composition; exhaustion falls back to another remaining material.
         */
        int materialAt(BlockPos pos) {

            var hash = seed ^ Math.floorDiv(pos.getX(), 5) * 73856093L ^ Math.floorDiv(pos.getY(), 5) * 19349663L
                    ^ Math.floorDiv(pos.getZ(), 5) * 83492791L;
            hash = (hash ^ hash >>> 33) * 0xff51afd7ed558ccdL;
            hash = (hash ^ hash >>> 33) * 0xc4ceb9fe1a85ec53L;
            var choice = Math.floorMod(hash ^ hash >>> 33, volume);
            var selected = 0;
            while (selected < materials.size() - 1 && choice >= materials.get(selected).amount())
                choice -= materials.get(selected++).amount();
            while (amounts[selected] == 0) selected = (selected + 1) % amounts.length;
            return selected;
        }

        void placed(int material) {

            amounts[material]--;
            height++;
            if (height == columns().get(column).height()) {
                height = 0;
                skipped = 0;
                column++;
            }
        }

        boolean step(ServerLevel level) {

            if (finished()) return true;
            if (shape != Shape.DEPOSIT) {
                // Spawn is the final resumable step, after every shell cell has been visited.
                var progressed = column == DeityEgg.CELLS.size() ? DeityEgg.hatch(level, origin)
                        : DeityEgg.CELLS.get(column).place(level, origin, shape == Shape.CRACKED_EGG);
                if (progressed) column++;
                return progressed;
            }
            var pos = position();
            // Chunk queries never synchronously load or generate terrain. Resume when a player loads this column.
            if (!level.hasChunkAt(pos) || level.isOutsideBuildHeight(pos) || !level.getWorldBorder().isWithinBounds(pos))
                return false;
            var existing = level.getBlockState(pos);
            if (existing.getDestroySpeed(level, pos) < 0 || existing.hasBlockEntity()) {
                skipped++;
                return true;
            }
            var material = materialAt(pos);
            var state = BuiltInRegistries.BLOCK.getValue(materials.get(material).block()).defaultBlockState();
            if (state.isAir()) return false;
            if (!existing.equals(state) && !level.setBlock(pos, state, Block.UPDATE_CLIENTS)) return false;
            placed(material);
            return true;
        }
    }
}
