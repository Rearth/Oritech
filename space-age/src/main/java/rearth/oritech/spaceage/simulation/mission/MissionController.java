package rearth.oritech.spaceage.simulation.mission;

import net.minecraft.core.BlockPos;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.item.crafting.RecipeHolder;
import net.minecraft.world.level.block.Blocks;
import rearth.oritech.spaceage.network.GroundBeamNetworking;
import rearth.oritech.spaceage.network.MissionNetworking;
import rearth.oritech.spaceage.recipe.VacuumRecipe;
import rearth.oritech.spaceage.simulation.AsteroidTarget;
import rearth.oritech.spaceage.simulation.AsteroidImpactRules;
import rearth.oritech.spaceage.simulation.SpaceBalance;
import rearth.oritech.spaceage.simulation.SpaceBalance.OrbitSlot;
import rearth.oritech.spaceage.simulation.AsteroidDeliveries;
import rearth.oritech.spaceage.simulation.SpaceObjects;
import rearth.oritech.spaceage.simulation.SpaceSimulation;
import rearth.oritech.spaceage.simulation.SpaceSimulation.ActionType;
import rearth.oritech.spaceage.simulation.SpaceSimulation.FlightPlan;
import rearth.oritech.spaceage.simulation.SpaceSimulation.FlightPlanAction;
import rearth.oritech.spaceage.simulation.SpaceSimulation.FlightPlanBranch;
import rearth.oritech.spaceage.simulation.SpaceSimulation.OrbitBand;
import rearth.oritech.spaceage.simulation.SpaceSimulation.SegmentRef;
import rearth.oritech.spaceage.simulation.SpaceSimulation.SpaceObjectData;
import rearth.oritech.spaceage.simulation.SpaceSimulationSavedData;
import rearth.oritech.spaceage.simulation.flight.RocketFlightPathCalculator;
import rearth.oritech.spaceage.simulation.flight.RocketFlightPlanRules;
import rearth.oritech.spaceage.simulation.power.SolarPower;
import rearth.oritech.spaceage.simulation.power.SpacePowerService;
import rearth.oritech.spaceage.simulation.power.SurfaceBeamData;
import rearth.oritech.spaceage.simulation.rocket.ActiveRocketData;
import rearth.oritech.spaceage.simulation.rocket.DynamicRocketSegment;
import rearth.oritech.spaceage.simulation.rocket.RocketHardware;
import rearth.oritech.spaceage.simulation.rocket.RocketDetonation;
import rearth.oritech.spaceage.simulation.rocket.RocketLayout;
import rearth.oritech.spaceage.simulation.rocket.RocketPayloads;
import rearth.oritech.spaceage.simulation.rocket.RocketPerformanceCalculator;
import rearth.oritech.spaceage.simulation.rocket.RocketSimulationController;
import rearth.oritech.spaceage.simulation.rocket.StaticRocketSegment;
import rearth.oritech.spaceage.simulation.service.RocketProcessingService;
import rearth.oritech.spaceage.simulation.service.StationServiceRules;
import rearth.oritech.spaceage.simulation.survey.SpaceCommunications;
import rearth.oritech.spaceage.simulation.survey.SurveyRules;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;

/**
 * Tick actual missions; predictions use the same transfer compiler but never execute service effects.
 */
public final class MissionController {

    private MissionController() {
    }

    public static void launch(ServerLevel level, UUID owner, ActiveRocketData rocket, FlightPlan plan, BlockPos launch) {

        launch(level, owner, rocket, plan, launch, 0);
    }

    /**
     * @param speed initial velocity pointing away from Earth, e.g. from a particle launch ramp
     */
    public static void launch(ServerLevel level, UUID owner, ActiveRocketData rocket, FlightPlan plan, BlockPos launch, double speed) {

        rocket.setLaunchPosition(launch);

        var data = MissionSavedData.get(level.getServer());
        var system = SpaceSimulationSavedData.get(level.getServer()).getOrCreate(owner);
        plan = resolveOrbitSlots(plan, data, owner, rocket.getRocketId());

        var objects = new HashMap<UUID, SpaceObjectData>();
        system.createObjectData().forEach(o -> objects.put(o.id(), o));
        var initial = RocketFlightPathCalculator.createInitialCraft(rocket, objects.get(SpaceObjects.EARTH_ID), plan.root(), objects);
        var position = launchPosition(initial.x, initial.y, launch, speed);

        data.add(new MissionState(owner, rocket, plan, position, system.earthKnowledge.copy(), launch));
        RocketSimulationController.launchMissionVisual(level, rocket, plan, launch, speed);
    }

    public static MissionState.Position launchPosition(double x, double y, BlockPos launch, double speed) {

        var angle = SpaceBalance.surfaceAngle(launch.getX(), launch.getZ());
        return new MissionState.Position(x, y, Math.cos(angle) * speed, Math.sin(angle) * speed, SpaceObjects.EARTH_ID, OrbitBand.SURFACE,
                -1, 1, FlightPlanAction.NO_TARGET, new SegmentRef(BlockPos.ZERO));
    }

    public static void tick(MinecraftServer server) {

        var data = MissionSavedData.get(server);

        // Sped up simulations run several mission ticks per server tick.
        for (int step = 0; step < data.debugSpeed; step++) {
            if (step > 0) data.extraTicks++;
            tickOnce(server, data, missionTime(server), step == data.debugSpeed - 1);
        }
    }

    public static long missionTime(MinecraftServer server) {

        return server.overworld().getGameTime() + MissionSavedData.get(server).extraTicks;
    }

    private static void tickOnce(MinecraftServer server, MissionSavedData data, long tick, boolean physicalTick) {

        var systems = SpaceSimulationSavedData.get(server);

        // Anything touching the world only runs once per server tick.
        if (physicalTick) {
            SurfaceBeamData.get(server.overworld()).tick(server.overworld());
            AsteroidDeliveries.get(server.overworld()).tick(server.overworld());
        }

        data.schedule.tick(server, systems, tick);

        if (physicalTick) {
            data.power.surface(server);
            GroundBeamNetworking.sync(server, data.power);
        }

        systems.setDirty();
        if (!data.craft.isEmpty()) data.setDirty();
    }

    public static void step(MinecraftServer server, MissionSavedData data, MissionState state, SpaceSimulation system, long tick) {

        step(server, data, state, system, tick, 1);
    }

    /**
     * Runs the current card of a craft. Cards with unmet requirements only set a status and are tried again later.
     */
    static void step(MinecraftServer server, MissionSavedData data, MissionState state, SpaceSimulation system, long tick, long elapsed) {

        if (!resolveAsteroid(state, system)) return;

        var action = state.action();
        var linked = RocketDocking.linked(data, state.rocket.getRocketId());

        // Craft without active guidance drift with their current velocity.
        if (!linked && (action == null || action.type() != ActionType.NAVIGATE_TO
                && action.type() != ActionType.MAINTAIN_POSITION && action.type() != ActionType.EXPLODE)) {
            var p = state.position;
            if (Math.hypot(p.vx(), p.vy()) > .001) state.positionRevision++;
            state.position = p.placed(p.x() + p.vx() * elapsed / 20, p.y() + p.vy() * elapsed / 20,
                    p.vx(), p.vy(), p.target(), p.orbit(), p.slot());
        }

        if (action == null) {
            // Keep the explanation when the last card ended early.
            if (!state.status.equals(MissionState.STATUS_SOLAR_LOST) && !state.status.equals(MissionState.STATUS_ORBIT_FULL)
                    && !state.status.equals(MissionState.STATUS_STATION_KEEPING_EXHAUSTED))
                state.status = MissionState.STATUS_COMPLETE;
            return;
        }

        // Docked craft can't do anything that would tear the connection apart.
        if (linked && (action.type() == ActionType.NAVIGATE_TO || action.type() == ActionType.DOCK
                || action.type() == ActionType.DECOUPLE && !RocketDocking.preservesPorts(data, state, action)
                || action.type() == ActionType.EXPLODE)) {
            state.status = "status.oritech_space_age.undock_required";
            return;
        }

        // Wait for running recipes and reserved inputs before moving or splitting the craft.
        if ((action.type() == ActionType.DECOUPLE || action.type() == ActionType.NAVIGATE_TO)
                && state.rocket.getDynamicSegments().values().stream()
                .anyMatch(r -> !r.reserved.isEmpty() || r.crafters.values().stream().anyMatch(c -> c.nextJob() != null))) {
            state.status = MissionState.STATUS_CARGO_WORKING;
            return;
        }

        switch (action.type()) {
            case PROCESS -> {
                // Recipes need zero gravity, so wait until the visible ascent has left the world.
                var visual = state.rocket.getFlight();
                if (server != null && visual != null && !visual.isInSpace(server.overworld().getGameTime())) {
                    state.status = MissionState.STATUS_REQUIRES_ZERO_G;
                } else {
                    RocketProcessingService.process(data, state, system, action, VacuumRecipe.all(server));
                }
            }
            case DOCK -> RocketDocking.connect(data, state, action.settings().docking());
            case UNDOCK -> RocketDocking.undock(data, state);
            case SCAN -> scan(server, data, state, system, action, tick);
            case TRANSMIT_INFORMATION -> transmit(server, state, system, action);
            case NAVIGATE_TO -> MissionNavigation.tick(server, data, state, system, action, tick, elapsed);
            case CONNECT_ASTEROID -> connectAsteroid(data, state, system, action);
            case DECOUPLE -> decouple(data, state, system, action);
            case DEPLOY_CUBESAT -> deploy(data, state, action);
            case BEAM_POWER -> SpacePowerService.step(data, state);
            case MAINTAIN_POSITION -> maintainPosition(data, state, system, action);
            case EXPLODE -> RocketDetonation.explode(server, data, state, system);
            case DISCONNECT_BOOSTER -> state.complete();
        }
    }

    /**
     * Replaces a closest-asteroid selection with the asteroid it currently refers to. Returns false while none matches.
     */
    private static boolean resolveAsteroid(MissionState state, SpaceSimulation system) {

        var action = state.action();
        if (action == null) return true;

        var selecting = state.transfer == null && action.type() == ActionType.NAVIGATE_TO && action.asteroidTarget().closest();
        if (!selecting && !action.targetId().equals(FlightPlanAction.CLOSEST_ASTEROID)) return true;

        var p = state.position;
        var resolved = AsteroidTarget.resolve(action, system.knownObjects(state.knowledge), p.x(), p.y(), 0,
                action.type() == ActionType.DECOUPLE ? p.asteroid() : p.target());
        if (resolved.targetId().equals(FlightPlanAction.NO_TARGET)) {
            state.status = "status.oritech_space_age.no_matching_asteroid";
            return false;
        }

        state.plan = replaceCard(state.plan, resolved);
        return true;
    }

    /**
     * Swaps the root card with the same ID.
     */
    private static FlightPlan replaceCard(FlightPlan plan, FlightPlanAction changed) {

        return plan.withBranches(plan.branches().stream().map(branch -> branch.isRoot()
                ? branch.withActions(branch.actions().stream().map(card -> card.id().equals(changed.id()) ? changed : card).toList())
                : branch).toList());
    }

    private static void scan(MinecraftServer server, MissionSavedData data, MissionState state,
                             SpaceSimulation system, FlightPlanAction action, long tick) {

        var earthScan = action.settings().earthScan().orElse(null);
        var requiredRF = SpaceBalance.SCAN_RF;
        SpaceObjectData target = null;
        List<SpaceObjectData> objects = List.of();

        // Check that something can be scanned from here, either Earth's surface or a survey region.
        if (earthScan != null) {
            earthScan = earthScan.atPosition(state.position.x(), state.position.y()).orElse(null);
            if (server == null || earthScan == null) {
                state.status = "status.oritech_space_age.earth_scan_out_of_range";
                return;
            }
            requiredRF = earthScan.energyCost();
        } else {
            objects = system.truth();
            // Scan cards without their own target use the one the craft flew to.
            var targetId = action.targetId().equals(FlightPlanAction.NO_TARGET)
                    ? state.position.target() : action.targetId();

            target = objects.stream().filter(object -> object.id().equals(targetId)).findFirst().orElse(null);
            if (target == null || target.type() != SpaceObjects.ObjectType.SURVEY_REGION
                    || SurveyRules.surveyDistance(target, state.position.x(), state.position.y()) > SpaceBalance.SCAN_RANGE) {
                state.status = MissionState.STATUS_SCAN_WAITING;
                return;
            }
        }

        // Every segment with a scanner contributes its own battery.
        long available = 0;
        var scannerInstalled = false;
        for (var entry : state.rocket.getStaticSegments().entrySet()) {
            var hardware = RocketHardware.of(entry.getValue());
            if (hardware.scanners() == 0) continue;

            scannerInstalled = true;
            available += (long) state.rocket.getDynamicSegments().get(entry.getKey()).rf();
        }
        if (!scannerInstalled || available < requiredRF) {
            state.status = MissionState.STATUS_SCAN_WAITING;
            return;
        }

        if (earthScan != null) {
            var worldTick = server.overworld().getGameTime();
            // Share the world scan budget across craft, even when the simulation runs faster in Creative.
            if (data.lastEarthScanTick == worldTick) {
                state.status = MissionState.STATUS_EARTH_SCAN_QUEUED;
                return;
            }
            data.lastEarthScanTick = worldTick;
        }

        // Drain the batteries one after another until the scan is paid for.
        var remaining = requiredRF;
        for (var entry : state.rocket.getStaticSegments().entrySet()) {
            if (RocketHardware.of(entry.getValue()).scanners() == 0) continue;

            var resources = state.rocket.getDynamicSegments().get(entry.getKey());
            var spent = Math.min(remaining, (long) resources.rf());
            resources.spendRF(spent);
            remaining -= spent;

            if (remaining == 0) break;
        }

        // Results stay on board until they are delivered to Earth.
        if (earthScan != null) {
            state.knowledge.addEarthReport(earthScan.run(server.overworld(), tick));
        } else {
            state.knowledge.scanRegion(objects, target, tick, state.position.x(), state.position.y(), SpaceBalance.SCAN_RANGE);
        }

        state.status = MissionState.STATUS_SCANNING;
        state.complete();
    }

    private static void transmit(MinecraftServer server, MissionState state, SpaceSimulation system,
                                 FlightPlanAction action) {

        state.advanceAction();

        if (state.canUpdateMission()) {
            deliverSurveyKnowledge(server, state, system);
            state.complete();
            state.status = MissionState.STATUS_INFORMATION_DELIVERED;
        } else if (action.service().timeoutTicks() > 0 && state.actionTicks() >= action.service().timeoutTicks()) {
            state.complete();
            state.status = MissionState.STATUS_TRANSMISSION_TIMED_OUT;
        } else {
            state.status = MissionState.STATUS_WAITING_FOR_LINK;
        }
    }

    private static void connectAsteroid(MissionSavedData data, MissionState state, SpaceSimulation system,
                                        FlightPlanAction action) {

        var target = system.asteroidData(action.targetId()).orElse(null);

        // An asteroid can only be held by one craft, and a craft can only hold one asteroid.
        var alreadyAttached = data.craft.values().stream().anyMatch(other -> other != state && !other.ended
                && other.owner.equals(state.owner) && other.position.asteroid().equals(action.targetId()));
        if (alreadyAttached || !state.position.asteroid().equals(FlightPlanAction.NO_TARGET)) {
            state.status = MissionState.STATUS_ASTEROID_ATTACHED;
            return;
        }

        if (target == null || target.type() != SpaceObjects.ObjectType.ASTEROID || !state.knowledge.precise(action.targetId())) {
            state.status = MissionState.STATUS_PRECISE_REQUIRED;
            return;
        }

        // The craft has to be right next to the asteroid at nearly the same speed, with a valid segment to attach to.
        var relativeSpeed = Math.hypot(state.position.vx() - target.velocityX(), state.position.vy() - target.velocityY());
        if (!state.position.target().equals(target.id()) || !AsteroidImpactRules.canConnectAsteroid(relativeSpeed)
                || state.position.orbit() != OrbitBand.SURFACE && state.position.orbit() != OrbitBand.TIGHT
                || Math.hypot(state.position.x() - target.x(), state.position.y() - target.y()) > target.radius() + 1_010
                || action.segments().size() != 1 || RocketLayout.segmentId(state.rocket, action.segments().getFirst()) == null) {
            state.status = MissionState.STATUS_SLOW_APPROACH;
            return;
        }

        state.position = state.position.withAttachment(target.id(), action.segments().getFirst());
        state.complete();
    }

    private static void decouple(MissionSavedData data, MissionState state, SpaceSimulation system,
                                 FlightPlanAction action) {

        if (!state.position.asteroid().equals(FlightPlanAction.NO_TARGET)
                && action.targetId().equals(state.position.asteroid())) {
            // Let go of the carried asteroid, which keeps the current velocity.
            var position = state.position;
            system.releaseAsteroid(position.asteroid(), position.x(), position.y(), position.vx(), position.vy(), state.earthLanding());
            state.position = position.withAttachment(FlightPlanAction.NO_TARGET, position.anchor());
        } else if (action.segments().size() == 2) {
            // Cut the connection between two segments.
            var ids = new HashMap<SegmentRef, UUID>();
            state.rocket.getStaticSegments().forEach((id, segment) -> ids.put(SegmentRef.of(segment), id));
            var retained = ids.get(action.segments().get(0));
            var detached = ids.get(action.segments().get(1));

            if (retained != null && detached != null) {
                state.rocket.getDynamicSegments().get(retained).removeConnection(detached);
                state.rocket.getDynamicSegments().get(detached).removeConnection(retained);

                // Collect everything still connected to the detached side.
                var component = new HashSet<UUID>();
                var open = new ArrayDeque<UUID>();
                open.add(detached);
                while (!open.isEmpty()) {
                    var id = open.removeFirst();
                    if (component.add(id)) {
                        open.addAll(state.rocket.getDynamicSegments().get(id).getConnectedSegments());
                    }
                }

                // Both sides can still be connected through other segments.
                if (!component.contains(retained)) split(data, state, component, action.id());
            }
        }

        state.complete();
    }

    private static void maintainPosition(MissionSavedData data, MissionState state, SpaceSimulation system, FlightPlanAction action) {

        // Docked visitors are held in place by their station.
        if (RocketDocking.visitorLink(data, state.rocket.getRocketId()) != null) {
            state.status = MissionState.STATUS_DOCKED;
            return;
        }

        if (maintainPositionConditionReached(state, action)) {
            state.complete();
            state.status = MissionState.STATUS_READY;
            return;
        }

        // Solar powered craft hold their position for free, as long as their services have power.
        if (SolarPower.stationary(state) && SolarPower.output(state) > 0) {
            if (!StationServiceRules.available(state)) {
                state.complete();
                state.status = MissionState.STATUS_STATION_KEEPING_EXHAUSTED;
            } else {
                state.advanceAction();
                var services = state.rocket.hardware().values().stream()
                        .mapToDouble(hardware -> StationServiceRules.antennaRF(hardware, 1)).sum();
                state.status = SolarPower.output(state) >= services
                        ? "status.oritech_space_age.sustainable" : "status.oritech_space_age.battery_draining";
            }
            return;
        }

        // Without solar power the craft pays for its position with regular correction burns.
        var performance = RocketPerformanceCalculator.calculate(state.rocket);
        var hasAntenna = state.rocket.hardware().values().stream().anyMatch(hardware -> hardware.antennas() > 0);
        var outOfCommunicationRF = hasAntenna && SpaceCommunications.poweredAntennas(state) == 0;
        if (performance.availableBurnSeconds() <= 0 || outOfCommunicationRF) {
            if (!RocketDocking.linked(data, state.rocket.getRocketId())) state.complete();
            state.status = MissionState.STATUS_STATION_KEEPING_EXHAUSTED;
            return;
        }

        if (state.advanceAction() % SpaceBalance.STATION_KEEPING_INTERVAL_TICKS == 0) {
            // Correction burns also have to move docked craft and the carried asteroid.
            var mass = RocketDocking.mass(data, state);
            if (!state.position.asteroid().equals(FlightPlanAction.NO_TARGET)) {
                mass += system.asteroidData(state.position.asteroid()).map(SpaceObjectData::mass).orElse(0f)
                        * SpaceBalance.KILOGRAMS_PER_ASTEROID_MASS;
            }

            var correctionSeconds = StationServiceRules.burnSeconds(performance.thrustNewtons(), mass,
                    SpaceBalance.STATION_KEEPING_INTERVAL_TICKS);
            state.rocket.hardware().forEach((id, hardware) -> hardware.burn(state.rocket.getDynamicSegments().get(id), correctionSeconds));
        }

        state.status = MissionState.STATUS_MAINTAINING_POSITION;
    }

    private static boolean maintainPositionConditionReached(MissionState state, FlightPlanAction action) {

        return action.addons().stream().anyMatch(addon -> addon.type().isStationaryCondition() && StationServiceRules.reached(state, addon));
    }

    /**
     * Turns the detached segments into their own craft, which continues with the branch of the given action.
     */
    static MissionState split(MissionSavedData data, MissionState state, Set<UUID> detached, UUID action) {

        if (SolarPower.stationary(state)) data.power.changed();

        // Divide the segments between both craft, and drop the connections between them.
        var childStatic = new HashMap<UUID, StaticRocketSegment>();
        var childDynamic = new HashMap<UUID, DynamicRocketSegment>();
        var parentStatic = new HashMap<>(state.rocket.getOriginalSegments());
        var parentDynamic = new HashMap<>(state.rocket.getDynamicSegments());

        detached.forEach(id -> {
            childStatic.put(id, parentStatic.remove(id));
            childDynamic.put(id, parentDynamic.remove(id));
        });

        childDynamic.values().forEach(r -> r.getConnectedSegments().retainAll(detached));
        parentDynamic.values().forEach(r -> r.getConnectedSegments().removeAll(detached));

        // The detached side continues its own branch of the program.
        var child = childBranch(state, action);

        // A carried asteroid stays with the segment holding it.
        var position = state.position;
        var attachment = state.transfer == null ? position : state.transfer.start.position();
        var takesAsteroid = childStatic.values().stream().anyMatch(s -> SegmentRef.of(s).equals(attachment.anchor()));
        var childPosition = position.withAttachment(takesAsteroid ? attachment.asteroid() : FlightPlanAction.NO_TARGET, attachment.anchor());
        if (takesAsteroid) state.position = position.withAttachment(FlightPlanAction.NO_TARGET, attachment.anchor());

        // A saved branch can fly on many launches. Each physical craft needs its own identity.
        var rocket = new ActiveRocketData(childStatic, childDynamic);
        rocket.copyLaunchFrom(state.rocket);

        // Running recipes have to follow their segments to the new craft.
        childDynamic.values().forEach(r -> r.crafters.values().forEach(c -> c.reassignOperator(state.rocket.getRocketId(), rocket.getRocketId())));

        var mission = new MissionState(state.owner, rocket, takeChildProgram(state, child, rocket, state.plan.name()),
                childPosition, state.knowledge.copy(), state.launch);
        mission.inheritLanding(state);
        data.add(mission);

        // The remaining craft keeps its ID and flight.
        var parent = new ActiveRocketData(state.rocket.getRocketId(), parentStatic, parentDynamic, state.rocket.getFlight());
        parent.copyLaunchFrom(state.rocket);
        state.rocket = parent;
        dropDetachedConfigurations(state);

        return mission;
    }

    /**
     * Releases a carried cube-sat as its own craft, like a decouple. It keeps the plan anchors it had inside the host,
     * so the deploy branch still matches its segments.
     */
    private static void deploy(MissionSavedData data, MissionState state, FlightPlanAction action) {

        var holder = state.rocket.getDynamicSegments().values().stream()
                .filter(r -> r.payloads.containsKey(action.payload())).findFirst().orElse(null);
        if (holder == null) {
            state.status = "status.oritech_space_age.no_payload";
            return;
        }

        // Take the cube-sat out of its host, leaving an empty spot behind.
        var cube = holder.payloads.remove(action.payload());
        holder.layout.put(action.payload(), Blocks.AIR.defaultBlockState());

        var child = childBranch(state, action.id());
        var rocket = cube.unfold(UUID.randomUUID(), action.payload());
        rocket.copyLaunchFrom(state.rocket);

        var cubeName = cube.name().isBlank() ? "Cube-Sat" : cube.name();
        var name = state.plan.name().isBlank() ? cubeName : state.plan.name() + " · " + cubeName;

        // It starts right where the host is, without the host's asteroid.
        var p = state.position;
        var position = new MissionState.Position(p.x(), p.y(), p.vx(), p.vy(), p.target(), p.orbit(), p.slot(), 1,
                FlightPlanAction.NO_TARGET, new SegmentRef(BlockPos.ZERO), p.headingX(), p.headingY());

        var mission = new MissionState(state.owner, rocket, takeChildProgram(state, child, rocket,
                name.substring(0, Math.min(name.length(), RocketFlightPlanRules.MAX_ROCKET_NAME_LENGTH))), position, state.knowledge.copy(), state.launch);
        mission.inheritLanding(state);
        data.add(mission);

        dropDetachedConfigurations(state);
        state.complete();
    }

    /**
     * Removes the settings of segments which are no longer part of the craft.
     */
    private static void dropDetachedConfigurations(MissionState state) {

        var refs = planRefs(state.rocket);
        state.plan = state.plan.withSegmentConfigurations(state.plan.segmentConfigurations().stream()
                .filter(configuration -> refs.contains(configuration.segment())).toList());
    }

    /**
     * Finds the branch started by a separation, or an empty one if nothing was planned for it.
     */
    private static FlightPlanBranch childBranch(MissionState state, UUID action) {

        return state.plan.branches().stream().filter(b -> b.parentSeparationAction().equals(action)).findFirst()
                .orElse(new FlightPlanBranch(UUID.randomUUID(), action, List.of()));
    }

    /**
     * Segment references of a craft and of the cube-sats it still carries.
     */
    private static Set<SegmentRef> planRefs(ActiveRocketData rocket) {

        return RocketPayloads.planView(rocket).getStaticSegments().values().stream().map(SegmentRef::of).collect(Collectors.toSet());
    }

    /**
     * Moves a separated branch and its descendants into the program of the new craft.
     */
    private static FlightPlan takeChildProgram(MissionState state, FlightPlanBranch child, ActiveRocketData rocket, String name) {

        // The separated branch becomes the new root. Branches it doesn't need are removed by normalize.
        var childBranches = new ArrayList<FlightPlanBranch>();
        childBranches.add(new FlightPlanBranch(child.id(), FlightPlanBranch.NO_PARENT, child.actions()));
        state.plan.branches().stream().filter(b -> !b.isRoot() && !b.id().equals(child.id())).forEach(childBranches::add);

        var childRefs = planRefs(rocket);
        var childSettings = state.plan.segmentConfigurations().stream().filter(c -> childRefs.contains(c.segment())).toList();

        // The launched child owns its program now; it no longer occupies the parent's memory.
        var childBranchIds = new HashSet<UUID>();
        childBranchIds.add(child.id());
        var childActionIds = new HashSet<UUID>();
        child.actions().forEach(a -> childActionIds.add(a.id()));

        // Follow nested separations until no further descendants turn up.
        boolean found;
        do {
            found = false;
            for (var branch : state.plan.branches()) {
                if (!childBranchIds.contains(branch.id()) && childActionIds.contains(branch.parentSeparationAction())) {
                    childBranchIds.add(branch.id());
                    branch.actions().forEach(a -> childActionIds.add(a.id()));
                    found = true;
                }
            }
        } while (found);

        state.plan = state.plan.withBranches(state.plan.branches().stream().filter(b -> !childBranchIds.contains(b.id())).toList());
        return RocketFlightPlanRules.normalize(new FlightPlan(childBranches, childSettings, name, state.plan.category()));
    }

    public static FlightPlan resolveOrbitSlots(FlightPlan plan, MissionSavedData data, UUID owner, UUID self) {

        return SpaceBalance.resolveOrbitSlots(plan, orbitSlots(data, owner, self));
    }

    /**
     * Slots used by all other craft of this owner, including the ones they are still going to fly to.
     */
    public static List<OrbitSlot> orbitSlots(MissionSavedData data, UUID owner, UUID self) {

        var occupied = new HashSet<OrbitSlot>();
        for (var craft : data.craft.values()) {
            if (!craft.owner.equals(owner) || craft.ended || craft.rocket.getRocketId().equals(self)) continue;

            if (craft.position.slot() >= 0)
                occupied.add(new OrbitSlot(craft.position.target(), craft.position.orbit(), craft.position.slot()));

            craft.plan.branches().stream().flatMap(branch -> branch.actions().stream())
                    .filter(action -> action.type() == ActionType.NAVIGATE_TO
                            && SpaceBalance.hasSlots(action.targetId(), action.orbit())
                            && !SpaceBalance.passesThroughOrbit(action) && action.service().slot() >= 0)
                    .forEach(action -> occupied.add(new OrbitSlot(action.targetId(), action.orbit(), action.service().slot())));
        }

        return List.copyOf(occupied);
    }

    /**
     * Points a running beam at another receiver. Returns false if the craft can't be reached or the beam can't get there.
     */
    public static boolean redirectBeam(MissionState state, UUID target, int x, int z, SpaceSimulation system,
                                       Collection<RecipeHolder<VacuumRecipe>> recipes, List<DockingTarget> stations) {

        var action = state.action();
        if (!state.canUpdateMission() || action == null || action.type() != ActionType.BEAM_POWER
                || target.equals(state.rocket.getRocketId())) return false;
        if (!target.equals(SpaceObjects.EARTH_ID) && stations.stream().noneMatch(station -> station.id().equals(target)))
            return false;

        var plan = replaceCard(state.plan, action.withTarget(target).withLanding(x, z, 0, 0));
        state.knowledge.merge(system.earthKnowledge);
        var validation = RocketFlightPlanRules.inspect(plan, state.rocket, system.knownObjects(state.knowledge), false,
                state.position, recipes, stations);
        if (!validation.valid()) return false;

        // Changing the beam destination keeps the current action's elapsed time and completion conditions.
        state.plan = validation.plan();
        if (state.schedule != null) state.schedule.changed(state);
        state.status = MissionState.STATUS_UPDATE_ACCEPTED;
        return true;
    }

    public static boolean replace(MissionState state, FlightPlan plan, SpaceSimulation system) {

        return replace(state, plan, system, List.of(), List.of());
    }

    /**
     * Uploads a new plan to a flying craft. Returns false if the craft can't be reached or the plan isn't valid.
     */
    public static boolean replace(MissionState state, FlightPlan plan, SpaceSimulation system,
                                  Collection<RecipeHolder<VacuumRecipe>> recipes, List<DockingTarget> stations) {

        if (!state.canUpdateMission()) return false;

        // Stale editor drafts must not replay actions which completed while the player was editing.
        var finished = state.completed.stream().map(FlightPlanAction::id).collect(Collectors.toSet());
        plan = plan.withBranches(plan.branches().stream().map(branch -> branch.withActions(branch.actions().stream()
                .filter(action -> !finished.contains(action.id())).toList())).toList());

        state.knowledge.merge(system.earthKnowledge);
        var validation = RocketFlightPlanRules.inspect(plan, state.rocket, system.knownObjects(state.knowledge), false,
                state.position, recipes, stations);
        if (!validation.valid()) return false;
        var validated = validation.plan();

        // The running card keeps its progress unless it or the engine setup changed.
        var current = state.action();
        var unchangedCurrent = current != null && !validated.root().actions().isEmpty()
                && current.equals(validated.root().actions().getFirst());
        var unchangedGuidance = state.transfer == null || state.plan.root().id().equals(validated.root().id())
                && state.rocket.getStaticSegments().values().stream().allMatch(segment -> {
                    var ref = SegmentRef.of(segment);
                    var previous = state.plan.configurationFor(ref);
                    var next = validated.configurationFor(ref);
                    return previous.booster() == next.booster() && previous.engineStages().equals(next.engineStages());
                });

        state.plan = validated;
        if (!unchangedCurrent || !unchangedGuidance || state.navigationBlocked()) state.resetAction();
        if (state.schedule != null) state.schedule.changed(state);
        state.status = MissionState.STATUS_UPDATE_ACCEPTED;
        return true;
    }

    /**
     * Sends everything the craft has scanned to Earth, and tells the owner what was new.
     */
    static void deliverSurveyKnowledge(MinecraftServer server, MissionState state, SpaceSimulation system) {

        var before = new HashMap<UUID, SpaceObjectData>();
        system.earthKnowledge.contacts().forEach(contact -> before.put(contact.id(), contact));

        system.earthKnowledge.merge(state.knowledge);
        var earthReports = state.knowledge.takeEarthReports();
        system.earthKnowledge.addEarthReports(earthReports);

        // Compare with the previous contacts to count the changes.
        var discovered = 0;
        var updated = 0;
        for (var contact : system.earthKnowledge.contacts()) {
            var previous = before.get(contact.id());
            if (previous == null) discovered++;
            else if (!previous.equals(contact)) updated++;
        }

        if (server != null) {
            MissionNetworking.sendSurveyResults(server, state.owner, discovered, updated);
            if (!earthReports.isEmpty()) MissionNetworking.sendEarthReports(server, state.owner);
        }
    }
}
