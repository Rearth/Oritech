package rearth.oritech.spaceage.simulation.mission;

import com.mojang.serialization.JsonOps;
import net.minecraft.core.BlockPos;
import net.minecraft.core.GlobalPos;
import net.minecraft.world.level.Level;
import org.junit.jupiter.api.Test;
import rearth.oritech.spaceage.init.SpaceAgeBlocks;
import rearth.oritech.spaceage.simulation.SpaceBalance;
import rearth.oritech.spaceage.simulation.SpaceObjects;
import rearth.oritech.spaceage.simulation.SpaceSimulation;
import rearth.oritech.spaceage.simulation.SpaceSimulation.ActionAddon;
import rearth.oritech.spaceage.simulation.SpaceSimulation.ActionAddonType;
import rearth.oritech.spaceage.simulation.SpaceSimulation.ActionType;
import rearth.oritech.spaceage.simulation.SpaceSimulation.FlightPlan;
import rearth.oritech.spaceage.simulation.SpaceSimulation.FlightPlanAction;
import rearth.oritech.spaceage.simulation.SpaceSimulation.OrbitBand;
import rearth.oritech.spaceage.simulation.SpaceSimulation.SegmentRef;
import rearth.oritech.spaceage.simulation.SpaceSimulationSavedData;
import rearth.oritech.spaceage.simulation.power.SpacePowerHardware;
import rearth.oritech.spaceage.simulation.rocket.ActiveRocketData;
import rearth.oritech.spaceage.simulation.rocket.DynamicRocketSegment;
import rearth.oritech.spaceage.simulation.rocket.StaticRocketSegment;
import rearth.oritech.spaceage.simulation.survey.SurveyKnowledge;

import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class MissionScheduleTest {

    private final UUID owner = UUID.randomUUID();
    private final MissionSavedData data = new MissionSavedData();
    private final SpaceSimulationSavedData systems = new SpaceSimulationSavedData();
    private final FlightPlanAction maintain = FlightPlanAction.create(ActionType.MAINTAIN_POSITION);

    private MissionState satellite(int slot, long rf, double generation, FlightPlanAction... actions) {

        var id = UUID.randomUUID();
        var segment = new StaticRocketSegment(id, Set.of(
                new StaticRocketSegment.BlockData(BlockPos.ZERO, SpaceAgeBlocks.ANTENNA.get().defaultBlockState()),
                new StaticRocketSegment.BlockData(BlockPos.ZERO.above(), SpaceAgeBlocks.BASIC_BOOSTER_ROCKET.get().defaultBlockState())),
                Map.of(), 25, 1, rf, 20_000);
        var resources = new DynamicRocketSegment(20_000, rf, 1_000, Set.of(), Map.of(), 20_000, rf);
        var rocket = new ActiveRocketData(Map.of(id, segment), Map.of(id, resources)) {
            @Override
            public SpacePowerHardware powerHardware() {

                super.powerHardware();
                return new SpacePowerHardware(generation, 100, 3, 9);
            }
        };
        var plan = FlightPlan.empty();
        var state = new MissionState(owner, rocket, plan.withBranches(List.of(plan.root().withActions(List.of(actions)))),
                new MissionState.Position(-3_130_000, 0, 0, 0, SpaceObjects.EARTH_ID, OrbitBand.LOW, slot, 1,
                        FlightPlanAction.NO_TARGET, SegmentRef.of(segment)), new SurveyKnowledge(), BlockPos.ZERO);
        data.add(state);
        return state;
    }

    private void tick(int first, int last) {

        for (int tick = first; tick <= last; tick++) data.schedule.tick(null, systems, tick);
    }

    @Test
    void stableConstellationSleepsAndDoesNotExchangeSurveys() {

        var station = GlobalPos.of(Level.OVERWORLD, BlockPos.ZERO);
        data.communications.station(station, owner, 1);
        var observer = satellite(0, 1000, 100, maintain);
        var neighbor = satellite(1, 1000, 100, maintain);
        for (int slot = 2; slot < SpaceBalance.slots(OrbitBand.LOW); slot++) satellite(slot, 1000, 100, maintain);
        var asteroid = systems.getOrCreate(owner).truth().stream().filter(o -> o.type() == SpaceObjects.ObjectType.ASTEROID).findFirst().orElseThrow();
        observer.knowledge.scan(List.of(asteroid), 0, asteroid.x(), asteroid.y(), 1);
        assertTrue(observer.knowledge.precise(asteroid.id()));
        tick(1, 1);
        var revisions = data.power.revisions();
        tick(2, 10_000);
        assertEquals(revisions, data.power.revisions());
        assertEquals(1, observer.lastStep);
        assertEquals(Long.MAX_VALUE, observer.nextStep);
        assertEquals(10_000, observer.actionTicks());
        assertFalse(observer.needsTelemetry(20));
        assertNull(neighbor.knowledge.contact(asteroid.id()));
        assertNull(systems.getOrCreate(owner).earthKnowledge.contact(asteroid.id()));
        assertTrue(observer.canUpdateMission());
        data.communications.station(station, null, 0);
        assertFalse(observer.canUpdateMission());
        data.communications.station(station, owner, 1);
        data.deleteCrafts(owner, List.of(neighbor.rocket.getRocketId()));
        assertFalse(data.communications.network(owner).lowComplete());
        assertFalse(observer.canUpdateMission());
    }

    @Test
    void fullSolarSwarmKeepsBeamingWithoutPeriodicMissionOrPowerWork() {

        var receiver = satellite(-1, 1000, 100, maintain);
        var beam = FlightPlanAction.create(ActionType.BEAM_POWER).withTarget(receiver.rocket.getRocketId());
        var slots = SpaceBalance.slots(SpaceSimulation.SUN_ID, OrbitBand.SOLAR);
        for (int slot = 0; slot < slots; slot++) {
            var source = satellite(slot, 1000, 100, beam);
            var angle = slot * 2 * Math.PI / slots;
            source.position = source.position.placed(Math.cos(angle) * SpaceBalance.SOLAR_MIN_DISTANCE,
                    Math.sin(angle) * SpaceBalance.SOLAR_MIN_DISTANCE, 0, 0, SpaceSimulation.SUN_ID, OrbitBand.SOLAR, slot);
        }
        tick(1, 2);
        var revisions = data.power.revisions();
        tick(3, 10_000);
        assertEquals(revisions, data.power.revisions());
        assertEquals(slots, data.craft.values().stream().filter(c -> c.powerReport.sent() > 0).count());
        for (var craft : data.craft.values()) {
            assertEquals(1, craft.lastStep);
            assertEquals(Long.MAX_VALUE, craft.nextStep);
            assertEquals(10_000, craft.actionTicks());
        }
    }

    @Test
    void batteryBoundaryUpdatesOnlyTheAffectedFleetEntry() {

        var stable = satellite(0, 1000, 100, maintain);
        var charging = satellite(1, 1000, 100, maintain);
        var battery = charging.rocket.getDynamicSegments().values().iterator().next();
        battery.spendRF(800);
        tick(1, 5);
        assertTrue(charging.needsTelemetry(4));
        tick(6, 15);
        assertEquals(1000, battery.rf(), 1e-6);
        assertEquals(1, charging.lastStep);
        assertTrue(charging.needsTelemetry(5));
        assertFalse(stable.needsTelemetry(5));
        assertFalse(charging.needsTelemetry(15));
    }

    @Test
    void radioDrainWakesAtTheActualLowRfThresholdAndBrownout() {

        var threshold = maintain.withAddons(List.of(ActionAddon.create(ActionAddonType.LOW_RF).withValue(50)));
        var craft = satellite(0, 1000, 0, threshold);
        var other = satellite(1, 710, 0, maintain);
        tick(1, 49);
        assertEquals(1, craft.lastStep);
        assertEquals(50, craft.nextStep);
        tick(50, 50);
        assertNull(craft.action());
        assertEquals(500, craft.rocket.getDynamicSegments().values().iterator().next().rf(), 1e-6);
        tick(51, 70);
        assertEquals(1, data.communications.network(owner).lowSlots());
        tick(71, 71);
        assertNull(other.action());
        assertEquals(0, data.communications.network(owner).lowSlots());
    }

    @Test
    void upkeepAndDurationRemainOnTheirOriginalTicksAfterSave() {

        var timed = maintain.withAddons(List.of(ActionAddon.create(ActionAddonType.DURATION).withValue(12)));
        var craft = satellite(0, 100_000, 0, timed);
        tick(1, 123);
        var saved = MissionSavedData.CODEC.encodeStart(JsonOps.INSTANCE, data).getOrThrow();
        var restored = MissionSavedData.CODEC.parse(JsonOps.INSTANCE, saved).getOrThrow();
        var loaded = restored.craft.get(craft.rocket.getRocketId());
        var resources = loaded.rocket.getDynamicSegments().values().iterator().next();
        for (int tick = 124; tick < 200; tick++) restored.schedule.tick(null, systems, tick);
        assertEquals(199, loaded.actionTicks());
        assertEquals(20_000, resources.fuel());
        restored.schedule.tick(null, systems, 200);
        assertTrue(resources.fuel() < 20_000);
        for (int tick = 201; tick <= 240; tick++) restored.schedule.tick(null, systems, tick);
        assertEquals(240, loaded.actionTicks());
        restored.schedule.tick(null, systems, 241);
        assertNull(loaded.action());
    }

    @Test
    void parkedTransmitterSleepsUntilGroundCoverageChanges() {

        var transmit = FlightPlanAction.create(ActionType.TRANSMIT_INFORMATION);
        var craft = satellite(-1, 1000, 100, transmit);
        var p = craft.position;
        craft.position = p.placed(-3_070_000, 0, 0, 0, p.target(), p.orbit(), -1);
        tick(1, 100);
        assertEquals(1, craft.lastStep);
        assertEquals(100, craft.actionTicks());
        data.communications.station(GlobalPos.of(Level.OVERWORLD, BlockPos.ZERO), owner, 1);
        tick(101, 101);
        assertEquals(List.of(transmit), craft.completed);
    }

    @Test
    void navigationProjectsBetweenBatchesAndRetainsPendingMotionOnSave() {

        var navigate = FlightPlanAction.create(ActionType.NAVIGATE_TO).withTarget(SpaceObjects.EARTH_ID).withOrbit(OrbitBand.HIGH);
        var id = UUID.randomUUID();
        var segment = new StaticRocketSegment(id, Set.of(new StaticRocketSegment.BlockData(BlockPos.ZERO,
                SpaceAgeBlocks.ION_BOOSTER_ROCKET.get().defaultBlockState())), Map.of(), 5, 1, 20_000_000, 0);
        var rocket = new ActiveRocketData(Map.of(id, segment), Map.of(id, new DynamicRocketSegment(0, 20_000_000, 0, Set.of())));
        var plan = FlightPlan.empty();
        var craft = new MissionState(owner, rocket, plan.withBranches(List.of(plan.root().withActions(List.of(navigate)))),
                new MissionState.Position(-3_070_000, 0, 0, 0, SpaceObjects.EARTH_ID, OrbitBand.LOW, 0, 1,
                        FlightPlanAction.NO_TARGET, SegmentRef.of(segment)), new SurveyKnowledge(), BlockPos.ZERO);
        data.add(craft);
        var control = new MissionState(owner, MissionState.copyRocket(craft.rocket), craft.plan, craft.position, new SurveyKnowledge(), BlockPos.ZERO);
        var reference = new MissionSavedData();
        for (int tick = 1; tick <= 10; tick++)
            MissionController.step(null, reference, control, systems.getOrCreate(owner), tick);
        tick(1, 9);
        assertEquals(6, craft.actionTicks(), craft.status);
        assertEquals(9, craft.displayTicks());
        var saved = MissionSavedData.CODEC.encodeStart(JsonOps.INSTANCE, data).getOrThrow();
        var restored = MissionSavedData.CODEC.parse(JsonOps.INSTANCE, saved).getOrThrow();
        restored.schedule.tick(null, systems, 10);
        var loaded = restored.craft.get(craft.rocket.getRocketId());
        tick(10, 10);
        assertEquals(10, loaded.actionTicks());
        assertEquals(control.position.x(), loaded.position.x(), 1e-6);
        assertEquals(control.position.x(), craft.displayPosition().x(), 1e-6);
        assertEquals(control.rocket.getDynamicSegments().get(id).rf(), loaded.rocket.getDynamicSegments().get(id).rf(), 1e-6);
    }

    @Test
    void driftIsIntegratedInFiveTickSteps() {

        var craft = satellite(-1, 1000, 0);
        var p = craft.position;
        craft.position = p.placed(p.x(), p.y(), 20, 0, p.target(), p.orbit(), -1);
        tick(1, 5);
        assertEquals(1, craft.lastStep);
        tick(6, 6);
        assertEquals(p.x() + 6, craft.position.x());
        assertEquals(940, craft.rocket.getDynamicSegments().values().iterator().next().rf());
    }
}
