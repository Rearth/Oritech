package rearth.oritech.spaceage.simulation.power;

import com.mojang.serialization.JsonOps;
import io.netty.buffer.Unpooled;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.world.level.block.Blocks;
import net.neoforged.neoforge.capabilities.Capabilities;
import net.neoforged.neoforge.network.connection.ConnectionType;
import rearth.oritech.api.networking.NetworkManager;
import rearth.oritech.init.BlockContent;
import rearth.oritech.spaceage.block.beam_aperture.BeamApertureBlockEntity;
import rearth.oritech.spaceage.block.beam_aperture.BeamApertureMenu.Snapshot;
import rearth.oritech.spaceage.init.SpaceAgeBlocks;
import rearth.oritech.spaceage.network.GroundBeamNetworking.Beams;
import rearth.oritech.spaceage.simulation.SpaceBalance;
import rearth.oritech.spaceage.simulation.SpaceObjects;
import rearth.oritech.spaceage.simulation.SpaceSimulation;
import rearth.oritech.spaceage.simulation.SpaceSimulation.ActionType;
import rearth.oritech.spaceage.simulation.SpaceSimulation.FlightPlan;
import rearth.oritech.spaceage.simulation.SpaceSimulation.FlightPlanAction;
import rearth.oritech.spaceage.simulation.SpaceSimulation.FlightPlanBranch;
import rearth.oritech.spaceage.simulation.SpaceSimulation.OrbitBand;
import rearth.oritech.spaceage.simulation.SpaceSimulation.SegmentRef;
import rearth.oritech.spaceage.simulation.flight.RocketFlightPathCalculator;
import rearth.oritech.spaceage.simulation.mission.MissionController;
import rearth.oritech.spaceage.simulation.mission.MissionSavedData;
import rearth.oritech.spaceage.simulation.mission.MissionState;
import rearth.oritech.spaceage.simulation.power.SpacePowerService.SurfaceBeam;
import rearth.oritech.spaceage.simulation.rocket.ActiveRocketData;
import rearth.oritech.spaceage.simulation.rocket.DynamicRocketSegment;
import rearth.oritech.spaceage.simulation.rocket.SpacecraftModel;
import rearth.oritech.spaceage.simulation.rocket.StaticRocketSegment;
import rearth.oritech.spaceage.simulation.service.RocketServiceSettings;
import rearth.oritech.spaceage.simulation.survey.SurveyKnowledge;

import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/**
 * Exercises solar hardware and orbital and ground beam delivery against the loaded game data.
 */
public final class SpacePowerGameTests {

    private SpacePowerGameTests() {
    }

    public static void power(GameTestHelper test) {

        var owner = UUID.randomUUID();
        distantBeamCollection(test, owner);
        solarCraftFlight(test, owner);
        orbitalBeamNetwork(test, owner);
        groundBeamReceiver(test, owner);

        // The largest receiver reaches into the neighbouring tests, so it must not stay behind.
        var origin = test.absolutePos(new BlockPos(3, 3, 3));
        for (var pos : BlockPos.betweenClosed(origin.offset(-5, 0, -5), origin.offset(5, 1, 5))) test.getLevel().removeBlock(pos, false);
        test.succeed();
    }

    private static void distantBeamCollection(GameTestHelper test, UUID owner) {

        var distantSource = beamStation(owner, -2_000_000, 100_000);
        var distantReceiver = beamStation(owner, -3_000_000, 0);
        beamProgram(distantSource, distantReceiver);
        var distantData = new MissionSavedData();
        distantData.craft.put(distantSource.rocket.getRocketId(), distantSource);
        distantData.craft.put(distantReceiver.rocket.getRocketId(), distantReceiver);
        powerTick(test, distantData);
        var expectedCollection = 40_000 * 9 / (4 * Math.pow(1_000_000d / (100_000 * 3), 2));
        test.assertTrue(Math.abs(distantReceiver.powerReport.incoming() - expectedCollection) < 1e-6,
                "Space receivers collect full aperture area divided by the square beam footprint");
        test.assertTrue(distantSource.powerReport.overflow() > 0, "Missed space power is accounted as harmless overflow");
    }

    private static void solarCraftFlight(GameTestHelper test, UUID owner) {

        var smallSolarCraft = beamStation(owner, -3_120_000, 50_000_000);
        var original = smallSolarCraft.rocket.getOriginalSegments().values().iterator().next();
        var solarBlocks = new HashSet<>(original.blocks());
        solarBlocks.add(new StaticRocketSegment.BlockData(new BlockPos(0, 3, 0), SpaceAgeBlocks.ION_BOOSTER_ROCKET.get().defaultBlockState()));
        var solarStructure = new StaticRocketSegment(original.segmentId(), solarBlocks, Map.of(), 100, 1, 50_000_000, 0);
        smallSolarCraft.rocket = new ActiveRocketData(smallSolarCraft.rocket.getRocketId(), Map.of(original.segmentId(), solarStructure),
                smallSolarCraft.rocket.getDynamicSegments(), null);
        smallSolarCraft.rocket.getDynamicSegments().values().iterator().next().rfCapacity = 50_000_000;
        test.assertTrue(smallSolarCraft.rocket.spacecraftModel() == SpacecraftModel.ORIGINAL
                        && smallSolarCraft.summary(0).rocket().spacecraftModel() == SpacecraftModel.ORIGINAL,
                "Solar hardware selects the original model even when Mission Control only receives a summary");
        smallSolarCraft.rocket.setModelChoice(SpacecraftModel.ALTERNATE);
        var appearance = ActiveRocketData.CODEC.encodeStart(JsonOps.INSTANCE, smallSolarCraft.rocket).getOrThrow();
        var restoredAppearance = ActiveRocketData.CODEC.parse(JsonOps.INSTANCE, appearance).getOrThrow();
        test.assertTrue(restoredAppearance.spacecraftModel() == SpacecraftModel.ALTERNATE,
                "A saved manual choice overrides the solar default");
        smallSolarCraft.rocket.setModelChoice(SpacecraftModel.AUTO);

        var solarAction = FlightPlanAction.create(ActionType.NAVIGATE_TO)
                .withTarget(SpaceSimulation.SUN_ID).withOrbit(OrbitBand.SOLAR);
        smallSolarCraft.plan = new FlightPlan(List.of(smallSolarCraft.plan.root().withActions(List.of(solarAction))), List.of());
        var solarSystem = new SpaceSimulation();
        var solarFlight = RocketFlightPathCalculator.calculateFrom(smallSolarCraft.rocket, solarSystem.createObjectData(),
                smallSolarCraft.plan, smallSolarCraft.position);
        test.assertTrue(solarFlight.paths().getFirst().terminalState() == RocketFlightPathCalculator.TerminalState.READY,
                "A single low-thrust ion engine with a real complete solar panel can enter the collector ring");
        var solarData = new MissionSavedData();
        solarData.craft.put(smallSolarCraft.rocket.getRocketId(), smallSolarCraft);
        MissionController.step(null, solarData, smallSolarCraft, solarSystem, 0);
        test.assertTrue(smallSolarCraft.transfer != null && smallSolarCraft.transfer.path.paths().getFirst().terminalState() == RocketFlightPathCalculator.TerminalState.READY
                        && smallSolarCraft.status.equals(MissionState.STATUS_IN_FLIGHT),
                "Live guidance uses the same zero-Sun-gravity transfer as the preview");
    }

    private static void orbitalBeamNetwork(GameTestHelper test, UUID owner) {

        var source = beamStation(owner, -3_070_000, 100_000);
        var reserveSource = beamStation(owner, -3_070_000, 100_000);
        var reserveTarget = beamStation(owner, -3_080_000, 0);
        reserveSource.rocket.getDynamicSegments().values().iterator().next().rfCapacity = 200_000;
        beamProgram(reserveSource, reserveTarget);
        var reserveAction = reserveSource.action();
        var reserveBranch = reserveSource.plan.root();
        reserveAction = reserveAction.withSettings(reserveAction.settings().withBeam(new RocketServiceSettings.Beam(20)));
        reserveSource.plan = new FlightPlan(List.of(new FlightPlanBranch(reserveBranch.id(), reserveBranch.parentSeparationAction(),
                List.of(reserveAction))), List.of());
        var reserveData = new MissionSavedData();
        reserveData.craft.put(reserveSource.rocket.getRocketId(), reserveSource);
        reserveData.craft.put(reserveTarget.rocket.getRocketId(), reserveTarget);
        powerTick(test, reserveData);
        test.assertTrue(Math.abs(reserveSource.rocket.getDynamicSegments().values().iterator().next().rf() - (60_000 + SolarPower.output(reserveSource))) < 1e-6, "Automatic beam sends the full aperture capacity");
        powerTick(test, reserveData);
        test.assertTrue(Math.abs(reserveSource.rocket.getDynamicSegments().values().iterator().next().rf() - 40_000) < 1e-6, "Automatic beam sends all remaining RF above reserve");
        powerTick(test, reserveData);
        test.assertTrue(Math.abs(reserveSource.powerReport.sent() - SolarPower.output(reserveSource)) < 1e-6
                && Math.abs(reserveSource.rocket.getDynamicSegments().values().iterator().next().rf() - 40_000) < 1e-6, "Beam preserves the configured reserve");

        var reservePool = reserveSource.rocket.getDynamicSegments().values().iterator().next();
        reservePool.receiveRF(reservePool.rfCapacity);
        reserveAction = reserveSource.action();
        reserveAction = reserveAction.withSettings(reserveAction.settings().withBeam(new RocketServiceSettings.Beam(100)));
        reserveSource.plan = new FlightPlan(List.of(new FlightPlanBranch(reserveBranch.id(), reserveBranch.parentSeparationAction(),
                List.of(reserveAction))), List.of());
        powerTick(test, reserveData);
        test.assertTrue(reserveSource.powerReport.sent() == 0 && reservePool.rf() == reservePool.rfCapacity,
                "A 100 percent reserve disables sending even when solar has surplus at a full battery");

        var relay = beamStation(owner, -3_080_000, 0);
        var sink = beamStation(owner, -3_090_000, 0);
        for (var plating : List.of(BlockContent.IRON_PLATING, BlockContent.CARBON_PLATING, BlockContent.NICKEL_PLATING, BlockContent.COPPER_REINFORCED_PLATING))
            test.assertTrue(plating.get().defaultBlockState().is(BeamAperture.FRAMES), "All full plating variants qualify as aperture skeleton");
        test.assertTrue(!BlockContent.MACHINE_FRAME.get().defaultBlockState().is(BeamAperture.FRAMES), "Machine frames are not aperture plating");
        test.assertTrue(source.rocket.powerHardware().solar() > 0, "Oritech panel and all required cores count via the solar data map");
        var solarCraft = beamStation(owner, 0, 0).rocket;
        var solarLayout = solarCraft.getDynamicSegments().values().iterator().next().layout;
        var lowerCore = new BlockPos(11, 0, 0);
        solarLayout.put(lowerCore, Blocks.AIR.defaultBlockState());
        test.assertTrue(solarCraft.powerHardware().solar() == 0, "Missing a lower core in the real rotated footprint rejects the panel");
        solarLayout.put(lowerCore, BlockContent.MACHINE_CORE_1.get().defaultBlockState());
        test.assertTrue(solarCraft.powerHardware().solar() == 128, "Restoring the real lower core makes the complete panel valid again");
        test.assertTrue(source.rocket.powerHardware().throughput() == 40_000, "Tagged cross and glass data map create an aperture");
        beamProgram(source, relay);
        beamProgram(relay, sink);

        var data = new MissionSavedData();
        for (var station : List.of(source, relay, sink)) data.craft.put(station.rocket.getRocketId(), station);
        powerTick(test, data);
        test.assertTrue(Math.abs(sink.rocket.getDynamicSegments().values().iterator().next().rf() - SolarPower.output(sink)) < 1e-6, "Relay cannot forward power received in this tick");
        test.assertTrue(relay.rocket.getDynamicSegments().values().iterator().next().rf() > 0, "Relay receives while sending");
        powerTick(test, data);
        test.assertTrue(sink.rocket.getDynamicSegments().values().iterator().next().rf() > SolarPower.output(sink) * 2, "Buffered power reaches next hop on next tick");
        var stored = data.craft.values().stream().flatMap(m -> m.rocket.getDynamicSegments().values().stream()).mapToDouble(DynamicRocketSegment::rf).sum();
        var generated = 2 * (SolarPower.output(source) + SolarPower.output(relay) + SolarPower.output(sink));
        test.assertTrue(stored <= 100_000 + generated + 1e-6, "Lossless links conserve stored RF plus actual solar generation");

        beamProgram(sink, source);
        var saved = MissionSavedData.CODEC.encodeStart(JsonOps.INSTANCE, data).getOrThrow();
        data = MissionSavedData.CODEC.parse(JsonOps.INSTANCE, saved).getOrThrow();
        var initial = stored;
        for (int tick = 0; tick < 100; tick++) powerTick(test, data);
        var afterCycle = data.craft.values().stream().flatMap(m -> m.rocket.getDynamicSegments().values().stream()).mapToDouble(DynamicRocketSegment::rf).sum();
        var cycleGeneration = 100 * data.craft.values().stream().mapToDouble(SolarPower::output).sum();
        test.assertTrue(afterCycle >= 0 && afterCycle <= initial + cycleGeneration + 1e-6,
                "Reloaded cyclic links conserve energy including their solar generation");

        source = data.craft.get(source.rocket.getRocketId());
        relay = data.craft.get(relay.rocket.getRocketId());
        var receiverResources = relay.rocket.getDynamicSegments().values().iterator().next();
        receiverResources.receiveRF(receiverResources.rfCapacity);
        beamProgram(source, relay);
        relay.plan = FlightPlan.empty();
        source.rocket.getDynamicSegments().values().iterator().next().receiveRF(10_000);
        powerTick(test, data);
        test.assertTrue(source.powerReport.overflow() > 0 && source.powerReport.accepted() == 0, "Full spacecraft discard incident overflow without refund");
    }

    private static void groundBeamReceiver(GameTestHelper test, UUID owner) {

        var origin = test.absolutePos(new BlockPos(3, 3, 3));
        var level = test.getLevel();
        level.setBlockAndUpdate(origin, SpaceAgeBlocks.BEAM_APERTURE.get().defaultBlockState());
        for (int dx = -1; dx <= 1; dx++)
            for (int dz = -1; dz <= 1; dz++)
                if (dx != 0 || dz != 0) level.setBlockAndUpdate(origin.offset(dx, 0, dz),
                        (dx == 0 || dz == 0 ? BlockContent.IRON_PLATING.get() : Blocks.GLASS).defaultBlockState());
        var receiver = (BeamApertureBlockEntity) level.getBlockEntity(origin);
        receiver.tick();
        test.assertTrue(receiver.array().valid(), "Physical receiver uses the same array validation");
        test.assertTrue(level.getCapability(Capabilities.Energy.BLOCK, origin, null) != null, "Ground receiver exposes RF capability");

        var heat = SurfaceBeamData.get(level);
        var reception = heat.deliver(level, origin.getX(), origin.getZ(), 4, 100_000);
        var accepted = reception.accepted();
        test.assertTrue(reception.missed() > 0 && reception.capacityLoss() == 0 && reception.storageLoss() < 1,
                "Aperture coverage loss is distinct from saturation; whole-RF rounding is less than one RF");
        heat.tick(level);
        var limited = heat.deliver(level, origin.getX(), origin.getZ(), 4, 1_000_000);
        test.assertTrue(limited.capacityLoss() > 0 && limited.storageLoss() < 1 && limited.accepted() == 40_000,
                "Aperture throughput rejection is reported separately from missed glass and free buffer");
        var overlap = heat.deliver(level, origin.getX(), origin.getZ(), 4, 100_000);
        test.assertTrue(overlap.capacityLoss() == overlap.collected() && overlap.accepted() == 0,
                "Multiple beams share a receiver's world-tick intake capacity");
        heat.tick(level);
        test.assertTrue(accepted > 0 && accepted < 100_000, "Receiver intercepts its share of the footprint");
        test.assertTrue(accepted == (long) (100_000 * 9 / (4d * 16)),
                "Ground receivers use the same collecting fraction, including the physical controller and plating cross");
        test.assertTrue(heat.temperature(origin) > 0, "Unaccepted surface energy heats the chunk");

        var pulse = beamStation(owner, -3_070_000, 1000);
        pulse.rocket.getDynamicSegments().values().iterator().next().layout.put(new BlockPos(10, 0, 0), Blocks.AIR.defaultBlockState());
        var pulseAction = FlightPlanAction.create(ActionType.BEAM_POWER)
                .withTarget(SpaceObjects.EARTH_ID).withLanding(origin.getX(), origin.getZ(), 0, 0);
        pulseAction = pulseAction.withSettings(pulseAction.settings().withBeam(new RocketServiceSettings.Beam(0)));
        pulse.plan = new FlightPlan(List.of(new FlightPlanBranch(UUID.randomUUID(),
                FlightPlanBranch.NO_PARENT, List.of(pulseAction))), List.of());
        var pulseData = new MissionSavedData();
        pulseData.craft.put(pulse.rocket.getRocketId(), pulse);
        pulseData.power.update(level.getServer(), pulseData, 0);
        pulseData.power.advance(1);
        test.assertTrue(pulse.rocket.getDynamicSegments().values().iterator().next().rf() == 0, "Analytic ground pulse drains its finite battery");
        var beforePulse = receiver.energy.energy;
        pulseData.power.surface(level.getServer());
        test.assertTrue(receiver.energy.energy - beforePulse == (long) (1000 * 9 / (4d * 16)),
                "A pulse ending between world ticks is delivered exactly once, even when current sending is zero");
        pulseData.power.surface(level.getServer());
        test.assertTrue(receiver.energy.energy - beforePulse == (long) (1000 * 9 / (4d * 16)), "Physical delivery cannot replay a settled pulse");

        var beforeHeat = heat.temperature(origin);
        var heatSaved = SurfaceBeamData.CODEC.encodeStart(JsonOps.INSTANCE, heat).getOrThrow();
        var restoredHeat = SurfaceBeamData.CODEC.parse(JsonOps.INSTANCE, heatSaved).getOrThrow();
        test.assertTrue(Math.abs(beforeHeat - restoredHeat.temperature(origin)) < 1e-8, "Surface heat persists independently of receiver blocks");

        receiver.energy.energy = receiver.energy.capacity;
        heat.tick(level);
        var fullReception = heat.deliver(level, origin.getX(), origin.getZ(), 4, 100_000);
        test.assertTrue(fullReception.accepted() == 0 && fullReception.storageLoss() > 0 && fullReception.capacityLoss() == 0,
                "Full buffers report storage rejection, not aperture saturation");
        test.assertTrue(heat.temperature(origin) > beforeHeat, "Overlapping fixed-output deliveries add heat");

        level.setBlockAndUpdate(origin.above(), BlockContent.PORTABLE_ENERGY_STORAGE.get().defaultBlockState());
        var groundStorage = level.getCapability(Capabilities.Energy.BLOCK, origin.above(), null);
        receiver.tick();
        test.assertTrue(groundStorage != null && groundStorage.getAmountAsLong() > 0, "Receiver exports to adjacent RF infrastructure");
        for (int tick = 0; tick < 20; tick++) receiver.tick();
        var dashboard = receiver.snapshot();
        test.assertTrue(dashboard.blocks().size() == 9 && dashboard.width() == 3 && dashboard.area() == 9,
                "Receiver dashboard includes the controller, plating and glass");
        test.assertTrue(dashboard.received() > 0 && dashboard.exported() > 0 && dashboard.heat() == heat.temperature(origin),
                "Dashboard reports actual accepted RF, output and ground heat");

        var buffer = new RegistryFriendlyByteBuf(Unpooled.buffer(), level.registryAccess(), ConnectionType.NEOFORGE);
        try {
            Snapshot.STREAM_CODEC.encode(buffer, dashboard);
            test.assertTrue(dashboard.equals(Snapshot.STREAM_CODEC.decode(buffer)), "Receiver dashboard survives network encoding");
            var beams = new Beams(List.of(new SurfaceBeam(origin, 4), new SurfaceBeam(origin.offset(10, 0, 10), 37.25)));
            var beamCodec = NetworkManager.getAutoCodec(Beams.class);
            beamCodec.encode(buffer, beams);
            test.assertTrue(beams.equals(beamCodec.decode(buffer)), "Beam snapshots preserve target positions and full footprint radii");
        } finally {
            buffer.release();
        }

        level.setBlockAndUpdate(origin.offset(1, 0, 1), Blocks.AIR.defaultBlockState());
        var incomplete = receiver.snapshot();
        test.assertTrue(incomplete.defect().isPresent() && incomplete.blocks().size() == 8,
                "Incomplete receiver retains its construction preview and identifies the missing cell");
        var upgraded = beamStation(owner, 0, 0).rocket;
        var layout = upgraded.getDynamicSegments().values().iterator().next().layout;
        for (var material : Map.of(Blocks.GLASS, 40_000d, BlockContent.INDUSTRIAL_GLASS.get(), 50_000d,
                SpaceAgeBlocks.CRYSTAL_GLASS.get(), 160_000d).entrySet()) {
            for (int dx : List.of(-1, 1)) {
                for (int dz : List.of(-1, 1)) {
                    var cell = new BlockPos(dx, 0, dz);
                    level.setBlockAndUpdate(origin.offset(cell), material.getKey().defaultBlockState());
                    layout.put(cell, material.getKey().defaultBlockState());
                }
            }
            test.assertTrue(receiver.snapshot().quality() * SpaceBalance.BEAM_RF_PER_GLASS == material.getValue(),
                    "Physical receiver uses loaded glass qualities from the data map");
            test.assertTrue(upgraded.powerHardware().throughput() == material.getValue(),
                    "Spacecraft use the same glass upgrades and invalidate cached hardware");
            test.assertTrue(upgraded.powerHardware().area() == 9, "Glass upgrades change capacity, not collecting area");
            test.assertTrue(receiver.array().focus() == 3 && upgraded.powerHardware().focus() == 3,
                    "Glass upgrades preserve the focus advantage of larger arrays");
        }

        // The reported 11x11 receiver contains this beam; its controller and cross must collect too.
        for (int dx = -5; dx <= 5; dx++)
            for (int dz = -5; dz <= 5; dz++)
                if (dx != 0 || dz != 0) level.setBlockAndUpdate(origin.offset(dx, 0, dz),
                        (dx == 0 || dz == 0 ? BlockContent.IRON_PLATING.get() : SpaceAgeBlocks.CRYSTAL_GLASS.get()).defaultBlockState());
        receiver.energy.energy = 0;
        receiver.snapshot();
        heat.tick(level);
        var reported = heat.deliver(level, origin.getX(), origin.getZ(), 4, 975);
        test.assertTrue(reported.accepted() == 975 && reported.coverage() == 1,
                "A square beam with half-width four inside the 11x11 aperture has 100% coverage and accepts all 975 RF");
        test.assertTrue(reported.capacityLoss() == 0 && reported.storageLoss() == 0 && reported.missed() == 0,
                "A contained beam loses no RF on its controller, plating or partial edge cells");
        surfaceClockRegression(test, owner, receiver, origin);
        test.assertTrue(!SurfaceBeamData.loaded(level, 30_000_000, 30_000_000, 4), "Unloaded footprints suspend delivery");
    }

    private static void surfaceClockRegression(GameTestHelper test, UUID owner, BeamApertureBlockEntity receiver, BlockPos origin) {

        var server = test.getLevel().getServer();
        var heat = SurfaceBeamData.get(test.getLevel());
        for (var speed : List.of(1, 5, 10)) {
            var source = beamStation(owner, -3_070_000, 0);
            var action = FlightPlanAction.create(ActionType.BEAM_POWER).withTarget(SpaceObjects.EARTH_ID)
                    .withLanding(origin.getX(), origin.getZ(), 0, 0);
            action = action.withSettings(action.settings().withBeam(new RocketServiceSettings.Beam(0)));
            source.plan = new FlightPlan(List.of(source.plan.root().withActions(List.of(action))), List.of());
            var data = new MissionSavedData();
            data.debugSpeed = speed;
            data.craft.put(source.rocket.getRocketId(), source);
            var start = 100_000d;
            data.power.update(server, data, start);
            receiver.energy.energy = 0;
            heat.tick(test.getLevel());
            data.power.surface(server);
            test.assertTrue(receiver.energy.energy == 0, "A new ground link cannot deliver historical simulation time");
            data.power.advance(start + 1 + speed);
            data.power.surface(server);
            for (int tick = 1; tick <= 25; tick++) {
                receiver.energy.energy = 0;
                heat.tick(test.getLevel());
                data.power.advance(start + 1 + (tick + 1) * speed);
                var sent = source.powerReport.perWorldTick(speed).sent();
                data.power.surface(server);
                var received = receiver.energy.energy;
                var report = source.powerReport.perWorldTick(speed);
                test.assertTrue(received == (long) sent && Math.abs(report.outgoing().accepted() - received) < 1e-6,
                        "At " + speed + "x the sender's world-tick rates match actual lossless receiver insertion");
                test.assertTrue(source.rocket.getDynamicSegments().values().iterator().next().rf() < 1e-5,
                        "Solar forwarding neither borrows battery RF nor duplicates energy");
                data.power.surface(server);
                test.assertTrue(receiver.energy.energy == received, "World delivery cannot replay an accumulated interval");
            }
            // A finite battery pulse must be delivered even when it ends before this world tick's last substep.
            source.rocket.getDynamicSegments().values().iterator().next().layout.put(new BlockPos(10, 0, 0), Blocks.AIR.defaultBlockState());
            source.rocket.getDynamicSegments().values().iterator().next().receiveRF(1000);
            data.power.update(server, data, start + 1 + 26 * speed);
            receiver.energy.energy = 0;
            heat.tick(test.getLevel());
            data.power.advance(start + 1 + 27 * speed);
            data.power.surface(server);
            test.assertTrue(receiver.energy.energy == 1000, "At " + speed + "x a complete finite battery pulse arrives losslessly: " + receiver.energy.energy);
            test.assertTrue(source.rocket.getDynamicSegments().values().iterator().next().rf() < 1e-6,
                    "The finite pulse spends exactly the battery RF delivered to Earth");
            data.power.surface(server);
            test.assertTrue(receiver.energy.energy == 1000, "An ended pulse is delivered once");
        }
    }

    // The orbital fixture uses the same aperture, plating, and solar cores as a built craft.

    private static MissionState beamStation(UUID owner, double x, long rf) {

        var id = UUID.randomUUID();
        var blocks = new HashSet<StaticRocketSegment.BlockData>();
        blocks.add(new StaticRocketSegment.BlockData(BlockPos.ZERO, SpaceAgeBlocks.BEAM_APERTURE.get().defaultBlockState()));
        for (int dx = -1; dx <= 1; dx++)
            for (int dz = -1; dz <= 1; dz++)
                if (dx != 0 || dz != 0) blocks.add(new StaticRocketSegment.BlockData(new BlockPos(dx, 0, dz),
                        (dx == 0 || dz == 0 ? BlockContent.IRON_PLATING.get() : Blocks.GLASS).defaultBlockState()));
        var panel = new BlockPos(10, 0, 0);
        blocks.add(new StaticRocketSegment.BlockData(panel, BlockContent.BIG_SOLAR_PANEL.get().defaultBlockState()));
        for (int dx = -1; dx <= 1; dx++) {
            for (int dz = -1; dz <= 1; dz++) {
                blocks.add(new StaticRocketSegment.BlockData(panel.offset(dx, 1, dz), BlockContent.MACHINE_CORE_1.get().defaultBlockState()));
                if (dx != 0)
                    blocks.add(new StaticRocketSegment.BlockData(panel.offset(dx, 0, dz), BlockContent.MACHINE_CORE_1.get().defaultBlockState()));
            }
        }
        var structure = new StaticRocketSegment(id, blocks, Map.of(), 100, 0, rf, 0);
        var resources = new DynamicRocketSegment(0, rf, 0, Set.of());
        resources.rfCapacity = 2_000_000;
        var rocket = new ActiveRocketData(Map.of(id, structure), Map.of(id, resources));
        return new MissionState(owner, rocket, FlightPlan.empty(), new MissionState.Position(x, 0, 0, 0, SpaceObjects.EARTH_ID,
                OrbitBand.LOW, -1, 1, FlightPlanAction.NO_TARGET, SegmentRef.of(structure)),
                new SurveyKnowledge(), BlockPos.ZERO);
    }

    private static void beamProgram(MissionState source, MissionState target) {

        var action = FlightPlanAction.create(ActionType.BEAM_POWER).withTarget(target.rocket.getRocketId());
        action = action.withSettings(action.settings().withBeam(new RocketServiceSettings.Beam(0)));
        source.plan = new FlightPlan(List.of(new FlightPlanBranch(UUID.randomUUID(), FlightPlanBranch.NO_PARENT, List.of(action))), List.of());
    }

    private static void powerTick(GameTestHelper test, MissionSavedData data) {

        data.power.update(test.getLevel().getServer(), data, data.extraTicks);
        data.power.advance(++data.extraTicks);
    }
}
