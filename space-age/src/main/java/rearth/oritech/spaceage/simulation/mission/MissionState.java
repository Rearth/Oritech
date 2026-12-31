package rearth.oritech.spaceage.simulation.mission;

import com.mojang.serialization.Codec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import net.minecraft.core.BlockPos;
import net.minecraft.core.UUIDUtil;
import net.minecraft.network.chat.Component;
import net.minecraft.world.item.crafting.RecipeHolder;
import rearth.oritech.spaceage.recipe.VacuumRecipe;
import rearth.oritech.spaceage.simulation.SpaceObjects;
import rearth.oritech.spaceage.simulation.mission.MissionJourney.Leg;
import rearth.oritech.spaceage.simulation.flight.RocketFlightPathCalculator;
import rearth.oritech.spaceage.simulation.flight.FlightMotion;
import rearth.oritech.spaceage.simulation.flight.RocketFlightPathCalculator.FlightPath;
import rearth.oritech.spaceage.simulation.SpaceSimulation;
import rearth.oritech.spaceage.simulation.power.SpacePowerService;
import rearth.oritech.spaceage.simulation.rocket.ActiveRocketData;
import rearth.oritech.spaceage.simulation.rocket.DynamicRocketSegment;
import rearth.oritech.spaceage.simulation.rocket.StaticRocketSegment;
import rearth.oritech.spaceage.simulation.survey.SurveyKnowledge;

import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

/**
 * A craft owns its mission and data independently of the assembler or any loaded station.
 */
public final class MissionState {

    public static final String STATUS_READY = "status.oritech_space_age.ready";
    public static final String STATUS_COMPLETE = "status.oritech_space_age.mission_complete";
    public static final String STATUS_EARTH_SCAN_QUEUED = "status.oritech_space_age.earth_scan_queued";
    public static final String STATUS_SCAN_WAITING = "status.oritech_space_age.scan_waiting";
    public static final String STATUS_SCANNING = "status.oritech_space_age.scanning";
    public static final String STATUS_INFORMATION_DELIVERED = "status.oritech_space_age.information_delivered";
    public static final String STATUS_TRANSMISSION_TIMED_OUT = "status.oritech_space_age.transmission_timed_out";
    public static final String STATUS_WAITING_FOR_LINK = "status.oritech_space_age.waiting_for_link";
    public static final String STATUS_ASTEROID_ATTACHED = "status.oritech_space_age.asteroid_already_attached";
    public static final String STATUS_PRECISE_REQUIRED = "status.oritech_space_age.precise_position_required";
    public static final String STATUS_SLOW_APPROACH = "status.oritech_space_age.slow_approach_required";
    public static final String STATUS_STATION_KEEPING_EXHAUSTED = "status.oritech_space_age.station_keeping_exhausted";
    public static final String STATUS_MAINTAINING_POSITION = "status.oritech_space_age.maintaining_position";
    public static final String STATUS_EXPLODED = "status.oritech_space_age.exploded";
    public static final String STATUS_TRANSFER = "status.oritech_space_age.transfer";
    public static final String STATUS_NO_FEASIBLE_TRANSFER = "status.oritech_space_age.no_feasible_transfer";
    public static final String STATUS_REPLANNING = "status.oritech_space_age.replanning";
    public static final String STATUS_IN_FLIGHT = "status.oritech_space_age.in_flight";
    public static final String STATUS_TRANSFER_BLOCKED = "status.oritech_space_age.transfer_blocked";
    public static final String STATUS_DESCENDING = "status.oritech_space_age.descending";
    public static final String STATUS_LANDING_UNLOADED = "status.oritech_space_age.landing_unloaded";
    public static final String STATUS_LANDING_UNAVAILABLE = "status.oritech_space_age.landing_unavailable";
    public static final String STATUS_DESTROYED = "status.oritech_space_age.destroyed";
    public static final String STATUS_RECOVERED = "status.oritech_space_age.recovered";
    public static final String STATUS_UPDATE_ACCEPTED = "status.oritech_space_age.update_accepted";
    public static final String STATUS_ORBIT_FULL = "status.oritech_space_age.orbit_full";
    public static final String STATUS_SOLAR_LOST = "status.oritech_space_age.solar_lost";
    public static final String STATUS_CARGO_WORKING = "status.oritech_space_age.cargo_working";
    public static final String STATUS_REQUIRES_ZERO_G = "status.oritech_space_age.requires_zero_g";
    public static final String STATUS_DOCKED = "status.oritech_space_age.docked";
    public static final String STATUS_CARGO_LEFTOVERS = "status.oritech_space_age.cargo_leftovers";

    public static final Codec<MissionState> CODEC = RecordCodecBuilder.create(i -> i.group(
            UUIDUtil.STRING_CODEC.fieldOf("owner").forGetter(m -> m.owner),
            ActiveRocketData.CODEC.fieldOf("rocket").forGetter(m -> m.rocket),
            SpaceSimulation.FlightPlan.CODEC.fieldOf("plan").forGetter(m -> m.plan),
            Position.CODEC.fieldOf("position").forGetter(m -> m.position),
            SurveyKnowledge.CODEC.fieldOf("knowledge").forGetter(m -> m.knowledge),
            Codec.LONG.fieldOf("action_ticks").forGetter(MissionState::serviceTime),
            Codec.STRING.fieldOf("status").forGetter(m -> m.status),
            ActiveTransfer.CODEC.optionalFieldOf("transfer").forGetter(m -> Optional.ofNullable(m.transfer)),
            BlockPos.CODEC.fieldOf("launch").forGetter(m -> m.launch),
            SpaceSimulation.FlightPlanAction.CODEC.listOf().fieldOf("completed").forGetter(m -> m.completed),
            Codec.LONG.fieldOf("position_revision").forGetter(m -> m.positionRevision),
            Codec.INT.fieldOf("service_progress").forGetter(m -> m.serviceProgress),
            Leg.CODEC.listOf().fieldOf("journey_history").forGetter(m -> m.journeyHistory),
            Codec.LONG.fieldOf("pending_motion").forGetter(MissionState::pendingMotion),
            SpaceSimulation.FlightPlanAction.CODEC.optionalFieldOf("inherited_landing").forGetter(m -> Optional.ofNullable(m.inheritedLanding))
    ).apply(i, MissionState::new));

    public final UUID owner;
    public final SurveyKnowledge knowledge;
    public final BlockPos launch;
    public final List<SpaceSimulation.FlightPlanAction> completed = new ArrayList<>();
    public final List<Leg> journeyHistory = new ArrayList<>();

    // craft and its current program
    public ActiveRocketData rocket;
    public SpaceSimulation.FlightPlan plan;
    public Position position;
    public ActiveTransfer transfer;
    public long positionRevision;
    public int serviceProgress;
    public String status;

    // Only used without a schedule. Live craft ask the radio network instead.
    public boolean connected;
    public boolean ended;

    // Beam arming and the latest solved power budget; recalculated by SpacePowerService.
    public UUID powerAction;
    public double powerReadyAt;
    public SpacePowerService.Report powerReport = SpacePowerService.Report.EMPTY;

    // Owned by MissionSchedule. Craft without one are stepped directly.
    MissionSchedule schedule;
    long nextStep = Long.MAX_VALUE;
    long lastStep;
    long savedMotion;

    // The action clock keeps running while the craft sleeps.
    boolean timingService;
    int poweredAntennas;

    // The parent's Earth landing card. Released asteroids still aim for it after a separation.
    private SpaceSimulation.FlightPlanAction inheritedLanding;

    private long powerChangedAt;
    private long serviceTicks;

    // Cached preview of the remaining plan, for the plan and position it was calculated with.
    private SpaceSimulation.FlightPlan journeyPlan;
    private long journeyRevision = -1;
    private FlightPath journeyPreview;

    private MissionState(UUID owner, ActiveRocketData rocket, SpaceSimulation.FlightPlan plan, Position position,
                         SurveyKnowledge knowledge, long ticks, String status,
                         Optional<ActiveTransfer> transfer, BlockPos launch, List<SpaceSimulation.FlightPlanAction> completed,
                         long positionRevision, int serviceProgress, List<Leg> journeyHistory, long savedMotion,
                         Optional<SpaceSimulation.FlightPlanAction> inheritedLanding) {

        this.savedMotion = savedMotion;
        this.inheritedLanding = inheritedLanding.orElse(null);
        this.positionRevision = positionRevision;
        this.serviceProgress = serviceProgress;
        this.owner = owner;
        this.rocket = rocket;
        this.plan = plan;
        this.position = position;
        this.knowledge = knowledge;
        this.serviceTicks = ticks;
        this.status = status;
        this.completed.addAll(completed);
        this.journeyHistory.addAll(journeyHistory);
        this.transfer = transfer.orElse(null);
        this.launch = launch;

        rocket.setLaunchPosition(launch);
        this.ended = isRecovered(status) || status.equals(STATUS_DESTROYED) || status.equals(STATUS_EXPLODED);
    }

    public MissionState(UUID owner, ActiveRocketData rocket, SpaceSimulation.FlightPlan plan,
                        Position position, SurveyKnowledge knowledge, BlockPos launch) {

        this(owner, rocket, plan, position, knowledge, 0, STATUS_READY,
                Optional.empty(), launch, List.of(), 0, 0, List.of(), 0, Optional.empty());
    }

    /**
     * Latest Earth surface target of this craft or of the craft it separated from. Null if there was none.
     */
    public SpaceSimulation.FlightPlanAction earthLanding() {

        return completed.reversed().stream().filter(action -> action.type() == SpaceSimulation.ActionType.NAVIGATE_TO
                && action.targetId().equals(SpaceObjects.EARTH_ID)
                && action.orbit() == SpaceSimulation.OrbitBand.SURFACE).findFirst().orElse(inheritedLanding);
    }

    void inheritLanding(MissionState parent) {

        inheritedLanding = parent.earthLanding();
    }

    public static boolean isRecovered(String status) {

        return status.equals(STATUS_RECOVERED);
    }

    public static Component statusComponent(String status) {

        return status.startsWith("status.oritech_space_age.") ? Component.translatable(status) : Component.literal(status);
    }

    public static ActiveRocketData copyRocket(ActiveRocketData rocket) {

        var dynamic = new HashMap<UUID, DynamicRocketSegment>();
        rocket.getDynamicSegments().forEach((id, r) -> dynamic.put(id, r.copy()));
        var copy = new ActiveRocketData(rocket.getRocketId(), rocket.getOriginalSegments(), dynamic, rocket.getFlight());
        copy.copyLaunchFrom(rocket);
        return copy;
    }

    public MissionForecast.Navigation navigationForecast() {

        return navigationForecast(List.of());
    }

    public MissionForecast.Navigation navigationForecast(Collection<RecipeHolder<VacuumRecipe>> recipes) {

        return transfer == null || ended ? MissionForecast.Navigation.EMPTY : transfer.forecast(plan, recipes);
    }

    public FlightPath projectedJourney(SpaceSimulation system, MissionSavedData missions, Collection<RecipeHolder<VacuumRecipe>> recipes) {

        if (transfer != null) return navigationForecast(recipes).flight();
        if (ended) return MissionForecast.Navigation.EMPTY.flight();

        if (!plan.equals(journeyPlan) || journeyRevision != positionRevision) {
            journeyPreview = RocketFlightPathCalculator.calculateFrom(rocket, system.knownObjects(knowledge), plan, position,
                    recipes, RocketDocking.targetsForPlan(missions, this));
            journeyPlan = plan;
            journeyRevision = positionRevision;
        }

        return journeyPreview;
    }

    private long serviceTime() {

        return serviceTicks + (timingService ? schedule.now - lastStep : 0);
    }

    void beginStep(long tick) {

        // The action itself counts the last tick.
        if (timingService) serviceTicks += Math.max(0, tick - lastStep - 1);
        timingService = false;
        lastStep = tick;
    }

    public long actionTicks() {

        return transfer == null ? serviceTime() : transfer.ticks;
    }

    public long advanceAction() {

        return transfer == null ? ++serviceTicks : ++transfer.ticks;
    }

    void resetAction() {

        MissionJourney.remember(this);
        timingService = false;
        if (schedule != null) lastStep = schedule.now;
        serviceTicks = 0;
        serviceProgress = 0;
        transfer = null;
    }

    public SpaceSimulation.FlightPlanAction action() {

        return plan.currentAction();
    }

    public int stationaryAntennas() {

        // A dirty network temporarily detaches its accounts while a batch of commands is applied.
        return schedule == null ? -1 : poweredAntennas;
    }

    public boolean canUpdateMission() {

        return !ended && (schedule == null ? connected : schedule.data.communications.connection(this).connected());
    }

    public boolean canDismiss() {

        return ended || action() == null || navigationBlocked();
    }

    public boolean navigationBlocked() {

        return status.equals(STATUS_NO_FEASIBLE_TRANSFER) || status.equals(STATUS_TRANSFER_BLOCKED);
    }

    /**
     * Finishes the current card and moves on to the next one.
     */
    public void complete() {

        var root = plan.root();
        var actions = new ArrayList<>(root.actions());

        if (!actions.isEmpty()) completed.add(actions.removeFirst());
        while (!actions.isEmpty() && actions.getFirst().isGenerated()) actions.removeFirst();

        plan = plan.withBranches(plan.branches().stream().map(b -> b.isRoot() ? b.withActions(actions) : b).toList());
        resetAction();
    }

    // Up to four ticks can be waiting for the next movement batch when a save or poll arrives.
    private long pendingMotion() {

        if (schedule == null) return savedMotion;
        if (ended || nextStep == Long.MAX_VALUE || navigationBlocked()) return 0;
        if (transfer == null && position.vx() == 0 && position.vy() == 0) return 0;
        return Math.min(MissionSchedule.INTERVAL - 1, Math.max(0, schedule.now - lastStep));
    }

    public long displayTicks() {

        return actionTicks() + (transfer != null && status.equals(STATUS_IN_FLIGHT) ? pendingMotion() : 0);
    }

    public Position displayPosition() {

        var pending = pendingMotion();
        if (pending == 0) return position;

        // Guided craft follow their path, everything else drifts.
        if (transfer != null && status.equals(STATUS_IN_FLIGHT)) {
            var path = transfer.rootPath();
            if (path != null && !path.samples().isEmpty())
                return FlightMotion.position(path.samples(), Math.min(path.durationSeconds(), displayTicks() / 20d), position);
        }

        // Cards which hold the craft in place don't drift.
        var card = action();
        if (card != null && (card.type() == SpaceSimulation.ActionType.NAVIGATE_TO || card.type() == SpaceSimulation.ActionType.MAINTAIN_POSITION
                || card.type() == SpaceSimulation.ActionType.EXPLODE)) return position;

        return position.placed(position.x() + position.vx() * pending / 20, position.y() + position.vy() * pending / 20,
                position.vx(), position.vy(), position.target(), position.orbit(), position.slot());
    }

    public Telemetry telemetry(long tick) {

        return new Telemetry(copyRocket(rocket), plan, displayPosition(), tick, status, List.copyOf(completed), displayTicks(),
                actionDurationTicks(), serviceProgress, powerReport, true);
    }

    public void reportPower(SpacePowerService.Report report) {

        if (schedule != null && !report.equals(powerReport)) powerChangedAt = schedule.now;
        powerReport = report;
    }

    public boolean needsTelemetry(long since) {

        // Include the last update when a battery stops charging or discharging between polls.
        if (lastStep >= since || powerChangedAt >= since || powerReport.net() != 0) return true;

        var action = action();
        return action != null && (action.type() == SpaceSimulation.ActionType.PROCESS || actionDurationTicks() > 0
                || action.type() == SpaceSimulation.ActionType.BEAM_POWER && action.targetId().equals(SpaceObjects.EARTH_ID));
    }

    /**
     * Telemetry without the blocks, for lists showing many craft.
     */
    public Telemetry summary(long tick) {

        var structures = new HashMap<UUID, StaticRocketSegment>();
        var resources = new HashMap<UUID, DynamicRocketSegment>();
        rocket.getOriginalSegments().forEach((id, segment) -> {
            structures.put(id, new StaticRocketSegment(id, Set.of(), Map.of(), segment.staticWeight(), segment.engineCount(),
                    segment.initialRF(), segment.initialFuel(), segment.payloadEnergyJoules(), segment.planAnchor()));
            resources.put(id, rocket.getDynamicSegments().get(id).copyResources());
        });

        var summaryRocket = new ActiveRocketData(rocket.getRocketId(), structures, resources, null);
        summaryRocket.copyLaunchFrom(rocket);
        // Fleet summaries omit the blocks used to choose the automatic model.
        summaryRocket.setModelChoice(rocket.spacecraftModel());

        return new Telemetry(summaryRocket, plan, displayPosition(), tick, status,
                List.copyOf(completed), displayTicks(), actionDurationTicks(), serviceProgress, powerReport, false);
    }

    /**
     * Known duration of the current card, or zero if it has none.
     */
    private long actionDurationTicks() {

        var action = action();
        if (action == null) return 0;

        if (action.type().stationKeeping()) {
            return action.addons().stream().filter(addon -> addon.type() == SpaceSimulation.ActionAddonType.DURATION)
                    .mapToLong(addon -> addon.value() * 20L).findFirst().orElse(0);
        }
        if (action.type() == SpaceSimulation.ActionType.TRANSMIT_INFORMATION) return action.service().timeoutTicks();

        if (action.type() != SpaceSimulation.ActionType.NAVIGATE_TO || transfer == null) return 0;
        var path = transfer.rootPath();
        return path == null ? 0 : Math.max(1L, Math.round(path.durationSeconds() * 20));
    }

    public record Position(double x, double y, double vx, double vy, UUID target, SpaceSimulation.OrbitBand orbit,
                           int slot, int stage, UUID asteroid, SpaceSimulation.SegmentRef anchor, double headingX,
                           double headingY) {

        public static final Codec<Position> CODEC = RecordCodecBuilder.create(i -> i.group(
                Codec.DOUBLE.fieldOf("x").forGetter(Position::x), Codec.DOUBLE.fieldOf("y").forGetter(Position::y),
                Codec.DOUBLE.fieldOf("vx").forGetter(Position::vx), Codec.DOUBLE.fieldOf("vy").forGetter(Position::vy),
                UUIDUtil.STRING_CODEC.fieldOf("target").forGetter(Position::target),
                SpaceSimulation.OrbitBand.CODEC.fieldOf("orbit").forGetter(Position::orbit),
                Codec.INT.fieldOf("slot").forGetter(Position::slot), Codec.INT.fieldOf("stage").forGetter(Position::stage),
                UUIDUtil.STRING_CODEC.fieldOf("asteroid").forGetter(Position::asteroid),
                SpaceSimulation.SegmentRef.CODEC.fieldOf("anchor").forGetter(Position::anchor),
                Codec.DOUBLE.fieldOf("headingX").forGetter(Position::headingX),
                Codec.DOUBLE.fieldOf("headingY").forGetter(Position::headingY)
        ).apply(i, Position::new));

        public Position(double x, double y, double vx, double vy, UUID target, SpaceSimulation.OrbitBand orbit,
                        int slot, int stage, UUID asteroid, SpaceSimulation.SegmentRef anchor) {

            this(x, y, vx, vy, target, orbit, slot, stage, asteroid, anchor, vx, vy);
        }

        public static Position surface() {

            return new Position(SpaceObjects.EARTH_SURFACE_X, 0, 0, 0, SpaceObjects.EARTH_ID, SpaceSimulation.OrbitBand.SURFACE,
                    -1, 1, SpaceSimulation.FlightPlanAction.NO_TARGET, new SpaceSimulation.SegmentRef(BlockPos.ZERO));
        }

        public double headingAngle() {

            // A craft which never moved points away from Earth's surface.
            return headingX == 0 && headingY == 0 ? -Math.PI / 2 : Math.atan2(headingY, headingX);
        }

        /**
         * Moves or parks the craft, keeping its stage, carried asteroid and heading.
         */
        public Position placed(double newX, double newY, double newVx, double newVy, UUID newTarget,
                               SpaceSimulation.OrbitBand newOrbit, int newSlot) {

            return new Position(newX, newY, newVx, newVy, newTarget, newOrbit, newSlot, stage, asteroid, anchor, headingX, headingY);
        }

        public Position withAttachment(UUID newAsteroid, SpaceSimulation.SegmentRef newAnchor) {

            return new Position(x, y, vx, vy, target, orbit, slot, stage, newAsteroid, newAnchor, headingX, headingY);
        }
    }

    public record Telemetry(ActiveRocketData rocket, SpaceSimulation.FlightPlan plan, Position position,
                            long tick, String status, List<SpaceSimulation.FlightPlanAction> completed,
                            long actionTicks,
                            long actionDurationTicks, int serviceProgress, SpacePowerService.Report power,
                            boolean fullLayout) {

        public static final Codec<Telemetry> CODEC = RecordCodecBuilder.create(i -> i.group(
                ActiveRocketData.CODEC.fieldOf("rocket").forGetter(Telemetry::rocket),
                SpaceSimulation.FlightPlan.CODEC.fieldOf("plan").forGetter(Telemetry::plan),
                Position.CODEC.fieldOf("position").forGetter(Telemetry::position),
                Codec.LONG.fieldOf("tick").forGetter(Telemetry::tick), Codec.STRING.fieldOf("status").forGetter(Telemetry::status),
                SpaceSimulation.FlightPlanAction.CODEC.listOf().fieldOf("completed").forGetter(Telemetry::completed),
                Codec.LONG.fieldOf("action_ticks").forGetter(Telemetry::actionTicks),
                Codec.LONG.fieldOf("action_duration_ticks").forGetter(Telemetry::actionDurationTicks),
                Codec.INT.fieldOf("service_progress").forGetter(Telemetry::serviceProgress),
                SpacePowerService.Report.CODEC.fieldOf("power").forGetter(Telemetry::power),
                Codec.BOOL.fieldOf("full_layout").forGetter(Telemetry::fullLayout)
        ).apply(i, Telemetry::new));

        public Telemetry(ActiveRocketData rocket, SpaceSimulation.FlightPlan plan, Position position, long tick, String status,
                         List<SpaceSimulation.FlightPlanAction> completed, long actionTicks, long actionDurationTicks, int serviceProgress) {

            this(rocket, plan, position, tick, status, completed, actionTicks, actionDurationTicks, serviceProgress, SpacePowerService.Report.EMPTY, true);
        }

        public Telemetry(ActiveRocketData rocket, SpaceSimulation.FlightPlan plan, Position position, long tick, String status,
                         List<SpaceSimulation.FlightPlanAction> completed, long actionTicks) {

            this(rocket, plan, position, tick, status, completed, actionTicks, 0, 0);
        }

        public Telemetry(ActiveRocketData rocket, SpaceSimulation.FlightPlan plan, Position position, long tick, String status) {

            this(rocket, plan, position, tick, status, List.of(), 0);
        }
    }
}
