package rearth.oritech.spaceage.simulation;

import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.nbt.NbtOps;
import net.minecraft.resources.Identifier;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.enchantment.Enchantments;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.gamerules.GameRules;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.phys.AABB;
import rearth.oritech.spaceage.OritechSpaceAge;
import rearth.oritech.spaceage.entity.AlienDeityEntity;
import rearth.oritech.spaceage.init.SpaceAgeBlocks;
import rearth.oritech.spaceage.simulation.AsteroidDeliveries.Job;
import rearth.oritech.spaceage.simulation.AsteroidImpactRules.ArrivalOutcome;
import rearth.oritech.spaceage.simulation.AsteroidImpactRules.FragmentationMode;
import rearth.oritech.spaceage.simulation.AsteroidImpactRules.ImpactPrediction;
import rearth.oritech.spaceage.simulation.DenseOres.Family;
import rearth.oritech.spaceage.simulation.SpaceObjects.AsteroidMaterial;
import rearth.oritech.spaceage.simulation.SpaceSimulation.ActionType;
import rearth.oritech.spaceage.simulation.SpaceSimulation.FlightPlanAction;
import rearth.oritech.spaceage.simulation.generation.AsteroidGenerator;

import java.util.Arrays;
import java.util.List;
import java.util.UUID;
import java.util.stream.Collectors;

/**
 * Real loot and chunk placement checks, including the same bounded queue used by live deliveries.
 */
public final class AsteroidGameTests {

    private AsteroidGameTests() {
    }

    public static void generation(GameTestHelper test) {

        var level = test.getLevel();
        var server = level.getServer();
        var definitions = AsteroidGenerator.definitions(level.registryAccess());
        definitions.validateBlocks();
        test.assertTrue(definitions.types().keySet().equals(AsteroidGenerator.defaults().types().keySet()), "Default asteroid type registry loads");
        test.assertTrue(definitions.fields().keySet().equals(AsteroidGenerator.defaults().fields().keySet()), "Default asteroid fields load");
        var owner = UUID.randomUUID();
        var simulation = SpaceSimulationSavedData.get(server).getOrCreate(owner);
        var expected = AsteroidGenerator.generate(AsteroidGenerator.seed(server.overworld().getSeed(), owner), definitions)
                .stream().map(object -> object.id).collect(Collectors.toSet());
        var actual = simulation.truth().stream().filter(object -> object.type() == SpaceObjects.ObjectType.ASTEROID
                        || object.type() == SpaceObjects.ObjectType.SURVEY_REGION).map(SpaceSimulation.SpaceObjectData::id)
                .collect(Collectors.toSet());
        test.assertTrue(expected.equals(actual), "Player systems use the server's registry definitions and world seed");
        test.succeed();
    }

    public static void egg(GameTestHelper test) {

        var simulation = new SpaceSimulation();
        var egg = simulation.truth().stream().filter(SpaceSimulation.SpaceObjectData::strange).findFirst().orElseThrow();
        var earth = simulation.truth().stream().filter(body -> body.id().equals(SpaceObjects.EARTH_ID)).findFirst().orElseThrow();
        var top = test.absolutePos(new BlockPos(4, 78, 4));
        var action = FlightPlanAction.create(ActionType.NAVIGATE_TO).withLanding(top.getX(), top.getZ(), 0, 0);
        var collision = AsteroidImpactRules.predictArrival(1e9, egg, 1000, null, action);
        test.assertTrue(collision.fragments().isEmpty() && collision.remainingTargetMass() == egg.mass(), "Strange bodies cannot fragment");
        var crash = AsteroidImpactRules.predictArrival(10, earth, 500, egg, action);
        test.assertTrue(crash.strange() && crash.craterRadiusBlocks() > 0, "A crash leaves an egg in the crater");
        var arrival = AsteroidImpactRules.predictArrival(10, earth, 0, egg, action);
        testEgg(test, arrival, top);
        testEgg(test, crash, top);
        test.succeed();
    }

    private static void testEgg(GameTestHelper test, ImpactPrediction arrival, BlockPos top) {

        var world = test.getLevel();
        var queue = new AsteroidDeliveries();
        top = top.east(3);
        world.setBlockAndUpdate(top, SpaceAgeBlocks.ASTEROID_ANCHOR.get().defaultBlockState());
        queue.enqueue(world, arrival, false, top);
        var origin = queue.jobs.getFirst().origin;
        for (var cell : DeityEgg.CELLS) {
            var pos = origin.offset(cell.offset());
            if (!world.hasChunkAt(pos)) world.getChunk(pos.getX() >> 4, pos.getZ() >> 4);
        }
        queue.tick(world);
        queue = AsteroidDeliveries.CODEC.parse(NbtOps.INSTANCE,
                AsteroidDeliveries.CODEC.encodeStart(NbtOps.INSTANCE, queue).getOrThrow()).getOrThrow();
        for (var i = 0; i < 200 && !queue.jobs.isEmpty(); i++) queue.tick(world);
        var spawned = world.getEntitiesOfClass(AlienDeityEntity.class, new AABB(origin.above(2)));
        var rules = world.getGameRules();
        var grief = rules.get(GameRules.MOB_GRIEFING);
        try {
            test.assertTrue(queue.jobs.isEmpty() && spawned.size() == 1, "Resumed landing spawns one deity");
            test.assertTrue(origin.equals(top.above()) && world.getBlockState(top).is(SpaceAgeBlocks.ASTEROID_ANCHOR)
                    && world.getBlockState(origin).is(Blocks.OBSIDIAN)
                    && world.getBlockState(origin.above()).is(Blocks.CALCITE), "The egg touches the off-center anchor");
            rules.set(GameRules.MOB_GRIEFING, true, world.getServer());
            var deity = spawned.getFirst();
            var fired = false;
            for (var i = 0; i < 700 && deity.position().distanceTo(origin.getCenter()) < 12; i++) {
                deity.tickCount++;
                deity.tick();
                fired |= deity.firing();
            }
            test.assertTrue(fired && deity.isAlive() && deity.position().distanceTo(origin.getCenter()) >= 12
                    && deity.getY() < origin.getY(), "Deity fires and walks out of the suspended egg at " + deity.position());
        } finally {
            rules.set(GameRules.MOB_GRIEFING, grief, world.getServer());
            spawned.forEach(AlienDeityEntity::discard);
            world.removeBlock(top, false);
            for (var cell : DeityEgg.CELLS) world.removeBlock(origin.offset(cell.offset()), false);
        }
    }

    public static void denseMining(GameTestHelper test) {

        var level = test.getLevel();
        var pos = test.absolutePos(new BlockPos(1, 2, 1));
        var enchantments = level.registryAccess().lookupOrThrow(Registries.ENCHANTMENT);
        var normal = new ItemStack(Items.DIAMOND_PICKAXE);
        var fortune = normal.copy();
        fortune.enchant(enchantments.getOrThrow(Enchantments.FORTUNE), 3);
        var silk = normal.copy();
        silk.enchant(enchantments.getOrThrow(Enchantments.SILK_TOUCH), 1);
        for (var family : Family.values()) {
            var state = family.block().defaultBlockState();
            test.assertTrue(normal.isCorrectToolForDrops(state), "Diamond pickaxe mines " + family);
            test.assertTrue(!new ItemStack(Items.WOODEN_PICKAXE).isCorrectToolForDrops(state), "Wood cannot harvest dense ores");
            test.assertTrue(new ItemStack(Items.IRON_PICKAXE).isCorrectToolForDrops(state) != family.diamondTool,
                    "Each family has the intended tool tier: " + family);
            var plainTotal = 0;
            var fortuneTotal = 0;
            for (var i = 0; i < 48; i++) {
                var drops = Block.getDrops(state, level, pos, null, null, normal);
                test.assertTrue(drops.stream().allMatch(stack -> stack.is(family.output())), "Explicit mining output: " + family);
                var amount = drops.stream().mapToInt(ItemStack::getCount).sum();
                test.assertTrue(amount >= 30 && amount <= 60, "Base dense yield is 30–60");
                plainTotal += amount;
                fortuneTotal += Block.getDrops(state, level, pos, null, null, fortune).stream().mapToInt(ItemStack::getCount).sum();
            }
            test.assertTrue(fortuneTotal > plainTotal * 1.5, "Fortune increases dense yield: " + family);
            var drops = Block.getDrops(state, level, pos, null, null, silk);
            test.assertTrue(drops.size() == 1 && drops.getFirst().is(family.block().asItem()) && drops.getFirst().getCount() == 1,
                    "Silk Touch preserves one dense block");
        }
        test.succeed();
    }

    public static void landingAndProtection(GameTestHelper test) {

        var level = test.getLevel();
        var centre = test.absolutePos(new BlockPos(128, 2, 128));
        level.getChunk(centre.getX() >> 4, centre.getZ() >> 4);
        var top = level.getHeight(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, centre.getX(), centre.getZ());
        var materials = List.of(new AsteroidMaterial(Family.IRON.id(), 60));
        var impact = new ImpactPrediction(ArrivalOutcome.HEAVY_IMPACT, 300, 1e10, 5,
                FragmentationMode.NONE, List.of(), 0, materials, centre.getX(), centre.getZ());
        var deliveries = new AsteroidDeliveries();
        deliveries.enqueue(level, impact, true, null);
        var job = deliveries.jobs.getFirst();
        test.assertTrue(job.origin.getY() == level.getHeight(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, centre.getX(), centre.getZ()),
                "Crash placement starts on the post-explosion crater floor");
        test.assertTrue(job.origin.getY() < top, "The impact excavates the centre before placing its deposit");
        var controlled = new AsteroidDeliveries();
        var anchor = new BlockPos(centre.getX() + 3, top + 20, centre.getZ());
        level.setBlockAndUpdate(anchor, SpaceAgeBlocks.ASTEROID_ANCHOR.get().defaultBlockState());
        controlled.enqueue(level, impact, false, anchor);
        test.assertTrue(AsteroidShape.size(materials).equals(AsteroidShape.measure(controlled.jobs.getFirst().columns())),
                "Displayed physical dimensions describe the actual normal landing shape");

        for (var column : controlled.jobs.getFirst().columns()) {
            var pos = controlled.jobs.getFirst().origin.offset(column.x(), 0, column.z());
            level.getChunk(pos.getX() >> 4, pos.getZ() >> 4);
        }
        for (var i = 0; i < 60 && !controlled.jobs.isEmpty(); i++) controlled.tick(level);
        test.assertTrue(controlled.jobs.isEmpty() && level.getBlockState(anchor).is(SpaceAgeBlocks.ASTEROID_ANCHOR)
                && level.getBlockState(anchor.above()).is(Family.IRON.block()), "Deposit touches the intact anchor");

        var blocked = job.position();
        level.getChunk(blocked.getX() >> 4, blocked.getZ() >> 4);
        level.setBlock(blocked, Blocks.BEDROCK.defaultBlockState(), 2);
        var chest = blocked.above();
        level.setBlock(chest, Blocks.CHEST.defaultBlockState(), 2);
        test.assertTrue(job.step(level), "Protected block advances the position without consuming material");
        test.assertTrue(job.remaining().getFirst().amount() == 60, "Bedrock does not consume composition");
        test.assertTrue(job.step(level), "Block entity is protected too");
        test.assertTrue(level.getBlockState(chest).is(Blocks.CHEST), "Delivery preserves block entities");
        test.assertTrue(job.remaining().getFirst().amount() == 60, "Protected cells do not destroy deposited resources");
        var missing = new Job(new BlockPos(100_000, 100, 100_000), 4, materials, materials, 0, 0, 0);
        test.assertTrue(!level.hasChunkAt(missing.position()) && !missing.step(level), "Unloaded chunk pauses the job");
        test.assertTrue(!level.hasChunkAt(missing.position()), "Placement does not generate the missing chunk");
        test.succeed();
    }

    public static void largeDelivery(GameTestHelper test) {

        var level = test.getLevel();
        var centre = test.absolutePos(new BlockPos(512, 0, 512));
        var origin = new BlockPos(centre.getX(), 100, centre.getZ());
        var materials = List.of(new AsteroidMaterial(Identifier.parse("minecraft:stone"), 200_000),
                new AsteroidMaterial(Family.IRON.id(), 30_000),
                new AsteroidMaterial(Identifier.parse("minecraft:prismarine"), 20_000));
        var job = new Job(origin, 98, materials, materials, 0, 0, 0);
        for (var column : job.columns()) {
            var cx = (origin.getX() + column.x()) >> 4;
            var cz = (origin.getZ() + column.z()) >> 4;
            level.setChunkForced(cx, cz, true);
            level.getChunk(cx, cz);
        }
        var queue = new AsteroidDeliveries[]{new AsteroidDeliveries()};
        queue[0].jobs.add(job);
        var reloaded = new boolean[1];
        var ticks = new int[1];
        var durations = new long[6000];
        test.onEachTick(() -> {
            if (queue[0].jobs.isEmpty()) return;
            var before = queue[0].jobs.getFirst().remaining().stream().mapToInt(AsteroidMaterial::amount).sum();
            var start = System.nanoTime();
            queue[0].tick(level);
            durations[ticks[0]] = System.nanoTime() - start;
            ticks[0]++;
            var after = queue[0].jobs.isEmpty() ? 0
                    : queue[0].jobs.getFirst().remaining().stream().mapToInt(AsteroidMaterial::amount).sum();
            test.assertTrue(before - after <= AsteroidDeliveries.BLOCKS_PER_TICK, "Every tick obeys the global block budget");
            if (after < 125_000 && !reloaded[0]) {
                queue[0] = AsteroidDeliveries.CODEC.parse(NbtOps.INSTANCE,
                        AsteroidDeliveries.CODEC.encodeStart(NbtOps.INSTANCE, queue[0]).getOrThrow()).getOrThrow();
                reloaded[0] = true;
            }
            if (after != 0) return;
            var counts = new int[materials.size()];
            for (var column : job.columns()) {
                for (var y = 0; y < column.height(); y++) {
                    var state = level.getBlockState(origin.offset(column.x(), column.bottom() + y, column.z()));
                    for (var i = 0; i < materials.size(); i++) {
                        if (state.is(BuiltInRegistries.BLOCK.getValue(materials.get(i).block()))) counts[i]++;
                    }
                }
            }
            for (var i = 0; i < counts.length; i++)
                test.assertTrue(counts[i] == materials.get(i).amount(), "World composition matches after reload");
            Arrays.sort(durations, 0, ticks[0]);
            OritechSpaceAge.LOGGER.info("Asteroid delivery: 250000 blocks, {} ticks, p95 {} ms, slowest {} ms",
                    ticks[0], durations[(int) (ticks[0] * .95)] / 1e6, durations[ticks[0] - 1] / 1e6);
            for (var column : job.columns())
                level.setChunkForced((origin.getX() + column.x()) >> 4, (origin.getZ() + column.z()) >> 4, false);
            test.succeed();
        });
    }
}
