package rearth.oritech.spaceage.simulation;

import com.mojang.serialization.Codec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import net.minecraft.core.BlockPos;
import net.minecraft.core.GlobalPos;
import net.minecraft.core.UUIDUtil;
import net.minecraft.resources.Identifier;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.util.StringRepresentable;
import org.joml.Vector2f;
import rearth.oritech.spaceage.simulation.SpaceBalance.OrbitSlot;
import rearth.oritech.spaceage.simulation.flight.RocketFlightPlanRules;
import rearth.oritech.spaceage.simulation.flight.NavigationWaypoint;
import rearth.oritech.spaceage.simulation.mission.DockingTarget;
import rearth.oritech.spaceage.simulation.rocket.ActiveRocketData;
import rearth.oritech.spaceage.simulation.rocket.RocketPayloads;
import rearth.oritech.spaceage.simulation.rocket.StaticRocketSegment;
import rearth.oritech.spaceage.simulation.service.RocketServiceSettings;
import rearth.oritech.spaceage.simulation.survey.SurveyKnowledge;
import rearth.oritech.spaceage.simulation.survey.SurveyRules;
import rearth.oritech.spaceage.simulation.generation.AsteroidGenerator;
import rearth.oritech.spaceage.simulation.generation.AsteroidGenerator.Definitions;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;

/**
 * Owns one game-scaled solar system and the flight plans created inside it.
 * Positions use one shared two-dimensional orbital plane with the sun at the origin.
 */
public class SpaceSimulation {

    public static final UUID SUN_ID = UUID.fromString("00000000-0000-0000-0000-000000000002");
    public static final UUID MARS_ID = UUID.fromString("00000000-0000-0000-0000-000000000003");

    public static final Codec<SpaceSimulation> CODEC = RecordCodecBuilder.create(instance -> instance.group(
            UUIDUtil.STRING_CODEC.fieldOf("id").forGetter(simulation -> simulation.simulationId),
            SpaceObjects.SimulatedObject.CODEC.listOf().fieldOf("objects")
                    .forGetter(simulation -> simulation.nonCelestialObjects.values().stream()
                            .sorted(Comparator.comparing(object -> object.id)).toList()),
            StoredFlightPlan.CODEC.listOf().fieldOf("flight_plans")
                    .forGetter(simulation -> simulation.flightPlans.entrySet().stream()
                            .map(entry -> new StoredFlightPlan(entry.getKey(), entry.getValue())).toList()),
            SurveyKnowledge.CODEC.fieldOf("earth_knowledge").forGetter(simulation -> simulation.earthKnowledge),
            FleetCategories.Saved.CODEC.fieldOf("fleet_categories").forGetter(simulation -> simulation.fleetCategories.saved()),
            OrbitBand.CODEC.optionalFieldOf("completed_orbit").forGetter(simulation -> simulation.completedOrbit)
    ).apply(instance, SpaceSimulation::new));

    private static final SpaceObjects.SimulatedObject EARTH = celestial(SpaceObjects.EARTH_ID, SpaceObjects.ObjectType.EARTH,
            SpaceObjects.EARTH_X, 0, SpaceObjects.EARTH_RADIUS, 9.81f);
    private static final List<SpaceObjects.SimulatedObject> CELESTIAL_OBJECTS = List.of(
            celestial(SUN_ID, SpaceObjects.ObjectType.SUN, 0, 0, 250_000, 274),
            EARTH,
            celestial(MARS_ID, SpaceObjects.ObjectType.MARS, 5_000_000, 1_500_000, 45_000, 3.71f));

    public static final List<SpaceObjectData> GRAVITY_BODIES = CELESTIAL_OBJECTS.stream().map(SpaceSimulation::toData).toList();

    // knowledge and organisation shared by all craft of the owner
    public final SurveyKnowledge earthKnowledge;
    public final FleetCategories fleetCategories;

    // asteroids and survey regions
    private final Map<UUID, SpaceObjects.SimulatedObject> nonCelestialObjects = new HashMap<>();
    private final Set<SpaceObjects.Asteroid> activeAsteroids = new HashSet<>(); // only drifting and tethered asteroids need motion or tug checks

    private final UUID simulationId;
    private final Map<GlobalPos, FlightPlan> flightPlans = new HashMap<>(); // by assembler or launch ramp

    public Optional<OrbitBand> completedOrbit = Optional.empty();
    private List<SpaceObjectData> resourceBodies = List.of();

    private SpaceSimulation(UUID loadedSimulationId, List<SpaceObjects.SimulatedObject> loadedObjects,
                            List<StoredFlightPlan> loadedPlans, SurveyKnowledge knowledge, FleetCategories.Saved categories,
                            Optional<OrbitBand> completedOrbit) {

        this.completedOrbit = completedOrbit;
        earthKnowledge = knowledge;
        fleetCategories = new FleetCategories(categories);
        simulationId = loadedSimulationId;

        loadedObjects.forEach(this::addObject);
        loadedPlans.forEach(entry -> flightPlans.put(entry.assembler(), entry.plan()));
    }

    public SpaceSimulation() {

        this(UUID.randomUUID().getMostSignificantBits(), AsteroidGenerator.defaults());
    }

    public SpaceSimulation(long seed, Definitions definitions) {

        simulationId = UUID.randomUUID();
        earthKnowledge = new SurveyKnowledge();
        fleetCategories = new FleetCategories();

        AsteroidGenerator.generate(seed, definitions).forEach(this::addObject);
        nameAsteroids();
    }

    private static SpaceObjects.SimulatedObject celestial(UUID id, SpaceObjects.ObjectType type, float x, float y,
                                                          float radius, float gravity) {

        var object = new SpaceObjects.SimulatedObject(id, type);
        object.currentPosition = new Vector2f(x, y);
        object.radius = radius;
        object.surfaceGravity = gravity;
        object.currentState = SpaceObjects.DetectionState.PRECISE;
        return object;
    }

    private static SpaceObjectData toData(SpaceObjects.SimulatedObject object) {

        var velocity = object instanceof SpaceObjects.MovableSimulatedObject movable
                ? movable.velocity : new Vector2f();
        var mass = object instanceof SpaceObjects.MovableSimulatedObject movable ? movable.weight : 0;
        var materials = object instanceof SpaceObjects.Asteroid asteroid ? asteroid.materials : List.<SpaceObjects.AsteroidMaterial>of();

        return new SpaceObjectData(object.id, object.type, object.currentPosition.x,
                object.currentPosition.y, velocity.x, velocity.y, object.radius, object.surfaceGravity,
                mass, object.currentState, object.name, materials, object.surveyHalfAngle,
                object instanceof SpaceObjects.Asteroid asteroid ? asteroid.tugId : FlightPlanAction.NO_TARGET,
                object instanceof SpaceObjects.Asteroid asteroid && asteroid.strange);
    }

    /**
     * Distance to keep between the centers of two fragments.
     */
    private static double fragmentClearance(double firstRadius, double secondRadius) {

        return Math.max(SpaceBalance.ASTEROID_FRAGMENT_MIN_SEPARATION,
                (firstRadius + secondRadius) * SpaceBalance.ASTEROID_FRAGMENT_RADIUS_SPACING);
    }

    private static String fragmentName(String parent, boolean destroyed, int number) {

        return destroyed ? "Fragment " + number + " of destroyed " + parent : parent + " impact fragment " + number;
    }

    private void addObject(SpaceObjects.SimulatedObject object) {

        nonCelestialObjects.put(object.id, object);
        if (object instanceof SpaceObjects.Asteroid asteroid && (asteroid.velocity.lengthSquared() > 0
                || !asteroid.tugId.equals(FlightPlanAction.NO_TARGET))) activeAsteroids.add(asteroid);
    }

    public UUID id() {

        return simulationId;
    }

    private void nameAsteroids() {

        // Sort by ID so the same seed always produces the same names.
        var asteroids = nonCelestialObjects.values().stream()
                .filter(object -> object.type == SpaceObjects.ObjectType.ASTEROID)
                .sorted(Comparator.comparing(object -> object.id)).toList();

        for (int index = 0; index < asteroids.size(); index++) {
            var asteroid = asteroids.get(index);
            if (asteroid.name.isBlank()) asteroid.name = "Asteroid " + String.format(Locale.ROOT, "%03d", index + 1);
        }
    }

    public FlightPlannerSnapshot createFlightPlannerSnapshot(GlobalPos assemblerPosition, UUID rocketId) {

        var objects = createMapObjectData();
        return new FlightPlannerSnapshot(simulationId, rocketId, objects,
                flightPlans.getOrDefault(assemblerPosition, FlightPlan.empty()));
    }

    /**
     * The plan stored for an assembler or launch ramp, or an empty plan.
     */
    public FlightPlan flightPlan(GlobalPos position) {

        return flightPlans.getOrDefault(position, FlightPlan.empty());
    }

    /**
     * Everything known on Earth.
     */
    public List<SpaceObjectData> createObjectData() {

        return knownObjects(earthKnowledge);
    }

    /**
     * What a craft or station with this knowledge can see. Asteroids stay hidden inside their survey region until scanned.
     */
    public List<SpaceObjectData> knownObjects(SurveyKnowledge knowledge) {

        return knownObjects(knowledge, false);
    }

    /**
     * Everything known on Earth, including the regions that were already surveyed.
     */
    public List<SpaceObjectData> createMapObjectData() {

        return knownObjects(earthKnowledge, true);
    }

    private List<SpaceObjectData> knownObjects(SurveyKnowledge knowledge, boolean includeSurveyedRegions) {

        var truth = truth();
        var asteroids = truth.stream().filter(object -> object.type() == SpaceObjects.ObjectType.ASTEROID).toList();
        var debrisFields = nonCelestialObjects.values().stream()
                .filter(object -> object.type == SpaceObjects.ObjectType.SURVEY_REGION && object.sourceField == null)
                .map(SpaceSimulation::toData).toList();

        var visible = new ArrayList<SpaceObjectData>();
        for (var object : truth) {
            switch (object.type()) {
                case ASTEROID -> {
                    if (knowledge.precise(object.id())) visible.add(knowledge.contact(object));
                }
                case SURVEY_REGION -> {
                    var occupied = false;
                    var unsurveyed = false;
                    for (var asteroid : asteroids) {
                        if (!SurveyRules.contains(object, asteroid.x(), asteroid.y())) continue;
                        occupied = true;

                        if (knowledge.precise(asteroid.id())) continue;

                        // Fragments belong to their debris field, so an impact never hides the surveyed region around it.
                        if (debrisFields.stream().anyMatch(debris -> debris.radius() < object.radius()
                                && SurveyRules.contains(debris, asteroid.x(), asteroid.y()))) continue;

                        unsurveyed = true;
                        break;
                    }

                    // Empty regions stay hidden, and surveyed ones are only shown on the map.
                    if (unsurveyed) {
                        visible.add(object);
                    } else if (occupied && includeSurveyedRegions) {
                        visible.add(object.withDetectionState(SpaceObjects.DetectionState.SURVEYED));
                    }
                }
                default -> visible.add(object);
            }
        }

        visible.sort(Comparator.comparing(SpaceObjectData::type).thenComparing(SpaceObjectData::id));
        return List.copyOf(visible);
    }

    /**
     * All objects at their real positions, whether they were discovered or not.
     */
    public List<SpaceObjectData> truth() {

        var objects = new ArrayList<SpaceObjectData>();
        objects.addAll(GRAVITY_BODIES);
        objects.addAll(resourceBodies);
        nonCelestialObjects.values().stream().map(SpaceSimulation::toData).forEach(objects::add);

        objects.sort(Comparator.comparing(SpaceObjectData::type).thenComparing(SpaceObjectData::id));
        return objects;
    }

    public void setResourceBodies(List<SpaceObjectData> bodies) {

        resourceBodies = List.copyOf(bodies);
    }

    public void tickAsteroids(ServerLevel level, Set<UUID> attached) {

        tickAsteroids(level, attached, 1);
    }

    /**
     * Moves all drifting asteroids, and drops the ones reaching Earth.
     */
    void tickAsteroids(ServerLevel level, Set<UUID> attached, long ticks) {

        if (activeAsteroids.isEmpty()) return;

        var seconds = (double) ticks / SpaceBalance.TICKS_PER_SECOND;
        var iterator = activeAsteroids.iterator();

        while (iterator.hasNext()) {
            var asteroid = iterator.next();
            if (attached.contains(asteroid.id)) continue;

            asteroid.tugId = FlightPlanAction.NO_TARGET;
            // Asteroids that came to rest don't need any more updates.
            if (asteroid.velocity.lengthSquared() == 0) {
                iterator.remove();
                continue;
            }
            // Remember the previous state, in case the asteroid has to wait for its landing area.
            var previousX = asteroid.currentPosition.x;
            var previousY = asteroid.currentPosition.y;
            var previousVx = asteroid.velocity.x;
            var previousVy = asteroid.velocity.y;

            var speed = asteroid.velocity.length();
            var distance = AsteroidMotion.distanceFactor(speed, seconds);

            // Retain sub-float movement at large map coordinates, especially as the asteroid slows down.
            var dx = asteroid.velocity.x * distance + asteroid.driftRemainderX;
            var dy = asteroid.velocity.y * distance + asteroid.driftRemainderY;
            asteroid.currentPosition.add((float) dx, (float) dy);
            asteroid.driftRemainderX = dx - (asteroid.currentPosition.x - previousX);
            asteroid.driftRemainderY = dy - (asteroid.currentPosition.y - previousY);

            var drag = AsteroidMotion.velocityFactor(speed, seconds);
            asteroid.velocity.mul((float) drag);

            if (SpaceObjects.earthAltitude(asteroid.currentPosition.x, asteroid.currentPosition.y) > 0) continue;

            // It hit Earth. Without a landing target, the side it hit decides where it comes down.
            var action = asteroid.landing != null ? asteroid.landing
                    : AsteroidImpactRules.landingAt(asteroid.currentPosition.x - SpaceObjects.EARTH_X, asteroid.currentPosition.y);
            var pos = new BlockPos(action.landingX() + action.landingOffsetX(), 0, action.landingZ() + action.landingOffsetZ());

            // Hold it above the surface until the landing area is loaded.
            if (!level.hasChunkAt(pos)) {
                asteroid.currentPosition.set(previousX, previousY);
                asteroid.velocity.set(previousVx, previousVy);
                asteroid.driftRemainderX = 0;
                asteroid.driftRemainderY = 0;
                continue;
            }

            var impact = AsteroidImpactRules.predictArrival(0, toData(EARTH), asteroid.velocity.length(), toData(asteroid), action);
            AsteroidDeliveries.get(level).enqueue(level, impact, true, null);
            iterator.remove();
            nonCelestialObjects.remove(asteroid.id);
            earthKnowledge.forget(asteroid.id);
        }
    }

    public Optional<SpaceObjectData> asteroidData(UUID id) {

        return nonCelestialObjects.get(id) instanceof SpaceObjects.Asteroid asteroid
                ? Optional.of(toData(asteroid)) : Optional.empty();
    }

    /**
     * Keeps a carried asteroid at the position of its craft.
     */
    public void moveAttached(UUID id, double x, double y, double vx, double vy, UUID tug) {

        if (!(nonCelestialObjects.get(id) instanceof SpaceObjects.Asteroid asteroid)) return;

        asteroid.currentPosition.set((float) x, (float) y);
        asteroid.velocity.set((float) vx, (float) vy);
        asteroid.tugId = tug;
        asteroid.driftRemainderX = 0;
        asteroid.driftRemainderY = 0;
        activeAsteroids.add(asteroid);
    }

    /**
     * Lets go of a carried asteroid. The landing settings decide where it comes down if it reaches Earth.
     */
    public void releaseAsteroid(UUID id, double x, double y, double vx, double vy, FlightPlanAction landing) {

        moveAttached(id, x, y, vx, vy, FlightPlanAction.NO_TARGET);
        if (nonCelestialObjects.get(id) instanceof SpaceObjects.Asteroid asteroid) asteroid.landing = landing;
    }

    /**
     * Splits fragments off an asteroid or resource body, and returns the debris field containing them.
     */
    public UUID applyAsteroidImpact(UUID targetId, AsteroidImpactRules.ImpactPrediction impact) {

        var target = truth().stream().filter(object -> object.id().equals(targetId)).findFirst().orElse(null);
        if (target == null || target.strange() || impact.fragments().isEmpty()) return null;

        var infinite = target.type() == SpaceObjects.ObjectType.RESOURCE_BODY;
        if (!infinite && target.type() != SpaceObjects.ObjectType.ASTEROID) return null;

        // Resource bodies never run out, only asteroids can be destroyed.
        var destroyed = !infinite && impact.remainingTargetMass() <= 0;
        if (destroyed) earthKnowledge.forget(targetId);

        var targetPosition = new Vector2f(target.x(), target.y());
        var targetName = target.name().isBlank() ? "Unnamed asteroid" : target.name();
        // Natural regions stay. Impacts within an earlier debris field extend it, so its unscanned fragments remain reachable.
        var debris = nonCelestialObjects.values().stream()
                .filter(object -> object.type == SpaceObjects.ObjectType.SURVEY_REGION && object.sourceField == null
                        && SurveyRules.contains(toData(object), targetPosition.x, targetPosition.y))
                .min(Comparator.<SpaceObjects.SimulatedObject>comparingDouble(object -> object.radius).thenComparing(object -> object.id))
                .orElseGet(() -> {
                    var created = new SpaceObjects.SimulatedObject(UUID.randomUUID(), SpaceObjects.ObjectType.SURVEY_REGION);
                    created.currentPosition = new Vector2f(targetPosition);
                    created.radius = 8_000;
                    created.currentState = SpaceObjects.DetectionState.PRECISE;
                    return created;
                });

        // Spread the fragments in a ring around the target, wide enough to keep them apart from it and each other.
        var largest = impact.fragments().stream()
                .mapToDouble(fragment -> Math.max(fragment.radius(), AsteroidShape.size(fragment.materials()).radius()))
                .max().orElse(0);
        var clearance = Math.max(SpaceBalance.ASTEROID_FRAGMENT_MIN_SEPARATION,
                largest * 2 * SpaceBalance.ASTEROID_FRAGMENT_RADIUS_SPACING);
        // Resource bodies use planet models; their parent radius does not receive asteroid-icon enlargement.
        var offset = Math.max(SpaceBalance.ASTEROID_FRAGMENT_MIN_SEPARATION,
                target.radius() * (infinite ? 1.25 : SpaceBalance.ASTEROID_FRAGMENT_RADIUS_SPACING)
                        + largest * SpaceBalance.ASTEROID_FRAGMENT_RADIUS_SPACING);
        if (impact.fragments().size() > 1)
            offset = Math.max(offset, clearance / (2 * Math.sin(Math.PI / impact.fragments().size())));

        var names = nonCelestialObjects.values().stream().map(object -> object.name).collect(Collectors.toSet());
        for (int index = 0; index < impact.fragments().size(); index++) {
            var fragment = impact.fragments().get(index);
            var child = new SpaceObjects.Asteroid();
            var angle = index * Math.PI * 2 / impact.fragments().size();

            var childRadius = Math.max(fragment.radius(), AsteroidShape.size(fragment.materials()).radius());

            // Push the fragment outwards until no other asteroid is in the way.
            var childOffset = offset;
            while (true) {
                child.currentPosition = new Vector2f(targetPosition)
                        .add((float) (Math.cos(angle) * childOffset), (float) (Math.sin(angle) * childOffset));
                var blocking = nonCelestialObjects.values().stream().filter(object -> object instanceof SpaceObjects.Asteroid)
                        .filter(object -> child.currentPosition.distance(object.currentPosition) < fragmentClearance(childRadius, object.radius) - 1)
                        .findFirst().orElse(null);
                if (blocking == null) break;
                childOffset += fragmentClearance(childRadius, blocking.radius);
            }

            child.weight = fragment.mass();
            child.radius = fragment.radius();
            child.materials = fragment.materials();
            child.surfaceGravity = target.surfaceGravity() * child.radius / target.radius();

            // Count up until the name is unique.
            var number = index + 1;
            child.name = fragmentName(targetName, destroyed, number);
            while (names.contains(child.name)) child.name = fragmentName(targetName, destroyed, ++number);
            names.add(child.name);

            debris.radius = Math.max(debris.radius, debris.currentPosition.distance(child.currentPosition) + childRadius * 1.5f);
            addObject(child);
        }

        if (destroyed) {
            activeAsteroids.remove(nonCelestialObjects.remove(targetId));
            // The asteroid survived, so remove what was broken off.
        } else if (nonCelestialObjects.get(targetId) instanceof SpaceObjects.Asteroid asteroid) {
            double fraction = impact.remainingTargetMass() / asteroid.weight;
            asteroid.weight = impact.remainingTargetMass();
            asteroid.surfaceGravity *= (float) Math.cbrt(fraction);

            asteroid.materials = asteroid.materials.stream().map(material -> {
                var removed = impact.fragments().stream().flatMap(fragment -> fragment.materials().stream())
                        .filter(part -> part.block().equals(material.block()))
                        .mapToInt(SpaceObjects.AsteroidMaterial::amount).sum();
                return new SpaceObjects.AsteroidMaterial(material.block(), material.amount() - removed);
            }).filter(material -> material.amount() > 0).toList();

            asteroid.radius = AsteroidShape.size(asteroid.materials).radius();
        }

        debris.name = destroyed ? "Debris field of destroyed " + targetName : "Impact debris near " + targetName;
        addObject(debris);
        return debris.id;
    }

    /**
     * A carried asteroid lands with its craft, whose own impact already handled the explosion.
     */
    public void recoverAsteroid(ServerLevel level, UUID id, AsteroidImpactRules.ImpactPrediction impact, BlockPos rocketTop) {

        if (nonCelestialObjects.get(id) instanceof SpaceObjects.Asteroid asteroid) {
            nonCelestialObjects.remove(id);
            activeAsteroids.remove(asteroid);
            earthKnowledge.forget(id);
            AsteroidDeliveries.get(level).enqueue(level, impact, false, rocketTop);
        }
    }

    /**
     * Stores a plan for an assembler or launch ramp. Returns whether it changed.
     */
    public boolean updateFlightPlan(GlobalPos assemblerPosition, FlightPlan plan, ActiveRocketData rocket) {

        if (plan.branches().size() > RocketFlightPlanRules.MAX_BRANCHES
                || plan.branches().stream().mapToInt(b -> b.actions().size()).sum() > RocketFlightPlanRules.MAX_ACTIONS * 2)
            return false;

        var validated = RocketFlightPlanRules.inspect(plan, rocket, createObjectData(), true, null).plan();
        return !validated.equals(flightPlans.put(assemblerPosition, validated));
    }

    public enum ActionAddonType implements StringRepresentable {

        DISTANCE_FROM_TARGET(50_000),
        TIME_BEFORE_ARRIVAL(120),
        DESIRED_UNCERTAINTY(256),
        ALTITUDE_BELOW(5_000),
        ALTITUDE_ABOVE(5_000),
        DURATION(1200),
        LOW_RF(10),
        LOW_FUEL(10);

        public static final Codec<ActionAddonType> CODEC = StringRepresentable.fromEnum(ActionAddonType::values);

        private final int defaultValue;

        ActionAddonType(int defaultValue) {

            this.defaultValue = defaultValue;
        }

        public int defaultValue() {

            return defaultValue;
        }

        public boolean isNavigationCondition() {

            return this == DISTANCE_FROM_TARGET || this == TIME_BEFORE_ARRIVAL || this == DESIRED_UNCERTAINTY || isAltitude();
        }

        public boolean isAltitude() {

            return this == ALTITUDE_BELOW || this == ALTITUDE_ABOVE;
        }

        public boolean altitudeReached(double altitude, double threshold) {

            return this == ALTITUDE_ABOVE ? altitude >= threshold - 1e-7 : altitude <= threshold + 1e-7;
        }

        public boolean isMaintainPositionCondition() {

            return this == LOW_RF || this == LOW_FUEL;
        }

        public boolean isStationaryCondition() {

            return isMaintainPositionCondition() || this == DURATION;
        }

        @Override
        public String getSerializedName() {

            return name().toLowerCase(Locale.ROOT);
        }
    }

    public enum ActionType implements StringRepresentable {

        SCAN,
        TRANSMIT_INFORMATION,
        NAVIGATE_TO,
        CONNECT_ASTEROID,
        DECOUPLE,
        DISCONNECT_BOOSTER,
        MAINTAIN_POSITION,
        BEAM_POWER,
        EXPLODE,
        PROCESS,
        DOCK,
        UNDOCK,
        // Releases a carried cube-sat like a decouple. Its single segment reference holds the cube's cell in the host.
        DEPLOY_CUBESAT;

        public static final Codec<ActionType> CODEC = StringRepresentable.fromEnum(ActionType::values);

        /**
         * Stationary cards that run until a duration or resource condition ends them.
         */
        public boolean stationKeeping() {

            return this == MAINTAIN_POSITION || this == BEAM_POWER;
        }

        @Override
        public String getSerializedName() {

            return name().toLowerCase(Locale.ROOT);
        }
    }

    public enum OrbitBand implements StringRepresentable {

        SURFACE(0),
        TIGHT(1_000),
        LOW(10_000),
        MEDIUM(30_000),
        HIGH(60_000),
        SOLAR(250_000);

        public static final Codec<OrbitBand> CODEC = StringRepresentable.fromEnum(OrbitBand::values);

        private final double altitude;

        OrbitBand(double altitude) {

            this.altitude = altitude;
        }

        @Override
        public String getSerializedName() {

            return name().toLowerCase(Locale.ROOT);
        }

        public double altitude() {

            return altitude;
        }
    }

    public enum ArrivalVelocityMode implements StringRepresentable {

        ZERO,
        MAXIMUM,
        CUSTOM;

        public static final Codec<ArrivalVelocityMode> CODEC = StringRepresentable.fromEnum(ArrivalVelocityMode::values);

        @Override
        public String getSerializedName() {

            return name().toLowerCase(Locale.ROOT);
        }
    }

    public record SpaceObjectData(UUID id, SpaceObjects.ObjectType type, float x, float y,
                                  float velocityX, float velocityY, float radius,
                                  float surfaceGravity, float mass,
                                  SpaceObjects.DetectionState detectionState, String name,
                                  List<SpaceObjects.AsteroidMaterial> materials, float surveyHalfAngle, UUID tugId,
                                  boolean strange) {

        public static final Codec<SpaceObjectData> CODEC = RecordCodecBuilder.create(i -> i.group(
                UUIDUtil.STRING_CODEC.fieldOf("id").forGetter(SpaceObjectData::id),
                SpaceObjects.ObjectType.CODEC.fieldOf("type").forGetter(SpaceObjectData::type),
                Codec.FLOAT.fieldOf("x").forGetter(SpaceObjectData::x), Codec.FLOAT.fieldOf("y").forGetter(SpaceObjectData::y),
                Codec.FLOAT.fieldOf("vx").forGetter(SpaceObjectData::velocityX), Codec.FLOAT.fieldOf("vy").forGetter(SpaceObjectData::velocityY),
                Codec.FLOAT.fieldOf("radius").forGetter(SpaceObjectData::radius), Codec.FLOAT.fieldOf("gravity").forGetter(SpaceObjectData::surfaceGravity),
                Codec.FLOAT.fieldOf("mass").forGetter(SpaceObjectData::mass),
                SpaceObjects.DetectionState.CODEC.fieldOf("detection").forGetter(SpaceObjectData::detectionState),
                Codec.STRING.fieldOf("name").forGetter(SpaceObjectData::name),
                SpaceObjects.AsteroidMaterial.CODEC.listOf().fieldOf("materials").forGetter(SpaceObjectData::materials),
                Codec.FLOAT.fieldOf("survey_half_angle").forGetter(SpaceObjectData::surveyHalfAngle),
                UUIDUtil.STRING_CODEC.fieldOf("tug").forGetter(SpaceObjectData::tugId),
                Codec.BOOL.fieldOf("strange").forGetter(SpaceObjectData::strange)
        ).apply(i, SpaceObjectData::new));

        public SpaceObjectData(UUID id, SpaceObjects.ObjectType type, float x, float y,
                               float velocityX, float velocityY, float radius, float surfaceGravity, float mass,
                               SpaceObjects.DetectionState detectionState, String name, List<SpaceObjects.AsteroidMaterial> materials, float surveyHalfAngle) {

            this(id, type, x, y, velocityX, velocityY, radius, surfaceGravity, mass, detectionState, name, materials,
                    surveyHalfAngle, FlightPlanAction.NO_TARGET, false);
        }

        public SpaceObjectData(UUID id, SpaceObjects.ObjectType type, float x, float y,
                               float velocityX, float velocityY, float radius, float surfaceGravity, float mass,
                               SpaceObjects.DetectionState detectionState, String name, List<SpaceObjects.AsteroidMaterial> materials) {

            this(id, type, x, y, velocityX, velocityY, radius, surfaceGravity, mass, detectionState, name, materials, 0);
        }

        public SpaceObjectData(UUID id, SpaceObjects.ObjectType type, float x, float y, float radius,
                               float surfaceGravity, SpaceObjects.DetectionState detectionState) {

            this(id, type, x, y, 0, 0, radius, surfaceGravity, 0, detectionState, "", List.of());
        }

        public SpaceObjectData {

            materials = List.copyOf(materials);
            if (type == SpaceObjects.ObjectType.ASTEROID && AsteroidShape.volume(materials) > 0) {
                radius = strange ? DeityEgg.RADIUS : AsteroidShape.size(materials).radius();
                mass = DenseOres.mass(materials);
            }
        }

        public SpaceObjectData withMotion(double x, double y, double vx, double vy) {

            return new SpaceObjectData(id, type, (float) x, (float) y, (float) vx, (float) vy, radius, surfaceGravity, mass,
                    detectionState, name, materials, surveyHalfAngle, tugId, strange);
        }

        public SpaceObjectData withTug(UUID tug) {

            return new SpaceObjectData(id, type, x, y, velocityX, velocityY, radius, surfaceGravity, mass,
                    detectionState, name, materials, surveyHalfAngle, tug, strange);
        }

        private SpaceObjectData withDetectionState(SpaceObjects.DetectionState state) {

            return new SpaceObjectData(id, type, x, y, velocityX, velocityY, radius, surfaceGravity, mass,
                    state, name, materials, surveyHalfAngle, tugId, strange);
        }

        public double xAt(double seconds) {

            return x + velocityX * motionTime(seconds);
        }

        public double yAt(double seconds) {

            return y + velocityY * motionTime(seconds);
        }

        public double velocityXAt(double seconds) {

            return velocityX * velocityScale(seconds);
        }

        public double velocityYAt(double seconds) {

            return velocityY * velocityScale(seconds);
        }

        private double velocityScale(double seconds) {

            return type == SpaceObjects.ObjectType.ASTEROID && tugId.equals(FlightPlanAction.NO_TARGET)
                    ? AsteroidMotion.velocityFactor(Math.hypot(velocityX, velocityY), seconds) : 1;
        }

        private double motionTime(double seconds) {

            return type == SpaceObjects.ObjectType.ASTEROID && tugId.equals(FlightPlanAction.NO_TARGET)
                    ? AsteroidMotion.distanceFactor(Math.hypot(velocityX, velocityY), seconds) : seconds;
        }
    }

    public record FlightPlannerSnapshot(UUID simulationId, UUID rocketId,
                                        List<SpaceObjectData> objects, FlightPlan plan, List<DockingTarget> stations,
                                        List<OrbitSlot> occupiedSlots, double coverageAltitude) {

        public FlightPlannerSnapshot(UUID simulationId, UUID rocketId, List<SpaceObjectData> objects, FlightPlan plan,
                                     List<DockingTarget> stations, List<OrbitSlot> occupiedSlots) {

            this(simulationId, rocketId, objects, plan, stations, occupiedSlots, RocketFlightPlanRules.UNLIMITED_COVERAGE);
        }

        public FlightPlannerSnapshot(UUID simulationId, UUID rocketId, List<SpaceObjectData> objects, FlightPlan plan) {

            this(simulationId, rocketId, objects, plan, List.of());
        }

        public FlightPlannerSnapshot(UUID simulationId, UUID rocketId, List<SpaceObjectData> objects, FlightPlan plan,
                                     List<DockingTarget> stations) {

            this(simulationId, rocketId, objects, plan, stations, List.of());
        }

        public FlightPlannerSnapshot {

            objects = List.copyOf(objects);
            stations = List.copyOf(stations);
            occupiedSlots = List.copyOf(occupiedSlots);
        }

        public FlightPlannerSnapshot withStations(List<DockingTarget> stations) {

            return new FlightPlannerSnapshot(simulationId, rocketId, objects, plan, stations, occupiedSlots, coverageAltitude);
        }

        public FlightPlannerSnapshot withOrbitSlots(List<OrbitSlot> occupiedSlots) {

            return new FlightPlannerSnapshot(simulationId, rocketId, objects, plan, stations, occupiedSlots, coverageAltitude);
        }

        public FlightPlannerSnapshot withCoverage(double coverageAltitude) {

            return new FlightPlannerSnapshot(simulationId, rocketId, objects, plan, stations, occupiedSlots, coverageAltitude);
        }

        public FlightPlan resolvedPlan(FlightPlan draft) {

            return SpaceBalance.resolveOrbitSlots(draft, occupiedSlots);
        }

        public List<SpaceObjectData> mapObjects() {

            var result = new ArrayList<>(objects);
            result.addAll(NavigationWaypoint.targets(plan));
            stations.stream().filter(t -> !t.id().equals(rocketId)).map(DockingTarget::point).forEach(result::add);
            return List.copyOf(result);
        }
    }

    private record StoredFlightPlan(GlobalPos assembler, FlightPlan plan) {

        private static final Codec<StoredFlightPlan> CODEC = RecordCodecBuilder.create(instance -> instance.group(
                GlobalPos.CODEC.fieldOf("assembler").forGetter(StoredFlightPlan::assembler),
                FlightPlan.CODEC.fieldOf("plan").forGetter(StoredFlightPlan::plan)
        ).apply(instance, StoredFlightPlan::new));
    }

    /**
     * Stable segment identity for plans applied to another rocket built at the same relative positions.
     */
    public record SegmentRef(BlockPos anchor) {

        public static final Codec<SegmentRef> CODEC = BlockPos.CODEC.xmap(SegmentRef::new, SegmentRef::anchor);

        public static SegmentRef of(StaticRocketSegment segment) {

            return new SegmentRef(segment.planAnchor());
        }

        /**
         * Bottom-to-top order behind the default S1, S2, ... segment names.
         */
        public static List<SegmentRef> displayOrder(ActiveRocketData rocket) {

            return rocket.getStaticSegments().values().stream().map(SegmentRef::of)
                    .sorted(Comparator.comparingInt((SegmentRef ref) -> ref.anchor().getY())
                            .thenComparingInt(ref -> ref.anchor().getX())
                            .thenComparingInt(ref -> ref.anchor().getZ()))
                    .toList();
        }

        public static String defaultName(SegmentRef ref, ActiveRocketData rocket) {

            var index = displayOrder(rocket).indexOf(ref);
            if (index >= 0) return "S" + (index + 1);

            // Segments of carried cube-sats are numbered within their cube.
            var payload = RocketPayloads.owner(rocket, ref);
            if (payload == null) return "?";

            var cube = payload.getValue();
            var cubeIndex = displayOrder(RocketPayloads.unfold(payload.getKey(), cube)).indexOf(ref);
            return (cube.name().isBlank() ? "Cube" : cube.name()) + " S" + (cubeIndex + 1);
        }
    }

    /**
     * Configuration follows the segment's relative anchor so reusable plans still match an identical rocket.
     */
    public record SegmentConfiguration(SegmentRef segment, String name, boolean booster,
                                       List<Integer> engineStages) {

        public static final Codec<SegmentConfiguration> CODEC = RecordCodecBuilder.create(instance -> instance.group(
                SegmentRef.CODEC.fieldOf("segment").forGetter(SegmentConfiguration::segment),
                Codec.STRING.fieldOf("name").forGetter(SegmentConfiguration::name),
                Codec.BOOL.fieldOf("booster").forGetter(SegmentConfiguration::booster),
                Codec.INT.listOf().fieldOf("engine_stages").forGetter(SegmentConfiguration::engineStages)
        ).apply(instance, SegmentConfiguration::new));

        public SegmentConfiguration {

            engineStages = List.copyOf(engineStages);
        }

        public boolean usesEnginesDuring(int stage) {

            return engineStages.contains(stage);
        }

        public int lastEngineStage() {

            return engineStages.stream().mapToInt(Integer::intValue).max().orElse(0);
        }

        public SegmentConfiguration withName(String newName) {

            return new SegmentConfiguration(segment, newName, booster, engineStages);
        }

        public SegmentConfiguration withBooster(boolean newBooster) {

            return new SegmentConfiguration(segment, name, newBooster, engineStages);
        }

        public SegmentConfiguration withEngineStages(List<Integer> newEngineStages) {

            return new SegmentConfiguration(segment, name, booster, newEngineStages);
        }
    }

    public record FlightPlan(List<FlightPlanBranch> branches, List<SegmentConfiguration> segmentConfigurations,
                             String name, String category) {

        public static final Codec<FlightPlan> CODEC = RecordCodecBuilder.create(instance -> instance.group(
                FlightPlanBranch.CODEC.listOf().fieldOf("branches").forGetter(FlightPlan::branches),
                SegmentConfiguration.CODEC.listOf().fieldOf("segments")
                        .forGetter(FlightPlan::segmentConfigurations),
                Codec.STRING.fieldOf("name").forGetter(FlightPlan::name),
                Codec.STRING.fieldOf("category").forGetter(FlightPlan::category)
        ).apply(instance, FlightPlan::new));

        public FlightPlan {

            branches = List.copyOf(branches);
            segmentConfigurations = List.copyOf(segmentConfigurations);
        }

        public FlightPlan(List<FlightPlanBranch> branches, List<SegmentConfiguration> segmentConfigurations, String name) {

            this(branches, segmentConfigurations, name, "");
        }

        public FlightPlan(List<FlightPlanBranch> branches, List<SegmentConfiguration> segmentConfigurations) {

            this(branches, segmentConfigurations, "");
        }

        public static FlightPlan empty() {

            return new FlightPlan(List.of(FlightPlanBranch.root()), List.of(), "");
        }

        public FlightPlanBranch root() {

            return branches.stream().filter(FlightPlanBranch::isRoot).findFirst()
                    .orElseGet(FlightPlanBranch::root);
        }

        /**
         * The first editable card of the root program; generated booster markers are skipped.
         */
        public FlightPlanAction currentAction() {

            return root().actions().stream().filter(action -> !action.isGenerated()).findFirst().orElse(null);
        }

        public FlightPlan withBranches(List<FlightPlanBranch> newBranches) {

            return new FlightPlan(newBranches, segmentConfigurations, name, category);
        }

        public FlightPlan withSegmentConfigurations(List<SegmentConfiguration> newConfigurations) {

            return new FlightPlan(branches, newConfigurations, name, category);
        }

        public FlightPlan withName(String newName) {

            return new FlightPlan(branches, segmentConfigurations, newName, category);
        }

        public FlightPlan withCategory(String newCategory) {

            return new FlightPlan(branches, segmentConfigurations, name, newCategory);
        }

        public SegmentConfiguration configurationFor(SegmentRef segment) {

            return segmentConfigurations.stream().filter(configuration -> configuration.segment().equals(segment))
                    .findFirst().orElse(new SegmentConfiguration(segment, "", false, List.of(1)));
        }
    }

    /**
     * Branches stay flat because this makes timeline editing and network serialization easy to follow.
     */
    public record FlightPlanBranch(UUID id, UUID parentSeparationAction, List<FlightPlanAction> actions) {

        public static final UUID NO_PARENT = new UUID(0, 1);

        public static final Codec<FlightPlanBranch> CODEC = RecordCodecBuilder.create(instance -> instance.group(
                UUIDUtil.STRING_CODEC.fieldOf("id").forGetter(FlightPlanBranch::id),
                UUIDUtil.STRING_CODEC.fieldOf("parent_action").forGetter(FlightPlanBranch::parentSeparationAction),
                FlightPlanAction.CODEC.listOf().fieldOf("actions").forGetter(FlightPlanBranch::actions)
        ).apply(instance, FlightPlanBranch::new));

        public FlightPlanBranch {

            actions = List.copyOf(actions);
        }

        public static FlightPlanBranch root() {

            return new FlightPlanBranch(UUID.randomUUID(), NO_PARENT, List.of());
        }

        public boolean isRoot() {

            return parentSeparationAction.equals(NO_PARENT);
        }

        public FlightPlanBranch withActions(List<FlightPlanAction> newActions) {

            return new FlightPlanBranch(id, parentSeparationAction, newActions);
        }
    }

    /**
     * A navigation action blocks its branch until the automatically calculated transfer is complete.
     */
    public record FlightPlanAction(UUID id, ActionType type, List<SegmentRef> segments,
                                   UUID targetId, OrbitBand orbit,
                                   ArrivalVelocityMode velocityMode, int targetVelocity, int maxSpeed,
                                   int landingX, int landingZ, int landingOffsetX, int landingOffsetZ,
                                   List<ActionAddon> addons, ServiceSettings service, RocketServiceSettings settings,
                                   AsteroidTarget asteroidTarget) {

        public static final UUID NO_TARGET = new UUID(0, 0);
        public static final UUID CLOSEST_ASTEROID = UUID.fromString("d1a720f4-a3b4-4b51-8bde-5f01421bf631");

        public static final Codec<FlightPlanAction> CODEC = RecordCodecBuilder.create(instance -> instance.group(
                UUIDUtil.STRING_CODEC.fieldOf("id").forGetter(FlightPlanAction::id),
                ActionType.CODEC.fieldOf("type").forGetter(FlightPlanAction::type),
                SegmentRef.CODEC.listOf().fieldOf("segments").forGetter(FlightPlanAction::segments),
                UUIDUtil.STRING_CODEC.fieldOf("target").forGetter(FlightPlanAction::targetId),
                OrbitBand.CODEC.fieldOf("orbit").forGetter(FlightPlanAction::orbit),
                ArrivalVelocityMode.CODEC.fieldOf("arrival_mode").forGetter(FlightPlanAction::velocityMode),
                Codec.INT.fieldOf("arrival_speed").forGetter(FlightPlanAction::targetVelocity),
                Codec.INT.optionalFieldOf("max_speed", 0).forGetter(FlightPlanAction::maxSpeed),
                Codec.INT.optionalFieldOf("landing_x", 0).forGetter(FlightPlanAction::landingX),
                Codec.INT.optionalFieldOf("landing_z", 0).forGetter(FlightPlanAction::landingZ),
                Codec.INT.optionalFieldOf("landing_offset_x", 0).forGetter(FlightPlanAction::landingOffsetX),
                Codec.INT.optionalFieldOf("landing_offset_z", 0).forGetter(FlightPlanAction::landingOffsetZ),
                ActionAddon.CODEC.listOf().optionalFieldOf("addons", List.of()).forGetter(FlightPlanAction::addons),
                ServiceSettings.CODEC.optionalFieldOf("service", ServiceSettings.DEFAULT).forGetter(FlightPlanAction::service),
                RocketServiceSettings.CODEC.fieldOf("settings").forGetter(FlightPlanAction::settings),
                AsteroidTarget.CODEC.optionalFieldOf("asteroid_target", AsteroidTarget.DEFAULT).forGetter(FlightPlanAction::asteroidTarget)
        ).apply(instance, FlightPlanAction::new));

        public FlightPlanAction(UUID id, ActionType type, List<SegmentRef> segments, UUID targetId, OrbitBand orbit,
                                ArrivalVelocityMode mode, int velocity, int speed, int x, int z, int ox, int oz,
                                List<ActionAddon> addons, ServiceSettings service, RocketServiceSettings settings) {

            this(id, type, segments, targetId, orbit, mode, velocity, speed, x, z, ox, oz, addons, service, settings, AsteroidTarget.DEFAULT);
        }

        public FlightPlanAction(UUID id, ActionType type, List<SegmentRef> segments, UUID targetId, OrbitBand orbit,
                                ArrivalVelocityMode mode, int velocity, int speed, int x, int z, int ox, int oz, List<ActionAddon> addons, ServiceSettings service) {

            this(id, type, segments, targetId, orbit, mode, velocity, speed, x, z, ox, oz, addons, service, RocketServiceSettings.DEFAULT);
        }

        public FlightPlanAction(UUID id, ActionType type, List<SegmentRef> segments, UUID targetId, OrbitBand orbit,
                                ArrivalVelocityMode mode, int velocity, int speed, int x, int z, int ox, int oz, List<ActionAddon> addons) {

            this(id, type, segments, targetId, orbit, mode, velocity, speed, x, z, ox, oz, addons, ServiceSettings.DEFAULT);
        }

        public FlightPlanAction {

            segments = List.copyOf(segments);
            addons = List.copyOf(addons);
        }

        public static FlightPlanAction create(ActionType type) {

            return new FlightPlanAction(UUID.randomUUID(), type, List.of(), NO_TARGET, OrbitBand.LOW,
                    ArrivalVelocityMode.ZERO, 0, 0, 0, 0, 0, 0, List.of());
        }

        public static FlightPlanAction disconnectBooster(UUID id, SegmentRef segment, UUID navigationAction) {

            return new FlightPlanAction(id, ActionType.DISCONNECT_BOOSTER, List.of(segment),
                    navigationAction, OrbitBand.LOW, ArrivalVelocityMode.ZERO, 0, 0, 0, 0, 0, 0, List.of());
        }

        public FlightPlanAction withType(ActionType newType) {

            return new FlightPlanAction(id, newType, List.of(), NO_TARGET, OrbitBand.LOW,
                    ArrivalVelocityMode.ZERO, 0, 0, 0, 0, 0, 0, List.of());
        }

        public FlightPlanAction withTarget(UUID target) {

            return new FlightPlanAction(id, type, segments, target, orbit, velocityMode, targetVelocity, maxSpeed,
                    landingX, landingZ, landingOffsetX, landingOffsetZ, addons, service,
                    target.equals(id) ? settings : settings.withWaypoint(Optional.empty()), asteroidTarget);
        }

        public FlightPlanAction withWaypoint(NavigationWaypoint point) {

            return withTarget(id).withOrbit(OrbitBand.SURFACE).withAsteroidTarget(AsteroidTarget.DEFAULT)
                    .withSettings(settings.withWaypoint(Optional.of(point)));
        }

        public FlightPlanAction withOrbit(OrbitBand newOrbit) {

            return new FlightPlanAction(id, type, segments, targetId, newOrbit, velocityMode, targetVelocity, maxSpeed,
                    landingX, landingZ, landingOffsetX, landingOffsetZ, addons, service, settings, asteroidTarget);
        }

        public FlightPlanAction withVelocity(ArrivalVelocityMode newMode, int newVelocity) {

            return new FlightPlanAction(id, type, segments, targetId, orbit, newMode, newVelocity, maxSpeed,
                    landingX, landingZ, landingOffsetX, landingOffsetZ, addons, service, settings, asteroidTarget);
        }

        public FlightPlanAction withSegments(List<SegmentRef> newSegments) {

            return new FlightPlanAction(id, type, newSegments, targetId, orbit, velocityMode, targetVelocity, maxSpeed,
                    landingX, landingZ, landingOffsetX, landingOffsetZ, addons, service, settings, asteroidTarget);
        }

        /**
         * Zero means unrestricted cruise speed. Arrival velocity remains a separate constraint.
         */
        public FlightPlanAction withMaxSpeed(int speed) {

            return new FlightPlanAction(id, type, segments, targetId, orbit, velocityMode, targetVelocity, speed,
                    landingX, landingZ, landingOffsetX, landingOffsetZ, addons, service, settings, asteroidTarget);
        }

        public FlightPlanAction withLanding(int x, int z, int offsetX, int offsetZ) {

            return new FlightPlanAction(id, type, segments, targetId, orbit, velocityMode, targetVelocity, maxSpeed,
                    x, z, offsetX, offsetZ, addons, service, settings, asteroidTarget);
        }

        public FlightPlanAction withAddons(List<ActionAddon> newAddons) {

            return new FlightPlanAction(id, type, segments, targetId, orbit, velocityMode, targetVelocity, maxSpeed,
                    landingX, landingZ, landingOffsetX, landingOffsetZ, newAddons, service, settings, asteroidTarget);
        }

        public FlightPlanAction withService(ServiceSettings serviceSettings) {

            return new FlightPlanAction(id, type, segments, targetId, orbit, velocityMode, targetVelocity, maxSpeed,
                    landingX, landingZ, landingOffsetX, landingOffsetZ, addons, serviceSettings, settings, asteroidTarget);
        }

        public FlightPlanAction withSettings(RocketServiceSettings value) {

            return new FlightPlanAction(id, type, segments, targetId, orbit, velocityMode, targetVelocity, maxSpeed,
                    landingX, landingZ, landingOffsetX, landingOffsetZ, addons, service, value, asteroidTarget);
        }

        public FlightPlanAction withAsteroidTarget(AsteroidTarget value) {

            return new FlightPlanAction(id, type, segments, targetId, orbit, velocityMode, targetVelocity, maxSpeed,
                    landingX, landingZ, landingOffsetX, landingOffsetZ, addons, service, settings, value);
        }

        public boolean isGenerated() {

            return type == ActionType.DISCONNECT_BOOSTER;
        }

        /**
         * The host cell of the cube-sat released by a deploy card.
         */
        public BlockPos payload() {

            return segments.isEmpty() ? BlockPos.ZERO : segments.getFirst().anchor();
        }
    }

    public record ServiceSettings(int timeoutTicks, int slot, boolean mainOccupant) {

        public static final ServiceSettings DEFAULT = new ServiceSettings(0, -1);

        public static final Codec<ServiceSettings> CODEC = RecordCodecBuilder.create(i -> i.group(
                Codec.INT.fieldOf("timeout").forGetter(ServiceSettings::timeoutTicks),
                Codec.INT.fieldOf("slot").forGetter(ServiceSettings::slot),
                Codec.BOOL.fieldOf("main_occupant").forGetter(ServiceSettings::mainOccupant)
        ).apply(i, ServiceSettings::new));

        public ServiceSettings(int timeoutTicks, int slot) {

            this(timeoutTicks, slot, true);
        }

        public ServiceSettings withSlot(int value) {

            return new ServiceSettings(timeoutTicks, value, mainOccupant);
        }

        public ServiceSettings withMainOccupant(boolean value) {

            return new ServiceSettings(timeoutTicks, value ? slot : -1, value);
        }
    }

    public record ActionAddon(UUID id, ActionAddonType type, int value) {

        public static final Codec<ActionAddon> CODEC = RecordCodecBuilder.create(instance -> instance.group(
                UUIDUtil.STRING_CODEC.fieldOf("id").forGetter(ActionAddon::id),
                ActionAddonType.CODEC.fieldOf("type").forGetter(ActionAddon::type),
                Codec.INT.fieldOf("value").forGetter(ActionAddon::value)
        ).apply(instance, ActionAddon::new));

        public static ActionAddon create(ActionAddonType type) {

            return new ActionAddon(UUID.randomUUID(), type, type.defaultValue());
        }

        public ActionAddon withType(ActionAddonType newType) {

            return new ActionAddon(id, newType, newType.defaultValue());
        }

        public ActionAddon withValue(int newValue) {

            return new ActionAddon(id, type, newValue);
        }
    }
}
