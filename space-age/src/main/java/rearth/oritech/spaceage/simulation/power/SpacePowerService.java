package rearth.oritech.spaceage.simulation.power;

import com.mojang.serialization.Codec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import net.minecraft.core.BlockPos;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.levelgen.Heightmap;
import rearth.oritech.spaceage.simulation.SpaceBalance;
import rearth.oritech.spaceage.simulation.SpaceObjects;
import rearth.oritech.spaceage.simulation.SpaceSimulation.ActionType;
import rearth.oritech.spaceage.simulation.SpaceSimulation.FlightPlanAction;
import rearth.oritech.spaceage.simulation.SpaceSimulation;
import rearth.oritech.spaceage.simulation.mission.MissionSavedData;
import rearth.oritech.spaceage.simulation.mission.MissionState;
import rearth.oritech.spaceage.simulation.mission.RocketDocking;
import rearth.oritech.spaceage.simulation.rocket.ActiveRocketData;
import rearth.oritech.spaceage.simulation.rocket.DynamicRocketSegment;
import rearth.oritech.spaceage.simulation.rocket.RocketControllerState.Job;
import rearth.oritech.spaceage.simulation.rocket.RocketHardware;
import rearth.oritech.spaceage.simulation.service.PhysicalCrafting;
import rearth.oritech.spaceage.simulation.service.RocketProcessingService;
import rearth.oritech.spaceage.simulation.service.RocketServiceSettings.HardwareRef;
import rearth.oritech.spaceage.simulation.service.StationServiceRules;
import rearth.oritech.spaceage.simulation.service.VacuumProcessing;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;
import java.util.WeakHashMap;

/**
 * Piecewise-linear power network. Only boundary events and change notifications settle batteries and solve new rates.
 */
public final class SpacePowerService {

    private static final double EPSILON = 1e-6;

    // The beams each player currently renders, so only changes are sent.
    public final Map<ServerPlayer, List<SurfaceBeam>> visibleBeams = new WeakHashMap<>();

    // network
    private final Map<UUID, Account> accounts = new LinkedHashMap<>();
    private final List<Account> groundLinks = new ArrayList<>();
    private final Map<GroundLink, Double> groundEnergy = new LinkedHashMap<>(); // collected since the last delivery to the world

    // clock
    private double now;
    private double epoch; // when the current rates were solved
    private double groundEpoch;
    private double nextEvent = Double.POSITIVE_INFINITY; // until then, the current rates stay valid

    // state
    private boolean dirty = true;
    private long revisions;
    private MissionSavedData context;
    private MinecraftServer server;
    private int speed = 1;
    private long groundCheckTick = Long.MIN_VALUE;

    /**
     * Runs the Beam Power card of one craft. The network itself moves the energy.
     */
    public static void step(MissionSavedData data, MissionState state) {

        var action = state.action();

        if (!SolarPower.stationary(state)) {
            state.status = "status.oritech_space_age.beam_stationary_required";
            return;
        }

        if (action.addons().stream().anyMatch(addon -> addon.type().isStationaryCondition() && StationServiceRules.reached(state, addon))) {
            state.complete();
            return;
        }

        if (!StationServiceRules.available(state)) {
            state.complete();
            state.status = MissionState.STATUS_STATION_KEEPING_EXHAUSTED;
            return;
        }

        if (state.advanceAction() % SpaceBalance.STATION_KEEPING_INTERVAL_TICKS == 0)
            StationServiceRules.upkeep(state, RocketDocking.mass(data, state), SpaceBalance.STATION_KEEPING_INTERVAL_TICKS);
    }

    public static Account account(ActiveRocketData rocket) {

        return rocket.getDynamicSegments().values().stream().map(s -> s.powerAccount).filter(Objects::nonNull).findFirst().orElse(null);
    }

    public long revisions() {

        return revisions;
    }

    public double nextEvent() {

        return nextEvent;
    }

    /**
     * Clock advancement is O(1) between events; RF reads project the established linear rates.
     */
    public void advance(double tick) {

        while (!dirty && nextEvent <= tick) {
            now = nextEvent;
            if (settle()) {
                // A finished job changes what the craft needs, so start over.
                dirty = true;
                accounts.clear();
                update(server, context, now);
            } else {
                solve();
            }
        }
        now = tick;
    }

    public void tick(MinecraftServer server, MissionSavedData data, long tick) {

        if (speed != data.debugSpeed) changed();

        // Check before spending any RF for the new world tick, including at accelerated speeds.
        if (server != null && !groundLinks.isEmpty() && groundCheckTick != server.overworld().getGameTime()) {
            groundCheckTick = server.overworld().getGameTime();
            for (var account : groundLinks) {
                if (account.loaded == SurfaceBeamData.loaded(server.overworld(), account.action.landingX(), account.action.landingZ(), account.radius))
                    continue;
                changed();
                break;
            }
        }

        update(server, data, tick - 1);
        advance(tick);
    }

    /**
     * Rebuilds the network after a change. An unchanged network only advances its clock.
     */
    public void update(MinecraftServer server, MissionSavedData data, double tick) {

        this.context = data;
        this.server = server;
        advance(tick);
        if (!dirty) return;

        speed = data.debugSpeed;
        SunOrbitRules.validate(data);

        // New links start now; never integrate them over the time before their first solve.
        accumulateGround();
        accounts.clear();
        groundLinks.clear();

        // Only parked craft take part. Everything else stops reporting power.
        for (var state : data.craft.values().stream().sorted(Comparator.comparing(s -> s.rocket.getRocketId())).toList()) {
            if (SolarPower.stationary(state)) {
                accounts.put(state.rocket.getRocketId(), new Account(state));
            } else {
                state.reportPower(Report.EMPTY);
            }
        }

        // Targets can only be resolved once every account exists.
        for (var account : accounts.values()) {
            if (account.action != null && account.action.type() == ActionType.BEAM_POWER) aim(account);
        }

        solve();
    }

    /**
     * Finds the receiver of a beam, and how wide the beam is when it gets there.
     */
    private void aim(Account account) {

        account.ground = account.action.targetId().equals(SpaceObjects.EARTH_ID);
        if (account.ground) groundLinks.add(account);

        account.target = accounts.get(account.action.targetId());
        if (!account.ground && (account.target == null || account.target == account
                || !account.target.state.owner.equals(account.state.owner))) return;

        var position = account.state.position;
        var distance = account.ground ? SpaceObjects.earthAltitude(position.x(), position.y())
                : Math.hypot(position.x() - account.target.state.position.x(), position.y() - account.target.state.position.y());
        account.radius = BeamAperture.footprint(distance, account.hardware.focus(), account.ground);
        account.loaded = !account.ground || server != null
                && SurfaceBeamData.loaded(server.overworld(), account.action.landingX(), account.action.landingZ(), account.radius);
    }

    private Map<HardwareRef, Job> activeJobs(MissionState state) {

        var jobs = new LinkedHashMap<HardwareRef, Job>();
        // Recipes only run in zero gravity.
        if (server != null && !VacuumProcessing.zeroG(state.position.x(), state.position.y(), SpaceSimulation.GRAVITY_BODIES))
            return jobs;

        for (var ref : state.rocket.processingModules()) {
            var machine = RocketProcessingService.controller(state.rocket, ref);
            if (machine != null && machine.nextJob() != null) jobs.put(ref, machine.nextJob());
        }

        return jobs;
    }

    /**
     * Commits the interval at the old rates. Everything that alters a stationary craft, its links or its jobs calls this.
     */
    public void changed() {

        if (dirty) return;
        settle();
        accounts.clear();
        groundLinks.clear();
        dirty = true;
    }

    /**
     * Writes the RF and job progress reached so far back to the craft. Returns whether a job finished.
     */
    private boolean settle() {

        accumulateGround();
        var completedJob = false;
        for (var account : accounts.values()) {
            for (var segment : account.segments) {
                var projected = account.rf(segment);
                segment.powerAccount = null;
                segment.materializeRF(projected);
            }

            completedJob |= account.settleJobs();
        }

        epoch = now;
        return completedJob;
    }

    /**
     * Finds the rates at which energy flows between all craft, and the moment they have to be solved again.
     */
    private void solve() {

        revisions++;
        dirty = false;
        epoch = now;

        for (var account : accounts.values()) account.capture();

        // The least fixed point prevents unpowered relay cycles from creating circulating power.
        for (int iteration = 0; iteration < 512; iteration++) {
            var difference = 0d;
            for (var account : accounts.values()) {
                account.chooseRates();
                account.nextIncoming = 0;
                account.outgoing = BeamReception.EMPTY;
                account.receiving = BeamReception.EMPTY;
            }

            // Each source sends what it can. Receivers take it until their aperture or battery is full.
            for (var source : accounts.values()) {
                if (source.target == null || source.ground || source.sent <= 0) continue;
                var target = source.target;
                var incident = source.sent;

                var collected = incident * BeamAperture.collectionFraction(target.hardware.area(), source.radius);
                var room = target.stored < target.capacity - EPSILON ? Double.POSITIVE_INFINITY
                        : Math.max(0, target.services + target.sent - target.solar);

                source.outgoing = BeamReception.limited(incident, collected, Math.max(0, target.hardware.throughput() - target.nextIncoming),
                        Math.max(0, room - target.nextIncoming), source.radius);
                target.nextIncoming += source.outgoing.accepted();
                target.receiving = target.receiving.plus(source.outgoing);
            }

            // Repeat until the incoming power no longer changes.
            for (var account : accounts.values()) {
                difference = Math.max(difference, Math.abs(account.incoming - account.nextIncoming));
                account.incoming = account.nextIncoming;
            }

            if (difference < EPSILON) break;
        }

        // Publish the solved rates and find out how long they stay valid.
        nextEvent = Double.POSITIVE_INFINITY;
        for (var account : accounts.values()) {
            account.chooseRates();

            account.net = account.solar + account.incoming - account.services - account.sent;
            if (account.stored >= account.capacity - EPSILON) account.net = Math.min(0, account.net);
            if (account.stored <= EPSILON) account.net = Math.max(0, account.net);

            // The next event is a battery reaching empty, full or its reserve, a finished job or an armed beam.
            var boundary = account.net > EPSILON ? account.capacity : 0;
            if (account.net > EPSILON && account.stored < account.reserve - EPSILON) boundary = account.reserve;
            if (account.net < -EPSILON && account.stored > account.reserve + EPSILON) boundary = account.reserve;

            if (Math.abs(account.net) <= EPSILON) account.net = 0;
            if (Math.abs(account.net) > EPSILON)
                nextEvent = Math.min(nextEvent, now + Math.max(EPSILON, (boundary - account.stored) / account.net));

            for (var ref : account.jobSpeeds.keySet()) {
                var start = account.jobStarts.get(ref);
                nextEvent = Math.min(nextEvent, now + Math.max(EPSILON, (start.job.remaining() - start.fraction) / account.jobSpeeds.get(ref)));
            }
            if (account.readyAt > now) nextEvent = Math.min(nextEvent, account.readyAt);

            account.publish();
            context.schedule.powerSolved(account.state, account.poweredAntennas, account.stored, account.net, now);

            // The craft waiting on a machine can be a docked visitor.
            if (account.stored <= EPSILON) {
                for (var job : account.jobs.values())
                    if (job.rfPerTick() > 0) context.schedule.wake(job.operator());
            }

            for (var segment : account.segments) segment.powerAccount = account;
        }
    }

    /**
     * Collects the energy beamed to the ground since the last call.
     */
    private void accumulateGround() {

        var elapsed = Math.max(0, now - groundEpoch);
        if (elapsed > 0) {
            for (var account : groundLinks) {
                if (account.loaded && account.sent > 0)
                    groundEnergy.merge(new GroundLink(account.state, account.action, account.radius), account.sent * elapsed, Double::sum);
            }
        }

        groundEpoch = now;
    }

    /**
     * Delivers the collected energy to the receivers in the world, and reports what they couldn't take.
     */
    public void surface(MinecraftServer server) {

        accumulateGround();
        for (var entry : groundEnergy.entrySet()) {
            var link = entry.getKey();
            var incident = entry.getValue();
            var reception = SurfaceBeamData.get(server.overworld()).deliver(server.overworld(),
                    link.action.landingX(), link.action.landingZ(), link.radius, incident);

            // The craft may have changed its card since then.
            var current = accounts.get(link.source.rocket.getRocketId());
            if (current != null && link.action.equals(current.action)) {
                current.outgoing = incident > 0 ? reception.scaled(current.sent / incident) : BeamReception.EMPTY;
                current.publish();

                if (reception.accepted() < incident && current.sent > 0)
                    current.state.status = "status.oritech_space_age.surface_overflow";
            }
        }

        groundEnergy.clear();
    }

    public List<SurfaceBeam> surfaceTargets(MinecraftServer server) {

        var result = new ArrayList<SurfaceBeam>();
        for (var account : groundLinks) {
            if (!account.loaded || account.sent <= 0) continue;
            result.add(new SurfaceBeam(server.overworld().getHeightmapPos(Heightmap.Types.MOTION_BLOCKING,
                    new BlockPos(account.action.landingX(), 0, account.action.landingZ())), account.radius));
        }

        return result;
    }

    private record GroundLink(MissionState source, FlightPlanAction action, double radius) {
    }

    public record SurfaceBeam(BlockPos target, double radius) {
    }

    public record Report(double solar, double incoming, double sent, BeamReception outgoing, BeamReception receiving,
                         String reason, double services, double net) {

        public static final Codec<Report> CODEC = RecordCodecBuilder.create(i -> i.group(
                Codec.DOUBLE.fieldOf("solar").forGetter(Report::solar), Codec.DOUBLE.fieldOf("incoming").forGetter(Report::incoming),
                Codec.DOUBLE.fieldOf("sent").forGetter(Report::sent), BeamReception.CODEC.fieldOf("outgoing").forGetter(Report::outgoing),
                BeamReception.CODEC.fieldOf("receiving").forGetter(Report::receiving), Codec.STRING.fieldOf("reason").forGetter(Report::reason),
                Codec.DOUBLE.fieldOf("services").forGetter(Report::services), Codec.DOUBLE.fieldOf("net").forGetter(Report::net)
        ).apply(i, Report::new));
        public static final Report EMPTY = new Report(0, 0, 0, BeamReception.EMPTY, BeamReception.EMPTY, "", 0, 0);

        /**
         * Convert simulation-tick rates to the physical world-tick rates used by block screens.
         */
        public Report perWorldTick(int simulationSpeed) {

            return new Report(solar * simulationSpeed, incoming * simulationSpeed, sent * simulationSpeed,
                    outgoing.scaled(simulationSpeed), receiving.scaled(simulationSpeed), reason,
                    services * simulationSpeed, net * simulationSpeed);
        }

        public double accepted() {

            return outgoing.accepted();
        }

        public double overflow() {

            return Math.max(0, outgoing.incident() - outgoing.accepted());
        }
    }

    /**
     * Power budget of one parked craft. All of its segments share their batteries.
     */
    public final class Account {

        // craft
        private final MissionState state;
        private final FlightPlanAction action;
        private final SpacePowerHardware hardware;
        private final List<DynamicRocketSegment> segments;
        private final Map<DynamicRocketSegment, Double> baseline = new HashMap<>(); // RF per segment when the rates were solved
        private final int antennas;

        // jobs
        private final Map<HardwareRef, Job> jobs;
        private final Map<HardwareRef, Double> jobSpeeds = new LinkedHashMap<>(); // 1 is full speed
        private final Map<HardwareRef, JobStart> jobStarts = new LinkedHashMap<>();

        // fixed limits
        private final double capacity;
        private final double solar;
        private final double reserve;
        private final double readyAt;

        // solved rates in RF per tick
        private double stored;
        private double incoming;
        private double nextIncoming;
        private double services;
        private double sent;
        private BeamReception outgoing = BeamReception.EMPTY;
        private BeamReception receiving = BeamReception.EMPTY;
        private double net;

        // beam target
        private double radius;
        private boolean ground;
        private boolean loaded;
        private Account target;

        private int poweredAntennas;

        private Account(MissionState state) {

            this.state = state;
            action = state.action();
            hardware = state.rocket.powerHardware();
            antennas = state.rocket.hardware().values().stream().mapToInt(RocketHardware::antennas).sum();

            jobs = activeJobs(state);
            segments = state.rocket.getDynamicSegments().entrySet().stream().sorted(Map.Entry.comparingByKey())
                    .map(Map.Entry::getValue).toList();
            capacity = segments.stream().mapToDouble(segment -> segment.rfCapacity).sum();
            solar = SolarPower.output(state);
            reserve = capacity * (action != null && action.type() == ActionType.BEAM_POWER
                    ? action.settings().beam().reservePercent() : 0) / 100d;

            // A new beam card has to be armed first.
            if (action != null && action.type() == ActionType.BEAM_POWER && !action.id().equals(state.powerAction)) {
                state.powerAction = action.id();
                state.powerReadyAt = now + 1;
            }
            readyAt = action != null && action.type() == ActionType.BEAM_POWER ? state.powerReadyAt : now;
        }

        /**
         * Remembers the stored RF and job progress, which the solved rates continue from.
         */
        private void capture() {

            baseline.clear();
            jobStarts.clear();

            for (var ref : jobs.keySet()) {
                var machine = RocketProcessingService.controller(state.rocket, ref);
                if (machine == null || machine.nextJob() == null) continue;

                jobStarts.put(ref, new JobStart(machine.nextJob(), machine.workFraction));
                machine.powerClock = this;
                machine.powerRef = ref;
            }

            stored = 0;
            incoming = 0;
            for (var segment : segments) {
                var value = segment.rf();
                baseline.put(segment, value);
                stored += value;
            }
        }

        /**
         * RF of a segment right now. Segments fill up and drain one after another.
         */
        public double rf(DynamicRocketSegment segment) {

            var delta = net * Math.max(0, now - epoch);
            for (var current : segments) {
                var base = baseline.getOrDefault(current, current.availableRF + current.rfFraction());
                var change = delta >= 0 ? Math.min(delta, Math.max(0, current.rfCapacity - base)) : -Math.min(-delta, base);
                if (current == segment) return Math.max(0, base + change);
                delta -= change;
            }

            return segment.availableRF + segment.rfFraction();
        }

        /**
         * The job with its progress up to now.
         */
        public Job jobSnapshot(HardwareRef ref, Job current) {

            var start = jobStarts.get(ref);
            if (current == null || start == null || current != start.job) return current;

            var elapsed = start.job.elapsed() + start.fraction + (jobSpeeds.getOrDefault(ref, 0d) * Math.max(0, now - epoch));
            return start.job.progressed(Math.max(0, (int) Math.min(start.job.duration(), elapsed + 1e-9) - start.job.elapsed()));
        }

        /**
         * Progress towards the next full tick of the job.
         */
        public double jobFraction(HardwareRef ref, Job current) {

            var start = jobStarts.get(ref);
            if (current == null || start == null || current != start.job) return 0;

            var elapsed = start.job.elapsed() + start.fraction + (jobSpeeds.getOrDefault(ref, 0d) * Math.max(0, now - epoch));
            return Math.max(0, elapsed - Math.floor(elapsed + 1e-9));
        }

        private boolean settleJobs() {

            var completed = false;
            for (var entry : jobStarts.entrySet()) {
                var machine = RocketProcessingService.controller(state.rocket, entry.getKey());
                if (machine == null) continue;

                var projected = jobSnapshot(entry.getKey(), machine.nextJob());
                var fraction = jobFraction(entry.getKey(), machine.nextJob());
                machine.powerClock = null;

                if (projected == null) continue;

                machine.workFraction = Math.max(0, fraction);
                PhysicalCrafting.advance(machine, projected.elapsed() - machine.nextJob().elapsed(), id -> {
                    var source = context.craft.get(id);
                    return source == null ? null : source.rocket;
                });

                if (projected.elapsed() >= projected.duration()) {
                    completed = true;
                    context.schedule.wake(projected.operator());
                    context.schedule.wake(projected.source().rocket());
                    context.schedule.wake(state.rocket.getRocketId());
                }
            }

            return completed;
        }

        public void changed() {

            SpacePowerService.this.changed();
        }

        public double solarGeneration() {

            return solar;
        }

        public int poweredAntennas() {

            return poweredAntennas;
        }

        /**
         * Decides how much RF goes to antennas and jobs, and what is left to beam away.
         */
        private void chooseRates() {

            var supply = solar + incoming;
            var available = stored > EPSILON ? Double.POSITIVE_INFINITY : supply;

            poweredAntennas = Math.min(antennas, (int) Math.min(Integer.MAX_VALUE, available / SpaceBalance.ANTENNA_RF));
            services = Math.min(antennas * SpaceBalance.ANTENNA_RF, available);

            // At brownout the existing load absorbs supply; it cannot claim a fully powered antenna/job.
            // This keeps an undersupplied idle network at a stable rate instead of chattering at zero RF.
            jobSpeeds.clear();
            for (var entry : jobs.entrySet()) {
                var cost = entry.getValue().rfPerTick();
                var rate = cost <= 0 ? 1 : Math.min(1, Math.max(0, available - services) / cost);

                if (rate <= 0) continue;
                services += cost * rate;
                jobSpeeds.put(entry.getKey(), rate);
            }

            sent = 0;
            if (action == null || action.type() != ActionType.BEAM_POWER || !loaded || !ground && target == null
                    || capacity <= 0 || reserve >= capacity) return;

            // Above the reserve the battery helps out, at the reserve only the surplus is sent.
            var limit = hardware.throughput() / (ground ? speed : 1);
            if (stored > reserve + EPSILON) {
                sent = limit;
            } else if (stored >= reserve - EPSILON && now >= readyAt) {
                sent = Math.min(limit, Math.max(0, supply - services));
            }
        }

        private void publish() {

            var reason = sent > 0 && outgoing.incident() > outgoing.accepted() + EPSILON
                    ? ground ? "screen.oritech_space_age.beam.ground_overflow" : "screen.oritech_space_age.beam.space_overflow" : "";

            state.reportPower(new Report(solar, incoming, sent, outgoing, receiving, reason, services, net));
            if (action != null && action.type() == ActionType.BEAM_POWER) state.status = beamStatus();
        }

        private String beamStatus() {

            if (!loaded)
                return ground ? "status.oritech_space_age.beam_target_unloaded" : "status.oritech_space_age.beam_target_unavailable";
            if (hardware.throughput() <= 0) return "status.oritech_space_age.beam_no_aperture";
            if (sent <= EPSILON) return "status.oritech_space_age.beam_reserve";
            if (sent < hardware.throughput() / (ground ? speed : 1) - EPSILON)
                return "status.oritech_space_age.beam_source_limited";
            return "status.oritech_space_age.beaming";
        }

        private record JobStart(Job job, double fraction) {
        }
    }
}
