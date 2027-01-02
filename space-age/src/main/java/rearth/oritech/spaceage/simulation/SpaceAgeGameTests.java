package rearth.oritech.spaceage.simulation;

import com.mojang.authlib.GameProfile;
import com.mojang.serialization.JsonOps;
import io.netty.buffer.Unpooled;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.component.DataComponents;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.gametest.framework.FunctionGameTestInstance;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.gametest.framework.TestData;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.resources.Identifier;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.MapItem;
import net.minecraft.world.item.context.DirectionalPlaceContext;
import net.minecraft.world.item.crafting.RecipeType;
import net.minecraft.world.level.LightLayer;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.entity.ChestBlockEntity;
import net.minecraft.world.level.block.state.properties.AttachFace;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.level.material.MapColor;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.shapes.BooleanOp;
import net.minecraft.world.phys.shapes.Shapes;
import net.minecraft.world.phys.shapes.VoxelShape;
import net.neoforged.neoforge.capabilities.Capabilities;
import net.neoforged.neoforge.common.util.FakePlayerFactory;
import net.neoforged.neoforge.event.RegisterGameTestsEvent;
import net.neoforged.neoforge.network.connection.ConnectionType;
import net.neoforged.neoforge.registries.DeferredRegister;
import net.neoforged.neoforge.transfer.fluid.FluidResource;
import net.neoforged.neoforge.transfer.transaction.Transaction;
import org.joml.Vector2i;
import rearth.oritech.api.networking.NetworkManager;
import rearth.oritech.init.BlockContent;
import rearth.oritech.init.FluidContent;
import rearth.oritech.init.recipes.RecipeContent;
import rearth.oritech.spaceage.OritechSpaceAge;
import rearth.oritech.spaceage.block.FluidStorageGameTests;
import rearth.oritech.spaceage.block.NetworkGameTests;
import rearth.oritech.spaceage.block.RibbonSupportGameTests;
import rearth.oritech.spaceage.block.assembler.RocketAssemblerBlockEntity;
import rearth.oritech.spaceage.block.basic.GalleryLightBlock.Connection;
import rearth.oritech.spaceage.block.basic.GalleryLightBlock;
import rearth.oritech.spaceage.block.basic.RocketCouplingBlock;
import rearth.oritech.spaceage.block.cubesat.CubeSatGameTests;
import rearth.oritech.spaceage.block.hologram.HoloGameTests;
import rearth.oritech.spaceage.block.mission_control.GroundStationBlockEntity;
import rearth.oritech.spaceage.block.mission_control.MissionControlMenu;
import rearth.oritech.spaceage.block.robot_arm.RobotGameTests;
import rearth.oritech.spaceage.block.trophy.SpaceTrophyGameTests;
import rearth.oritech.spaceage.block.vacuum_crafter.VacuumCrafterBlockEntity;
import rearth.oritech.spaceage.entity.AlienDeityGameTests;
import rearth.oritech.spaceage.init.SpaceAgeBlocks;
import rearth.oritech.spaceage.init.SpaceAgeDataMaps;
import rearth.oritech.spaceage.init.SpaceAgeRecipes;
import rearth.oritech.spaceage.network.FleetCategoryNetworking;
import rearth.oritech.spaceage.network.MissionNetworking;
import rearth.oritech.spaceage.recipe.BlockIngredient;
import rearth.oritech.spaceage.recipe.VacuumRecipe;
import rearth.oritech.spaceage.simulation.SpaceSimulation.ActionType;
import rearth.oritech.spaceage.simulation.SpaceSimulation.FlightPlan;
import rearth.oritech.spaceage.simulation.SpaceSimulation.FlightPlanAction;
import rearth.oritech.spaceage.simulation.SpaceSimulation.OrbitBand;
import rearth.oritech.spaceage.simulation.SpaceSimulation.SegmentConfiguration;
import rearth.oritech.spaceage.simulation.SpaceSimulation.SegmentRef;
import rearth.oritech.spaceage.simulation.flight.RocketFlightPlanRules;
import rearth.oritech.spaceage.simulation.mission.MissionController;
import rearth.oritech.spaceage.simulation.mission.MissionSavedData;
import rearth.oritech.spaceage.simulation.mission.MissionState;
import rearth.oritech.spaceage.simulation.mission.RocketDocking;
import rearth.oritech.spaceage.simulation.power.SpacePowerGameTests;
import rearth.oritech.spaceage.simulation.rocket.ActiveRocketData;
import rearth.oritech.spaceage.simulation.rocket.DynamicRocketSegment;
import rearth.oritech.spaceage.simulation.rocket.RocketAscent;
import rearth.oritech.spaceage.simulation.rocket.RocketControllerState;
import rearth.oritech.spaceage.simulation.rocket.RocketFlight;
import rearth.oritech.spaceage.simulation.rocket.RocketLayout;
import rearth.oritech.spaceage.simulation.rocket.RocketPayloadGameTests;
import rearth.oritech.spaceage.simulation.rocket.RocketPerformanceCalculator;
import rearth.oritech.spaceage.simulation.rocket.RocketRecovery;
import rearth.oritech.spaceage.simulation.rocket.RocketSimulationController;
import rearth.oritech.spaceage.simulation.rocket.RocketStructureScan;
import rearth.oritech.spaceage.simulation.rocket.StaticRocketSegment;
import rearth.oritech.spaceage.simulation.service.PhysicalCrafting;
import rearth.oritech.spaceage.simulation.service.RocketProcessingService;
import rearth.oritech.spaceage.simulation.service.VacuumProcessing;
import rearth.oritech.spaceage.simulation.survey.EarthScan.Report;
import rearth.oritech.spaceage.simulation.survey.EarthScan.Target;
import rearth.oritech.spaceage.simulation.survey.EarthScan;
import rearth.oritech.spaceage.simulation.survey.SurveyKnowledge;

import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.function.Consumer;
import java.util.stream.Collectors;

/**
 * Registers the addon GameTests and hosts the scenarios that span multiple systems.
 */
public final class SpaceAgeGameTests {

    public static final DeferredRegister<Consumer<GameTestHelper>> FUNCTIONS =
            DeferredRegister.create(Registries.TEST_FUNCTION, OritechSpaceAge.MOD_ID);

    // Keep extra time for delayed checks and tests that build or deliver large structures.
    private static final Set<String> EXTENDED_TESTS = Set.of(
            "asteroid_generation", "asteroid_motion", "dense_mining", "asteroid_landing", "large_asteroid_delivery",
            "mission_control_initial", "holo_projector", "stellar_lighting");

    static {
        // Datapack content and asteroid worlds
        FUNCTIONS.register("content", () -> SpaceAgeGameTests::content);
        FUNCTIONS.register("asteroid_generation", () -> AsteroidGameTests::generation);
        FUNCTIONS.register("asteroid_motion", () -> AsteroidMotionGameTests::motion);
        FUNCTIONS.register("dense_mining", () -> AsteroidGameTests::denseMining);
        FUNCTIONS.register("asteroid_landing", () -> AsteroidGameTests::landingAndProtection);
        FUNCTIONS.register("large_asteroid_delivery", () -> AsteroidGameTests::largeDelivery);

        // Rocket assembly, flight and recovery
        FUNCTIONS.register("assembly", () -> SpaceAgeGameTests::assembly);
        FUNCTIONS.register("assembly_identity", () -> SpaceAgeGameTests::assemblyIdentity);
        FUNCTIONS.register("launch_attachments", () -> SpaceAgeGameTests::launchAttachments);
        FUNCTIONS.register("recovery", () -> SpaceAgeGameTests::recovery);
        FUNCTIONS.register("addon_vacuum_crafting", () -> SpaceAgeGameTests::addonVacuumCrafting);
        FUNCTIONS.register("visual_reload", () -> SpaceAgeGameTests::visualReload);
        FUNCTIONS.register("rocket_payloads", () -> RocketPayloadGameTests::weather);
        FUNCTIONS.register("cube_sat_shrink", () -> CubeSatGameTests::shrink);
        FUNCTIONS.register("cube_sat_contents", () -> CubeSatGameTests::contents);
        FUNCTIONS.register("launch_ramp", () -> CubeSatGameTests::launchRamp);

        // Ground stations, surveys and power
        FUNCTIONS.register("fluid_storage_load", () -> FluidStorageGameTests::load);
        FUNCTIONS.register("ribbon_support", () -> RibbonSupportGameTests::support);
        FUNCTIONS.register("space_network", () -> NetworkGameTests::membership);
        FUNCTIONS.register("mission_control_initial", () -> SpaceAgeGameTests::missionControlInitial);
        FUNCTIONS.register("space_scanner_mount", () -> SpaceAgeGameTests::spaceScannerMount);
        FUNCTIONS.register("earth_scan", () -> SpaceAgeGameTests::earthScan);
        FUNCTIONS.register("space_power", () -> SpacePowerGameTests::power);

        // Workshop and display blocks
        FUNCTIONS.register("alien_wandering", () -> AlienDeityGameTests::wandering);
        FUNCTIONS.register("alien_feeding", () -> AlienDeityGameTests::feeding);
        FUNCTIONS.register("alien_terrain", () -> AlienDeityGameTests::terrain);
        FUNCTIONS.register("alien_delivery", () -> AsteroidGameTests::egg);
        FUNCTIONS.register("alien_combat", () -> AlienDeityGameTests::combat);
        FUNCTIONS.register("alien_drops", () -> AlienDeityGameTests::drops);
        FUNCTIONS.register("alien_siphon", () -> AlienDeityGameTests::siphon);
        FUNCTIONS.register("astral_shield", () -> AlienDeityGameTests::astralShield);
        FUNCTIONS.register("alien_spawn_egg", () -> AlienDeityGameTests::spawnEgg);
        FUNCTIONS.register("robot_restraint", () -> RobotGameTests::restraint);
        FUNCTIONS.register("robot_playback", () -> RobotGameTests::playback);
        FUNCTIONS.register("robot_tools", () -> RobotGameTests::toolsAndDoors);
        FUNCTIONS.register("robot_bonemeal", () -> RobotGameTests::bonemeal);
        FUNCTIONS.register("holo_projector", () -> HoloGameTests::projector);
        FUNCTIONS.register("gallery_light", () -> SpaceAgeGameTests::galleryLight);
        FUNCTIONS.register("stellar_lighting", () -> SpaceAgeGameTests::stellarLighting);
        FUNCTIONS.register("automatic_assemblies", () -> SpaceAgeGameTests::automaticAssemblies);
        FUNCTIONS.register("space_trophy", () -> SpaceTrophyGameTests::trophy);
        FUNCTIONS.register("full_orbit", () -> SpaceTrophyGameTests::advancement);
    }

    public static void register(RegisterGameTestsEvent event) {

        var environment = event.registerEnvironment(OritechSpaceAge.id("hardware"));
        var emptyStructure = Identifier.parse("minecraft:empty");
        var standard = new TestData<>(environment, emptyStructure, 20, 1, true);
        var deity = new TestData<>(event.registerEnvironment(OritechSpaceAge.id("deity")), emptyStructure, 20, 1, true);
        var extended = new TestData<>(environment, emptyStructure, 6000, 1, true);

        for (var function : FUNCTIONS.getEntries()) {
            var id = function.getId();
            var info = EXTENDED_TESTS.contains(id.getPath()) ? extended : standard;
            if (id.getPath().startsWith("alien_") || id.getPath().equals("robot_restraint")) info = deity;
            event.registerTest(id, new FunctionGameTestInstance(function.getKey(), info));
        }
    }

    // Datapack content

    private static void content(GameTestHelper test) {

        var bodies = ResourceBodies.objects(test.getLevel().registryAccess());
        test.assertTrue(bodies.size() == 6, "Six default resource bodies load from datapacks");
        var system = SpaceSimulationSavedData.get(test.getLevel().getServer()).getOrCreate(UUID.randomUUID());
        test.assertTrue(system.createObjectData().containsAll(bodies), "Fixed deposits appear in player systems");
        for (var body : bodies) {
            test.assertTrue(body.surfaceGravity() == 0, "Resource bodies have no gravity");
            for (var resource : body.materials())
                test.assertTrue(BuiltInRegistries.BLOCK.containsKey(resource.block()), "Resource blocks exist");
            var definition = ResourceBodies.find(test.getLevel().registryAccess(), body.id());
            test.assertTrue(BuiltInRegistries.BLOCK.containsKey(definition.modelBlock()), "Display blocks exist");
        }

        var recipes = test.getLevel().recipeAccess().recipeMap().byType(SpaceAgeRecipes.VACUUM_CRAFTING.get());
        test.assertTrue(recipes.size() == 9, "All nine generated vacuum recipes load");
        test.assertTrue(Blocks.TNT.builtInRegistryHolder().getData(SpaceAgeDataMaps.ROCKET_EXPLOSIVES) > 0, "TNT explosive data map loads on server");
        test.assertTrue(VacuumProcessing.match(BlockContent.ADAMANT.get().defaultBlockState(), BlockContent.PLATINUM.get().defaultBlockState(), recipes).valid(),
                "Generated block recipe matches reversed inputs");
        var gems = VacuumProcessing.match(SpaceAgeBlocks.CRYSTAL_GLASS.get().defaultBlockState(), SpaceAgeBlocks.VOID_REGOLITH.get().defaultBlockState(), recipes);
        test.assertTrue(gems.valid() && gems.recipe().resultState().is(SpaceAgeBlocks.STELLAR_GEMS), "Vacuum crafting produces Stellar Gems");
        var core = VacuumProcessing.match(gems.recipe().resultState(), SpaceAgeBlocks.ASTRAL_FIBRE.get().defaultBlockState(), recipes);
        test.assertTrue(core.valid() && core.recipe().resultState().is(SpaceAgeBlocks.STELLAR_CORE), "Vacuum crafting produces Stellar Cores");
        for (var holder : recipes)
            test.assertTrue(PhysicalCrafting.passive(holder.value().resultState()), "Every vacuum output is legal cargo");
        var addons = Map.of(BlockContent.MACHINE_SPEED_ADDON.get(), SpaceAgeBlocks.ASTRAL_SPEED_ADDON.get(),
                BlockContent.MACHINE_EFFICIENCY_ADDON.get(), SpaceAgeBlocks.ASTRAL_EFFICIENCY_ADDON.get(),
                BlockContent.MACHINE_CAPACITOR_ADDON.get(), SpaceAgeBlocks.ASTRAL_ENERGY_ADDON.get(),
                BlockContent.AUXILIARY_PROCESSING_CHAMBER_ADDON.get(), SpaceAgeBlocks.ASTRAL_PROCESSING_ADDON.get());
        addons.forEach((base, astral) -> {
            test.assertTrue(PhysicalCrafting.passive(base.defaultBlockState()), "Base addons are legal cargo");
            var match = VacuumProcessing.match(base.defaultBlockState(), SpaceAgeBlocks.STELLAR_CORE.get().defaultBlockState(), recipes);
            test.assertTrue(match.valid() && match.recipe().resultState().is(astral), "Vacuum crafting produces astral addons");
        });
        for (var stateful : List.of(Blocks.CHEST, BlockContent.MACHINE_ACCEPTOR_ADDON.get(), BlockContent.PORTABLE_ENERGY_STORAGE.get()))
            test.assertTrue(PhysicalCrafting.passive(stateful.defaultBlockState()), "Blocks with block entities are legal cargo");
        var synergy = test.getLevel().recipeAccess().recipeMap().byType(RecipeType.CRAFTING).stream()
                .filter(holder -> holder.id().identifier().getPath().equals("crafting/addon/ultimate") || holder.id().identifier().getPath().equals("synergy_matrix")).toList();
        test.assertTrue(synergy.size() == 1 && synergy.getFirst().id().identifier().getNamespace().equals(OritechSpaceAge.MOD_ID),
                "Only the Stellar Gems recipe makes synergy addons");
        var astralSeeds = test.getLevel().recipeAccess().recipeMap().byType(RecipeContent.ARBORETUM.get()).stream()
                .filter(holder -> holder.id().identifier().getPath().equals("arboretum/astral_corn")).toList();
        test.assertTrue(astralSeeds.size() == 1 && astralSeeds.getFirst().value().itemInputs().stream()
                .anyMatch(input -> input.test(new ItemStack(SpaceAgeBlocks.CRYSTAL_GLASS.get()))), "Astral corn seeds need Crystal Glass");
        var forge = test.getLevel().recipeAccess().recipeMap().byType(RecipeContent.ATOMIC_FORGE.get());
        var prometheum = forge.stream().filter(holder -> holder.id().identifier().getPath().equals("atomicforge/prometheum")).toList();
        test.assertTrue(prometheum.size() == 1 && prometheum.getFirst().value().itemInputs().stream()
                .anyMatch(input -> input.test(new ItemStack(SpaceAgeBlocks.STELLAR_CORE.get()))), "Only the Stellar Core recipe is active");
        var tagged = new VacuumRecipe(new BlockIngredient("#minecraft:planks"),
                BlockIngredient.of(Blocks.DIAMOND_BLOCK), Blocks.GOLD_BLOCK.defaultBlockState(), 10, 100);
        test.assertTrue(tagged.matches(Blocks.OAK_PLANKS.defaultBlockState(), Blocks.DIAMOND_BLOCK.defaultBlockState()), "Physical recipes resolve loaded block tags");
        test.succeed();
    }

    // Rocket assembly, recovery and saved visuals

    private static void automaticAssemblies(GameTestHelper test) {

        var level = test.getLevel();
        var pos = test.absolutePos(new BlockPos(2, 2, 2));
        level.setBlockAndUpdate(pos.below(), SpaceAgeBlocks.ROCKET_PAD.get().defaultBlockState());
        for (var block : List.of(SpaceAgeBlocks.ION_BOOSTER_ROCKET.get(), SpaceAgeBlocks.ELITE_BOOSTER_ROCKET.get(),
                SpaceAgeBlocks.EXOTIC_BOOSTER_ROCKET.get(), SpaceAgeBlocks.INDUSTRIAL_VACUUM_PROCESSOR.get())) {
            var processor = block == SpaceAgeBlocks.INDUSTRIAL_VACUUM_PROCESSOR.get();
            var corner = block == SpaceAgeBlocks.ION_BOOSTER_ROCKET.get() ? pos.above() : pos.offset(1, processor ? 3 : 1, 1);
            var cells = BlockPos.betweenClosedStream(processor ? pos.north().west() : pos, corner).map(BlockPos::immutable).toList();
            var stack = new ItemStack(block);
            var context = new DirectionalPlaceContext(level, pos, Direction.NORTH, stack, Direction.UP);
            var item = (BlockItem) block.asItem();
            level.setBlockAndUpdate(corner, Blocks.STONE.defaultBlockState());
            item.place(context);
            test.assertTrue(level.isEmptyBlock(pos) && stack.getCount() == 1, "Blocked footprint rejects the entire placement");
            level.removeBlock(corner, false);
            item.place(context);
            test.assertTrue(stack.isEmpty(), "A single item builds the entire machine");
            var scan = RocketStructureScan.scan(level, pos.below(), false);
            var rocket = scan.rocket();
            test.assertTrue(rocket != null && rocket.processingModules().size() == (processor ? 1 : 0), "One controller per machine");
            var segment = rocket.getStaticSegments().values().iterator().next();
            var engine = !processor;
            test.assertTrue(segment.engineCount() == (engine ? 1 : 0), "Only functional engine origins produce thrust");
            test.assertTrue(segment.staticWeight() == cells.size() * 4L, "Every occupied cell contributes mass: " + block + " weighs " + segment.staticWeight());
            RocketStructureScan.removeBlocks(level, scan);
            test.assertTrue(cells.stream().allMatch(level::isEmptyBlock), "Launch clears the footprint");
            test.assertTrue(RocketRecovery.restore(level, rocket, pos), "Recovery restores the assembly");
            for (var cell : cells) {
                var part = level.getBlockState(cell);
                test.assertTrue(part.is(block) && block.origin(cell, part).equals(pos), "Each part resolves its own origin");
                test.assertTrue((level.getBlockEntity(cell) != null) == cell.equals(pos), "Only the origin has a block entity");
            }
            level.destroyBlock(corner, true);
            test.assertTrue(cells.stream().allMatch(level::isEmptyBlock), "Breaking a corner clears the entire assembly");
            var drops = level.getEntitiesOfClass(ItemEntity.class, new AABB(pos).inflate(5), drop -> drop.getItem().is(item));
            test.assertTrue(drops.size() == 1 && drops.getFirst().getItem().getCount() == 1, "Exactly one drop including launch and recovery");
        }
        test.succeed();
    }

    private static void assembly(GameTestHelper test) {

        var level = test.getLevel();
        var assemblerPos = test.absolutePos(new BlockPos(1, 1, 1));
        level.setBlock(assemblerPos, SpaceAgeBlocks.ROCKET_ASSEMBLER.get().defaultBlockState()
                .setValue(BlockStateProperties.HORIZONTAL_FACING, Direction.NORTH), 3);
        level.setBlock(assemblerPos.south(), SpaceAgeBlocks.ROCKET_PAD.get().defaultBlockState(), 3);
        for (int dx = -1; dx <= 1; dx++)
            for (int dz = 0; dz <= 2; dz++)
                level.setBlock(assemblerPos.south().offset(dx, 0, dz), SpaceAgeBlocks.ROCKET_PAD.get().defaultBlockState(), 3);
        var enginePos = assemblerPos.south().above();
        level.setBlock(enginePos, SpaceAgeBlocks.BASIC_BOOSTER_ROCKET.get().defaultBlockState(), 3);
        level.setBlock(enginePos.east(), BlockContent.PORTABLE_ENERGY_STORAGE.get().defaultBlockState(), 3);
        level.setBlock(enginePos.west(), SpaceAgeBlocks.ROCKET_COUPLING.get().defaultBlockState(), 3);
        var energy = level.getCapability(Capabilities.Energy.BLOCK, enginePos.east(), null);
        try (var transaction = Transaction.openRoot()) {
            for (int i = 0; i < 4096 && energy.insert(1_000_000, transaction) > 0; i++) {
            }
            transaction.commit();
        }

        var stored = energy.getAmountAsLong();
        level.setBlock(enginePos.above(), BlockContent.PORTABLE_TANK.get().defaultBlockState(), 3);
        var tank = level.getCapability(Capabilities.Fluid.BLOCK, enginePos.above(), null);
        try (var transaction = Transaction.openRoot()) {
            test.assertTrue(tank.insert(FluidResource.of(FluidContent.STILL_STRANGE_MATTER.get()), 500, transaction) == 500,
                    "Tank accepts strange matter");
            transaction.commit();
        }
        var assembler = (RocketAssemblerBlockEntity) level.getBlockEntity(assemblerPos);
        var preview = assembler.createPreview();
        test.assertTrue(preview != null, "An exposed coupling is valid assembled hardware");
        test.assertTrue(RocketDocking.ports(preview).size() == 1, "Unconnected coupling is a docking port");
        // Mounting blocks can wrap around an exposed coupling without making another segment.
        var mounting = List.of(enginePos.north(), enginePos.north().west(), enginePos.north().west(2), enginePos.west(2));
        mounting.forEach(pos -> level.setBlock(pos, Blocks.IRON_BLOCK.defaultBlockState(), 3));
        var wrapped = assembler.createPreview();
        test.assertTrue(wrapped != null && RocketDocking.ports(wrapped).size() == 1,
                "An exposed coupling touching the same segment on both sides remains a docking port");
        mounting.forEach(pos -> level.removeBlock(pos, false));
        test.assertTrue(preview.getDynamicSegments().values().stream().mapToLong(r -> r.availableRF).sum() == stored, "Capability faces do not multiply battery RF");
        test.assertTrue(energy.getAmountAsLong() == stored, "Assembly preview rolls resource probes back");
        test.assertTrue(tank.getAmountAsLong(0) == 500 && preview.getDynamicSegments().values().stream()
                .anyMatch(segment -> segment.strangeMatter == 500 && segment.fuel() == 0), "Strange matter is probed separately and rolled back");

        var pad = enginePos.south();
        test.assertTrue(preview.getLaunchPadCenter().equals(pad), "Launch metadata uses the connected pad centre, not the first scanned rocket block");
        var persisted = ActiveRocketData.CODEC.parse(JsonOps.INSTANCE, ActiveRocketData.CODEC.encodeStart(JsonOps.INSTANCE, preview).getOrThrow()).getOrThrow();
        test.assertTrue(persisted.getLaunchPadCenter().equals(pad), "Launch pad centre survives saved and network craft snapshots");
        for (var segment : preview.getStaticSegments().values())
            for (var block : segment.blocks())
                level.setBlock(preview.getLaunchPosition().offset(block.relativePos()), Blocks.AIR.defaultBlockState(), 3);
        var landing = RocketRecovery.landingPosition(level, preview, pad.getX(), pad.getZ());
        var centre = RocketRecovery.footprintCenter(preview);
        test.assertTrue(landing.getX() + centre.getX() == pad.getX() && landing.getZ() + centre.getZ() == pad.getZ(),
                "Landing places the craft centre at the selected pad coordinates despite its scan-origin offset");
        test.assertTrue(RocketRecovery.restore(level, preview, landing), "A returning craft fits onto its launch pad");
        test.succeed();
    }

    private static void launchAttachments(GameTestHelper test) {

        var level = test.getLevel();
        var pad = test.absolutePos(new BlockPos(2, 1, 2));
        var support = pad.above();
        var scanner = support.east();
        var antenna = support.above();
        var scannerState = SpaceAgeBlocks.SPACE_SCANNER.get().defaultBlockState()
                .setValue(BlockStateProperties.ATTACH_FACE, AttachFace.WALL)
                .setValue(BlockStateProperties.HORIZONTAL_FACING, Direction.EAST);
        var antennaState = SpaceAgeBlocks.ANTENNA.get().defaultBlockState();
        level.setBlockAndUpdate(pad, SpaceAgeBlocks.ROCKET_PAD.get().defaultBlockState());
        level.setBlockAndUpdate(support, Blocks.IRON_BLOCK.defaultBlockState());
        level.setBlockAndUpdate(scanner, scannerState);
        level.setBlockAndUpdate(antenna, antennaState);

        var scan = RocketStructureScan.scan(level, pad, false);
        test.assertTrue(scan.rocket() != null && scan.positions().equals(Set.of(support, scanner, antenna)),
                "The scan captures the support and both attachments");
        // Remove the support first to reproduce the drop regardless of the scan's set order.
        var positions = new LinkedHashSet<>(List.of(support, scanner, antenna));
        RocketStructureScan.removeBlocks(level, new RocketStructureScan.Result(scan.rocket(), positions, scan.issue()));

        test.assertTrue(positions.stream().allMatch(level::isEmptyBlock), "Launch clears the rocket footprint");
        test.assertTrue(level.getEntitiesOfClass(ItemEntity.class, new AABB(support).inflate(3)).isEmpty(),
                "Launch never drops hardware from the scanned rocket");
        test.assertTrue(RocketRecovery.restore(level, scan.rocket(), support), "Recovery restores the rocket");
        test.assertTrue(level.getBlockState(scanner) == scannerState && level.getBlockState(antenna) == antennaState,
                "The scanner and antenna stay aboard with their mounting states");
        test.succeed();
    }

    private static void assemblyIdentity(GameTestHelper test) {

        var level = test.getLevel();
        var assemblerPos = test.absolutePos(new BlockPos(2, 1, 1));
        level.setBlockAndUpdate(assemblerPos, SpaceAgeBlocks.ROCKET_ASSEMBLER.get().defaultBlockState()
                .setValue(BlockStateProperties.HORIZONTAL_FACING, Direction.NORTH));
        var pad = assemblerPos.south();
        for (int dx = -1; dx <= 2; dx++)
            level.setBlockAndUpdate(pad.offset(dx, 0, 0), SpaceAgeBlocks.ROCKET_PAD.get().defaultBlockState());
        var origin = pad.above();
        level.setBlockAndUpdate(origin, SpaceAgeBlocks.BASIC_BOOSTER_ROCKET.get().defaultBlockState());
        level.setBlockAndUpdate(origin.above(), Blocks.IRON_BLOCK.defaultBlockState());
        level.setBlockAndUpdate(origin.above().east(), SpaceAgeBlocks.ROCKET_COUPLING.get().defaultBlockState());
        var corePos = origin.above().east(2);
        level.setBlockAndUpdate(corePos, SpaceAgeBlocks.ION_BOOSTER_ROCKET.get().defaultBlockState());
        var assembler = (RocketAssemblerBlockEntity) level.getBlockEntity(assemblerPos);
        var initial = assembler.createPreview();
        test.assertTrue(initial != null && initial.getStaticSegments().size() == 2, "Two coupled segments are scanned");
        var refs = initial.getStaticSegments().values().stream().map(SegmentRef::of).collect(Collectors.toSet());
        test.assertTrue(refs.size() == 2, "The two sides of a coupling have distinct plan identities");

        var core = initial.getStaticSegments().values().stream().filter(segment -> segment.blocks().stream()
                .anyMatch(block -> block.state().is(SpaceAgeBlocks.ION_BOOSTER_ROCKET))).findFirst().orElseThrow();
        var booster = initial.getStaticSegments().values().stream().filter(segment -> !segment.segmentId().equals(core.segmentId())).findFirst().orElseThrow();
        var configs = List.of(new SegmentConfiguration(SegmentRef.of(core), "Core", false, List.of(2)),
                new SegmentConfiguration(SegmentRef.of(booster), "Booster", true, List.of(1)));
        var decouple = FlightPlanAction.create(ActionType.DECOUPLE).withSegments(List.of(SegmentRef.of(core), SegmentRef.of(booster)));
        var plan = FlightPlan.empty().withSegmentConfigurations(configs);
        plan = plan.withBranches(List.of(plan.root().withActions(List.of(decouple))));

        // Both edits used to change a lowest-block anchor.
        level.setBlockAndUpdate(corePos.below(), BlockContent.PORTABLE_ENERGY_STORAGE.get().defaultBlockState());
        level.setBlockAndUpdate(origin.west(), Blocks.IRON_BLOCK.defaultBlockState());
        var edited = assembler.createPreview();
        test.assertTrue(edited != null && edited.getLaunchPosition().equals(initial.getLaunchPosition()), "Ordinary edits keep the scan origin fixed");
        test.assertTrue(edited.getStaticSegments().values().stream().map(SegmentRef::of).collect(Collectors.toSet()).equals(refs),
                "Adding lower/leftmost blocks keeps both segment identities");
        var validation = RocketFlightPlanRules.inspect(plan, edited, List.of(), true, null);
        test.assertTrue(validation.valid(), "The edited craft accepts its unchanged configuration and separation program");
        var normalized = validation.plan();
        test.assertTrue(normalized.segmentConfigurations().containsAll(configs), "Names, booster flags and stages survive rescanning");
        test.assertTrue(normalized.root().actions().stream().anyMatch(action -> action.id().equals(decouple.id())), "Separation references survive rescanning");

        level.setBlockAndUpdate(origin.west().above(), Blocks.IRON_BLOCK.defaultBlockState());
        level.setBlockAndUpdate(origin, Blocks.AIR.defaultBlockState());
        var shifted = assembler.createPreview();
        test.assertTrue(shifted != null && shifted.getLaunchPosition().equals(initial.getLaunchPosition())
                        && shifted.getStaticSegments().values().stream().map(SegmentRef::of).collect(Collectors.toSet()).equals(refs),
                "Changing the first block above the pads keeps the origin and segment identities");

        var saved = ActiveRocketData.CODEC.encodeStart(JsonOps.INSTANCE, edited).getOrThrow();
        var restored = ActiveRocketData.CODEC.parse(JsonOps.INSTANCE, saved).getOrThrow();
        test.assertTrue(restored.getStaticSegments().values().stream().map(SegmentRef::of).collect(Collectors.toSet()).equals(refs),
                "Plan identities survive saving and network snapshots");
        var coreId = edited.getStaticSegments().values().stream().filter(segment -> SegmentRef.of(segment).equals(SegmentRef.of(core)))
                .findFirst().orElseThrow().segmentId();
        edited.getDynamicSegments().get(coreId).layout.put(corePos.below().subtract(origin).west(), Blocks.GLASS.defaultBlockState());
        test.assertTrue(SegmentRef.of(edited.getStaticSegments().get(coreId)).equals(SegmentRef.of(core)), "In-flight block production preserves identity");

        level.setBlockAndUpdate(origin.above().east(), Blocks.IRON_BLOCK.defaultBlockState());
        var merged = assembler.createPreview();
        test.assertTrue(merged != null && merged.getStaticSegments().size() == 1, "Removing a boundary merges the segments");
        test.assertTrue(merged.getStaticSegments().values().stream().map(SegmentRef::of).noneMatch(refs::contains),
                "A changed coupling boundary gets a new identity");
        test.assertTrue(!RocketFlightPlanRules.inspect(plan, merged, List.of(), true, null).valid(),
                "A stale separation program cannot be accepted after the boundary changes");

        var couplingPos = origin.above().east().subtract(initial.getLaunchPosition());
        var full = initial.couplingStates().get(couplingPos);
        test.assertTrue(full.getValue(RocketCouplingBlock.PART) == RocketCouplingBlock.Part.FULL, "An attached coupling has both halves");
        for (var segment : List.of(core, booster)) {
            var id = segment.segmentId();
            var other = segment.getConnectedSegments().iterator().next();
            var resources = initial.getDynamicSegments().get(id).copy();
            resources.removeConnection(other);
            var separated = new ActiveRocketData(Map.of(id, segment), Map.of(id, resources));
            var reloaded = ActiveRocketData.CODEC.parse(JsonOps.INSTANCE, ActiveRocketData.CODEC.encodeStart(JsonOps.INSTANCE, separated).getOrThrow()).getOrThrow();
            var landing = initial.getLaunchPosition().above(segment == core ? 8 : 12);
            test.assertTrue(RocketRecovery.restore(level, reloaded, landing), "The separated segment lands with its coupling");
            var landed = level.getBlockState(landing.offset(couplingPos));
            var expectedPart = segment == core ? RocketCouplingBlock.Part.NORTH : RocketCouplingBlock.Part.SOUTH;
            test.assertTrue(landed.is(SpaceAgeBlocks.ROCKET_COUPLING)
                            && landed.getValue(BlockStateProperties.FACING) == Direction.EAST
                            && landed.getValue(RocketCouplingBlock.PART) == expectedPart,
                    "The landed coupling keeps the plate facing its own segment");
        }
        test.succeed();
    }

    private static void recovery(GameTestHelper test) {

        var level = test.getLevel();
        var origin = test.absolutePos(new BlockPos(1, 2, 1));
        var id = UUID.randomUUID();
        var blocks = Set.of(new StaticRocketSegment.BlockData(BlockPos.ZERO, Blocks.CHEST.defaultBlockState()),
                new StaticRocketSegment.BlockData(new BlockPos(1, 0, 0), SpaceAgeBlocks.VACUUM_CRAFTER.get().defaultBlockState()),
                new StaticRocketSegment.BlockData(new BlockPos(2, 0, 0), BlockContent.PORTABLE_ENERGY_STORAGE.get().defaultBlockState()),
                new StaticRocketSegment.BlockData(new BlockPos(3, 0, 0), BlockContent.PORTABLE_TANK.get().defaultBlockState()));
        var segment = new StaticRocketSegment(id, blocks, Map.of(), 10, 0, 1_000_000, 10_000);
        var resources = new DynamicRocketSegment(8_000, 500_000, 5, Set.of());
        resources.crafters.put(new BlockPos(1, 0, 0), new RocketControllerState("Factory"));
        resources.layout.put(new BlockPos(4, 0, 0), Blocks.GOLD_BLOCK.defaultBlockState());
        blocks.forEach(b -> level.setBlock(origin.offset(b.relativePos()), Blocks.AIR.defaultBlockState(), 3));
        test.assertTrue(RocketRecovery.restore(level, new ActiveRocketData(Map.of(id, segment), Map.of(id, resources)), origin), "Recovery succeeds");
        var chest = (ChestBlockEntity) level.getBlockEntity(origin);
        test.assertTrue(chest.isEmpty(), "Ordinary inventories are fresh");
        var crafter = (VacuumCrafterBlockEntity) level.getBlockEntity(origin.offset(1, 0, 0));
        test.assertTrue(crafter.name().equals("Factory"), "Crafter name survives recovery");
        test.assertTrue(level.getCapability(Capabilities.Energy.BLOCK, origin.offset(1, 0, 0), null) == null, "Crafter has no RF storage capability");
        test.assertTrue(level.getBlockState(origin.offset(4, 0, 0)).is(Blocks.GOLD_BLOCK), "Physical products land as blocks");
        var energy = level.getCapability(Capabilities.Energy.BLOCK, origin.offset(2, 0, 0), null);
        test.assertTrue(energy != null && energy.getAmountAsLong() == 0, "Battery resets independently of aggregate launch RF");
        var fluid = level.getCapability(Capabilities.Fluid.BLOCK, origin.offset(3, 0, 0), null);
        test.assertTrue(fluid != null && fluid.getAmountAsLong(0) == 0, "Fuel tank resets independently of aggregate launch fuel");
        test.succeed();
    }

    private static void addonVacuumCrafting(GameTestHelper test) {

        var level = test.getLevel();
        var pad = test.absolutePos(new BlockPos(2, 1, 2));
        var support = pad.above();
        var cargo = support.above();
        var addon = cargo.west();
        level.setBlockAndUpdate(pad, SpaceAgeBlocks.ROCKET_PAD.get().defaultBlockState());
        level.setBlockAndUpdate(support, Blocks.IRON_BLOCK.defaultBlockState());
        level.setBlockAndUpdate(support.west(), Blocks.IRON_BLOCK.defaultBlockState());
        level.setBlockAndUpdate(cargo, SpaceAgeBlocks.CARGO.get().defaultBlockState());
        level.setBlockAndUpdate(cargo.above(), SpaceAgeBlocks.VACUUM_CRAFTER.get().defaultBlockState());
        level.setBlockAndUpdate(addon, BlockContent.MACHINE_SPEED_ADDON.get().defaultBlockState());
        level.setBlockAndUpdate(cargo.east(), SpaceAgeBlocks.STELLAR_CORE.get().defaultBlockState());

        var scan = RocketStructureScan.scan(level, pad, false);
        test.assertTrue(scan.rocket() != null, "A rocket can carry addons as cargo: " + scan.issue());
        RocketStructureScan.removeBlocks(level, scan);
        var rocket = scan.rocket();
        var module = RocketProcessingService.modules(rocket).getFirst();
        var pair = RocketLayout.pair(rocket, RocketLayout.controllers(rocket, false).getFirst());
        var recipes = level.recipeAccess().recipeMap().byType(SpaceAgeRecipes.VACUUM_CRAFTING.get());
        var issue = PhysicalCrafting.start(rocket, module, rocket, pair, recipes, rocket.getRocketId());
        test.assertTrue(issue.isEmpty(), "The addon recipe starts: " + issue);
        var machine = RocketProcessingService.controller(rocket, module);
        PhysicalCrafting.advance(machine, machine.nextJob().remaining(), ignored -> rocket);

        test.assertTrue(RocketRecovery.restore(level, rocket, support), "The rocket lands");
        test.assertTrue(level.getBlockState(addon).is(SpaceAgeBlocks.ASTRAL_SPEED_ADDON)
                && level.getBlockState(cargo.east()).is(SpaceAgeBlocks.ASTRAL_SPEED_ADDON), "Both astral addons land in the cargo cells");
        test.assertTrue(level.getEntitiesOfClass(ItemEntity.class, new AABB(cargo).inflate(3)).isEmpty(), "Landing never drops addons");
        test.succeed();
    }

    private static void visualReload(GameTestHelper test) {

        var level = test.getLevel();
        var server = level.getServer();
        var storage = server.overworld().getDataStorage();
        var original = storage.computeIfAbsent(RocketSimulationController.ActiveRocketSavedData.TYPE);
        var segmentId = UUID.randomUUID();
        var origin = test.absolutePos(new BlockPos(1, 2, 1));
        var segment = new StaticRocketSegment(segmentId, Set.of(new StaticRocketSegment.BlockData(BlockPos.ZERO,
                SpaceAgeBlocks.BASIC_BOOSTER_ROCKET.get().defaultBlockState())), Map.of(), 1, 1, 1000, 10000);
        var ascending = new ActiveRocketData(Map.of(segmentId, segment), Map.of(segmentId, new DynamicRocketSegment(10000, 1000, 1, Set.of())));
        var arrived = new ActiveRocketData(ascending.getStaticSegments(), MissionState.copyRocket(ascending).getDynamicSegments());
        var performance = RocketPerformanceCalculator.calculate(ascending);
        ascending.setFlight(new RocketFlight(level.dimension(), performance, origin, origin.above(1000), origin,
                0, level.getGameTime() + 100, -1, -1, null, -1, RocketAscent.launch(performance, 0)));
        arrived.setFlight(new RocketFlight(level.dimension(), performance, origin, origin.above(1000), origin,
                0, level.getGameTime() - 1, -1, -1, null, -1, RocketAscent.launch(performance, 0)));

        var json = ActiveRocketData.CODEC.listOf().encodeStart(JsonOps.INSTANCE, List.of(ascending, arrived)).getOrThrow();
        var loaded = RocketSimulationController.ActiveRocketSavedData.CODEC.parse(JsonOps.INSTANCE, json).getOrThrow();
        try {
            storage.set(RocketSimulationController.ActiveRocketSavedData.TYPE, loaded);
            RocketSimulationController.tick(server);
            var active = RocketSimulationController.getActiveRockets(level);
            test.assertTrue(active.size() == 1 && active.containsKey(ascending.getRocketId()), "Only the rocket still climbing keeps its visual");
            var savedAgain = RocketSimulationController.ActiveRocketSavedData.CODEC.encodeStart(JsonOps.INSTANCE, loaded).getOrThrow();
            test.assertTrue(savedAgain.getAsJsonArray().size() == 1, "Removed visual is not persisted again");
            test.succeed();
        } finally {
            storage.set(RocketSimulationController.ActiveRocketSavedData.TYPE, original);
        }
    }

    // Ground stations and planetary surveys

    private static void missionControlInitial(GameTestHelper test) {

        var level = test.getLevel();
        var pos = test.absolutePos(new BlockPos(1, 2, 1));
        level.setBlock(pos, SpaceAgeBlocks.MISSION_CONTROL.get().defaultBlockState(), 3);
        var player = FakePlayerFactory.get(level, new GameProfile(UUID.randomUUID(), "FleetWorldTest"));
        player.setPos(pos.getX() + .5, pos.getY() + .5, pos.getZ() + .5);
        var station = (GroundStationBlockEntity) level.getBlockEntity(pos);
        station.bindNetwork(SpaceSimulationSavedData.get(level.getServer()).join(player.getUUID(), player.getGameProfile().name(), null));
        var menu = new MissionControlMenu(1, player.getInventory(), pos);
        player.containerMenu = menu;
        var fleet = MissionNetworking.fleetPayload(player);
        test.assertTrue(fleet.fleet().isEmpty() && fleet.nodes().isEmpty(), "Fresh mission control has no fleet or powered antennas");
        test.assertTrue(fleet.network().equals(menu.network), "The first packet need not change antenna counts");
        menu.receiveFleet(fleet, level.getGameTime());
        test.assertTrue(menu.fleetRevision == 1 && !menu.fleetSnapshot.objects().isEmpty(), "Initial unpowered station receives a map and triggers its creation");
        var simulation = SpaceSimulationSavedData.getForPlayer(player);
        var categories = new FleetCategories();
        var id = categories.create("Relays");
        var craft = UUID.randomUUID();
        categories.assign(craft, id);
        var update = new FleetCategoryNetworking.UpdateCategories(simulation.id(), categories.saved());
        var buffer = new RegistryFriendlyByteBuf(Unpooled.buffer(), level.registryAccess(), ConnectionType.NEOFORGE);
        try {
            var codec = NetworkManager.getAutoCodec(FleetCategoryNetworking.UpdateCategories.class);
            codec.encode(buffer, update);
            update = (FleetCategoryNetworking.UpdateCategories) codec.decode(buffer);
        } finally {
            buffer.release();
        }
        test.assertTrue(FleetCategoryNetworking.update(player, update), "Valid menu saves categories to its player's world simulation");
        test.assertTrue(simulation.fleetCategories.category(craft, false).equals(id), "Server retains category assignments");
        test.assertTrue(!FleetCategoryNetworking.update(player,
                new FleetCategoryNetworking.UpdateCategories(UUID.randomUUID(), FleetCategories.Saved.EMPTY)), "A stale or foreign simulation cannot overwrite categories");
        test.assertTrue(SpaceSimulationSavedData.get(level.getServer()).getOrCreate(UUID.randomUUID()).fleetCategories.categories().size() == 2,
                "Another player starts with only the automatic categories");
        level.setBlock(pos.above(), SpaceAgeBlocks.ANTENNA.get().defaultBlockState(), 3);
        test.assertTrue(level.getBlockEntity(pos.above()) == null, "Antenna is a passive block without storage or a menu");
        test.assertTrue(level.getCapability(Capabilities.Energy.BLOCK, pos.above(), null) == null, "Antenna exposes no energy capability");

        test.runAfterDelay(21, () -> {
            test.assertTrue(station.connectedAntennas == 1, "An antenna on Mission Control works without any RF source");
            level.setBlock(pos, Blocks.AIR.defaultBlockState(), 3);
            test.assertTrue(!FleetCategoryNetworking.update(player,
                    new FleetCategoryNetworking.UpdateCategories(simulation.id(), categories.saved())), "A removed mission control cannot update categories");
            player.containerMenu = player.inventoryMenu;
            test.succeed();
        });
    }

    private static void stellarLighting(GameTestHelper test) {

        var level = test.getLevel();
        // Keep the test clear of other chunk tickets, with the crop at the first block of a chunk.
        var origin = test.absolutePos(BlockPos.ZERO).above(100);
        var core = origin.east(512 - (origin.getX() & 15));
        var target = core.east(64);
        var wall = core.east(24);
        var second = core.east(44);
        var block = SpaceAgeBlocks.STELLAR_CORE.get();
        var state = block.defaultBlockState();
        var forced = new LinkedHashSet<Integer>();
        for (int x = 0; x <= 64; x += 16) {
            int chunkX = core.east(x).getX() >> 4;
            if (level.setChunkForced(chunkX, core.getZ() >> 4, true)) forced.add(chunkX);
        }
        var path = BlockPos.betweenClosedStream(core.east(16), core.east(20)).map(BlockPos::immutable).toList();
        for (var pos : path) level.setBlockAndUpdate(pos.below(), Blocks.STONE.defaultBlockState());
        level.setBlockAndUpdate(target.below(), Blocks.FARMLAND.defaultBlockState());
        level.setBlockAndUpdate(target, Blocks.WHEAT.defaultBlockState());
        var stack = new ItemStack(block);
        for (var face : Direction.values()) {
            var placement = block.getStateForPlacement(new DirectionalPlaceContext(level, core, face.getOpposite(), stack, face));
            test.assertTrue(placement.getValue(BlockStateProperties.FACING) == face, "Core faces " + face);
        }
        level.setBlockAndUpdate(core.below(), Blocks.REDSTONE_BLOCK.defaultBlockState());
        var powered = block.getStateForPlacement(new DirectionalPlaceContext(level, core, Direction.DOWN, stack, Direction.UP));
        test.assertTrue(!powered.getValue(BlockStateProperties.LIT), "A core placed on redstone starts off");
        level.setBlockAndUpdate(core, powered);

        test.startSequence()
                .thenIdle(20)
                .thenExecute(() -> test.assertTrue(level.getBrightness(LightLayer.BLOCK, target) == 0, "Powered core stays dark"))
                .thenExecute(() -> level.removeBlock(core.below(), false))
                .thenWaitUntil(() -> test.assertTrue(level.getBrightness(LightLayer.BLOCK, target) == 15, "Core lights crops 64 blocks away"))
                .thenWaitUntil(() -> test.assertTrue(path.stream().allMatch(pos -> level.getBrightness(LightLayer.BLOCK, pos) >= 14),
                        "Light dips by at most one level along a flat row near the core"))
                .thenWaitUntil(() -> test.assertTrue(level.getBrightness(LightLayer.BLOCK, target.west()) == 14, "Light crosses the chunk border"))
                .thenExecute(() -> level.setBlockAndUpdate(core.below(), Blocks.REDSTONE_BLOCK.defaultBlockState()))
                .thenWaitUntil(() -> test.assertTrue(level.getBrightness(LightLayer.BLOCK, target) == 0
                        && level.getBrightness(LightLayer.BLOCK, core) == 0, "Redstone shuts off local and distant light"))
                .thenExecute(() -> level.removeBlock(core.below(), false))
                .thenWaitUntil(() -> test.assertTrue(level.getBrightness(LightLayer.BLOCK, target) == 15, "Removing power restores light"))
                .thenExecute(() -> level.setBlockAndUpdate(wall, Blocks.STONE.defaultBlockState()))
                .thenWaitUntil(() -> test.assertTrue(level.getBrightness(LightLayer.BLOCK, target) == 0, "A wall blocks the distant source"))
                .thenExecute(() -> level.removeBlock(wall, false))
                .thenWaitUntil(() -> test.assertTrue(level.getBrightness(LightLayer.BLOCK, target) == 15, "Removing the wall restores light"))
                .thenExecute(() -> level.setBlockAndUpdate(second, state))
                .thenExecute(() -> level.setBlockAndUpdate(wall, Blocks.STONE.defaultBlockState()))
                .thenIdle(20)
                .thenWaitUntil(() -> test.assertTrue(level.getBrightness(LightLayer.BLOCK, target) == 15, "Second core lights the shadow"))
                .thenExecute(() -> level.removeBlock(second, false))
                .thenWaitUntil(() -> test.assertTrue(level.getBrightness(LightLayer.BLOCK, target) == 0, "Shadow returns"))
                .thenExecute(() -> level.removeBlock(wall, false))
                .thenWaitUntil(() -> test.assertTrue(level.getBrightness(LightLayer.BLOCK, target) == 15, "The first core remains active"))
                .thenExecute(() -> {
                    for (int chunkX : forced) level.setChunkForced(chunkX, core.getZ() >> 4, false);
                })
                .thenWaitUntil(() -> test.assertTrue(level.getChunkSource().getChunkForLighting(target.getX() >> 4, target.getZ() >> 4) == null,
                        "The crop chunk unloads before the last core is removed"))
                .thenExecute(() -> level.removeBlock(core, false))
                .thenIdle(40)
                .thenExecute(() -> {
                    for (int chunkX : forced) level.setChunkForced(chunkX, core.getZ() >> 4, true);
                })
                .thenIdle(40)
                .thenWaitUntil(() -> test.assertTrue(level.getBrightness(LightLayer.BLOCK, target) == 0, "Removing both cores clears the light"))
                .thenWaitUntil(() -> test.assertTrue(level.getBrightness(LightLayer.BLOCK, target.west()) == 0, "The neighboring chunk is dark too"))
                .thenExecute(() -> {
                    test.assertTrue(level.getBlockState(target).is(Blocks.WHEAT), "The crop stays in place");
                    for (var pos : path) level.removeBlock(pos.below(), false);
                    level.removeBlock(target, false);
                    level.removeBlock(target.below(), false);
                    for (int chunkX : forced) level.setChunkForced(chunkX, core.getZ() >> 4, false);
                })
                .thenSucceed();
    }

    private static void spaceScannerMount(GameTestHelper test) {

        var level = test.getLevel();
        var pos = test.absolutePos(BlockPos.ZERO).above(3);
        var scanner = SpaceAgeBlocks.SPACE_SCANNER.get();
        var stack = new ItemStack(scanner);
        for (var support : Direction.values()) {
            var supportPos = pos.relative(support);
            level.setBlockAndUpdate(supportPos, Blocks.STONE.defaultBlockState());
            var state = scanner.getStateForPlacement(new DirectionalPlaceContext(level, pos, support, stack, support.getOpposite()));
            var face = support == Direction.DOWN ? AttachFace.FLOOR : support == Direction.UP ? AttachFace.CEILING : AttachFace.WALL;
            test.assertTrue(state != null && state.getValue(BlockStateProperties.ATTACH_FACE) == face, "Scanner mounts against " + support);
            if (face == AttachFace.WALL)
                test.assertTrue(state.getValue(BlockStateProperties.HORIZONTAL_FACING) == support.getOpposite(), "Scanner faces away from the wall");
            level.setBlockAndUpdate(pos, state);
            var shape = state.getShape(level, pos);
            test.assertTrue(scannerBaseAt(shape, support) && !scannerBaseAt(shape, support.getOpposite()),
                    "The scanner shape has its base against the support");
            test.assertTrue(level.getBlockEntity(pos) == null, "A mounted scanner is passive until launched");
            level.removeBlock(supportPos, false);
            test.assertTrue(level.getBlockState(pos).isAir(), "Removing the support detaches the scanner");
        }
        test.succeed();
    }

    private static boolean scannerBaseAt(VoxelShape shape, Direction support) {

        // Sample away from the mast and side posts so only the base touches the probe.
        var inset = support.getAxisDirection() == Direction.AxisDirection.POSITIVE ? .94 : .06;
        var x = support.getAxis() == Direction.Axis.X ? inset : .25;
        var y = support.getAxis() == Direction.Axis.Y ? inset : .25;
        var z = support.getAxis() == Direction.Axis.Z ? inset : .25;
        var probe = Shapes.box(x - .01, y - .01, z - .01, x + .01, y + .01, z + .01);
        return Shapes.joinIsNotEmpty(shape, probe, BooleanOp.AND);
    }

    private static void earthScan(GameTestHelper test) {

        var level = test.getLevel();
        var server = level.getServer();
        var center = test.absolutePos(BlockPos.ZERO);
        test.assertTrue(EarthScan.biomeIds(level).contains(Target.PLAINS.id()), "The picker gets plains from the flat world's biome source");
        var customBiome = new Target(OritechSpaceAge.id("test_biome"), true);
        var encodedBiome = Target.CODEC.encodeStart(JsonOps.INSTANCE, customBiome).getOrThrow();
        test.assertTrue(Target.CODEC.parse(JsonOps.INSTANCE, encodedBiome).getOrThrow().equals(customBiome),
                "Scan targets keep the biome's full registry ID");

        var biome = new EarthScan(center.getX(), center.getZ(), 64, Target.PLAINS);
        var survey = FlightPlanAction.create(ActionType.SCAN);
        survey = survey.withSettings(survey.settings().withEarthScan(Optional.of(biome)));
        var plan = FlightPlan.empty();
        plan = plan.withBranches(List.of(plan.root().withActions(List.of(survey, FlightPlanAction.create(ActionType.TRANSMIT_INFORMATION)))));

        var id = UUID.randomUUID();
        var scanner = new StaticRocketSegment.BlockData(BlockPos.ZERO, SpaceAgeBlocks.SPACE_SCANNER.get().defaultBlockState());
        var waypointCost = 704_400;
        var segment = new StaticRocketSegment(id, Set.of(scanner), Map.of(), 1, 0, waypointCost, 0);
        var energy = new DynamicRocketSegment(0, waypointCost, 0, Set.of());
        var rocket = new ActiveRocketData(Map.of(id, segment), Map.of(id, energy));
        var position = new MissionState.Position(-2_943_966, 44_794, 0, 0, UUID.randomUUID(),
                OrbitBand.SURFACE, -1, 1, FlightPlanAction.NO_TARGET, new SegmentRef(BlockPos.ZERO));
        var state = new MissionState(UUID.randomUUID(), rocket, plan, position, new SurveyKnowledge(), center);
        var system = new SpaceSimulation();
        var missions = new MissionSavedData();
        MissionController.step(server, missions, state, system, 1);
        test.assertTrue(energy.rf() == 0 && state.knowledge.earthReports().size() == 1, "The scan costs RF and saves a report onboard");
        test.assertTrue(system.earthKnowledge.earthReports().isEmpty(), "The report stays onboard until transmission");

        state.connected = true;
        MissionController.step(server, missions, state, system, 2);
        var report = system.earthKnowledge.earthReports().getFirst();
        test.assertTrue(state.knowledge.earthReports().isEmpty(), "Transmission delivers the stored report once");
        test.assertTrue(report.scan().radius() == 587, "The report uses the waypoint's actual altitude");
        test.assertTrue(report.position().filter(p -> p.getX() == center.getX() && p.getZ() == center.getZ()).isPresent(),
                "The flat test world has plains at the scan center");
        var saved = SurveyKnowledge.CODEC.encodeStart(JsonOps.INSTANCE, system.earthKnowledge).getOrThrow();
        test.assertTrue(SurveyKnowledge.CODEC.parse(JsonOps.INSTANCE, saved).getOrThrow().earthReports().equals(List.of(report)),
                "Delivered Earth reports survive a save round trip");

        var map = report.createMap(level);
        test.assertTrue(map.is(Items.FILLED_MAP) && map.has(DataComponents.MAP_DECORATIONS), "The exported map carries the survey marker");
        test.assertTrue(OritechSpaceAge.id("earth_survey_map").equals(map.get(DataComponents.ITEM_MODEL)),
                "The survey map uses the digital icon and keeps vanilla map behavior");

        var waterReport = new Report(UUID.randomUUID(), new EarthScan(0, 0, 64, Target.VILLAGE), Optional.of(BlockPos.ZERO),
                false, 2, "w".repeat(EarthScan.PREVIEW_SIZE * EarthScan.PREVIEW_SIZE));
        var waterMap = MapItem.getSavedData(waterReport.createMap(level), level);
        test.assertTrue(waterMap != null && waterMap.colors[64 * 128 + 64] == MapColor.WATER.getPackedId(MapColor.Brightness.NORMAL)
                        && waterMap.colors[0] == 0,
                "Exported maps use natural water colors and leave areas outside the scan blank");

        var structure = new EarthScan(center.getX(), center.getZ(), 64, EarthScan.Target.VILLAGE).run(level, 3);
        test.assertTrue(structure.position().filter(p -> Math.hypot(p.getX() - center.getX(), p.getZ() - center.getZ()) > 64).isEmpty(),
                "Structure reports never point outside the search radius");
        test.succeed();
    }

    // Decorative block placement

    private static void galleryLight(GameTestHelper test) {

        var level = test.getLevel();
        var pos = test.absolutePos(new BlockPos(2, 2, 2));
        var light = SpaceAgeBlocks.GALLERY_LIGHT.get();
        var item = new ItemStack(light);
        test.assertTrue(!item.isEmpty(), "Gallery light has a block item");
        for (var facing : Direction.Plane.HORIZONTAL) {
            var support = pos.relative(facing.getOpposite());
            level.setBlock(support, Blocks.STONE.defaultBlockState(), 3);
            var context = new DirectionalPlaceContext(level, pos, facing.getOpposite(), item, facing);
            var state = light.getStateForPlacement(context);
            test.assertTrue(state != null && state.getValue(BlockStateProperties.HORIZONTAL_FACING) == facing, "Light faces away from its wall");
            test.assertTrue(state.getLightEmission(level, pos) == 15, "Gallery light emits level 15");
            level.setBlock(pos, state, 3);
            test.assertTrue(state.getValue(GalleryLightBlock.CONNECTION) == Connection.SINGLE, "An isolated light is single");
            var left = pos.relative(facing.getClockWise());
            var right = pos.relative(facing.getCounterClockWise());
            level.setBlock(left.relative(facing.getOpposite()), Blocks.STONE.defaultBlockState(), 3);
            level.setBlock(right.relative(facing.getOpposite()), Blocks.STONE.defaultBlockState(), 3);
            level.setBlock(left, light.getStateForPlacement(new DirectionalPlaceContext(level, left, facing.getOpposite(), item, facing)), 3);
            test.assertTrue(level.getBlockState(left).getValue(GalleryLightBlock.CONNECTION) == Connection.LEFT
                    && level.getBlockState(pos).getValue(GalleryLightBlock.CONNECTION) == Connection.RIGHT, "A pair has left and right ends");
            level.setBlock(right, light.getStateForPlacement(new DirectionalPlaceContext(level, right, facing.getOpposite(), item, facing)), 3);
            test.assertTrue(level.getBlockState(pos).getValue(GalleryLightBlock.CONNECTION) == Connection.CENTER
                    && level.getBlockState(right).getValue(GalleryLightBlock.CONNECTION) == Connection.RIGHT, "Three lights have a seamless center");
            level.setBlock(left, Blocks.AIR.defaultBlockState(), 3);
            test.assertTrue(level.getBlockState(pos).getValue(GalleryLightBlock.CONNECTION) == Connection.LEFT, "Removing an end updates its neighbor");
            level.setBlock(right, Blocks.AIR.defaultBlockState(), 3);
            test.assertTrue(level.getBlockState(pos).getValue(GalleryLightBlock.CONNECTION) == Connection.SINGLE, "Removing both neighbors restores single");
            level.setBlock(left.relative(facing.getOpposite()), Blocks.AIR.defaultBlockState(), 3);
            level.setBlock(right.relative(facing.getOpposite()), Blocks.AIR.defaultBlockState(), 3);
            level.setBlock(support, Blocks.AIR.defaultBlockState(), 3);
            test.assertTrue(level.getBlockState(pos).isAir(), "Light drops when its wall is removed");
            test.assertTrue(light.getStateForPlacement(context) == null, "Light needs wall support");
        }
        for (var facing : List.of(Direction.UP, Direction.DOWN)) {
            var context = new DirectionalPlaceContext(level, pos, Direction.NORTH, item, facing);
            test.assertTrue(light.getStateForPlacement(context) == null, "Light cannot mount on floors or ceilings");
        }
        test.succeed();
    }
}
