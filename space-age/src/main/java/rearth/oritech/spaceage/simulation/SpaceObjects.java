package rearth.oritech.spaceage.simulation;

import com.mojang.serialization.Codec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import net.minecraft.core.UUIDUtil;
import net.minecraft.resources.Identifier;
import net.minecraft.util.ExtraCodecs;
import net.minecraft.util.StringRepresentable;
import org.joml.Vector2f;

import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.UUID;

public class SpaceObjects {

    public static final UUID EARTH_ID = UUID.fromString("00000000-0000-0000-0000-000000000001");
    // Earth is fixed on the plane's X axis; ground infrastructure sits on its far side from the Sun.
    public static final float EARTH_X = -3_000_000;
    public static final float EARTH_RADIUS = 60_000;
    public static final double EARTH_SURFACE_X = EARTH_X - EARTH_RADIUS;

    public static double earthAltitude(double x, double y) {

        return Math.max(0, Math.hypot(x - EARTH_X, y) - EARTH_RADIUS);
    }

    public enum ObjectType implements StringRepresentable {

        EARTH, SUN, MARS, SURVEY_REGION, ASTEROID, CRAFT, WAYPOINT, RESOURCE_BODY;

        public static final Codec<ObjectType> CODEC = StringRepresentable.fromEnum(ObjectType::values);

        @Override
        public String getSerializedName() {

            return name().toLowerCase(Locale.ROOT);
        }
    }

    public enum DetectionState implements StringRepresentable {

        HIDDEN, PRECISE, SURVEYED;

        public static final Codec<DetectionState> CODEC = StringRepresentable.fromEnum(DetectionState::values);

        @Override
        public String getSerializedName() {

            return name().toLowerCase(Locale.ROOT);
        }
    }

    public static class SimulatedObject {

        public static final Codec<SimulatedObject> CODEC = RecordCodecBuilder.create(instance -> instance.group(
                UUIDUtil.STRING_CODEC.fieldOf("id").forGetter(object -> object.id),
                ObjectType.CODEC.fieldOf("type").forGetter(object -> object.type),
                Codec.FLOAT.fieldOf("x").forGetter(object -> object.currentPosition.x),
                Codec.FLOAT.fieldOf("y").forGetter(object -> object.currentPosition.y),
                Codec.FLOAT.fieldOf("radius").forGetter(object -> object.radius),
                Codec.FLOAT.fieldOf("gravity").forGetter(object -> object.surfaceGravity),
                DetectionState.CODEC.fieldOf("detection").forGetter(object -> object.currentState),
                Codec.STRING.optionalFieldOf("name", "").forGetter(object -> object.name),
                Codec.FLOAT.optionalFieldOf("weight", 0F)
                        .forGetter(object -> object instanceof MovableSimulatedObject movable ? movable.weight : 0F),
                ExtraCodecs.VECTOR2F.fieldOf("velocity")
                        .forGetter(object -> object instanceof MovableSimulatedObject movable ? movable.velocity : new Vector2f()),
                Codec.BOOL.optionalFieldOf("strange", false).forGetter(object -> object instanceof Asteroid asteroid && asteroid.strange),
                AsteroidMaterial.CODEC.listOf().optionalFieldOf("materials", List.of())
                        .forGetter(object -> object instanceof Asteroid asteroid ? asteroid.materials : List.of()),
                SpaceSimulation.FlightPlanAction.CODEC.optionalFieldOf("landing").forGetter(object -> Optional.ofNullable(object instanceof Asteroid asteroid ? asteroid.landing : null)),
                Codec.FLOAT.optionalFieldOf("survey_half_angle", 0F).forGetter(object -> object.surveyHalfAngle),
                Identifier.CODEC.optionalFieldOf("source_field").forGetter(object -> Optional.ofNullable(object.sourceField)),
                UUIDUtil.STRING_CODEC.optionalFieldOf("tug", SpaceSimulation.FlightPlanAction.NO_TARGET)
                        .forGetter(object -> object instanceof Asteroid asteroid ? asteroid.tugId : SpaceSimulation.FlightPlanAction.NO_TARGET)
        ).apply(instance, (id, type, x, y, radius, gravity, detection, name, weight, velocity, strange, materials, landing, surveyHalfAngle, sourceField, tug) -> {
            var object = type == ObjectType.ASTEROID ? new Asteroid(id) : new SimulatedObject(id, type);
            object.currentPosition = new Vector2f(x, y);
            object.radius = radius;
            object.surfaceGravity = gravity;
            object.currentState = detection;
            object.name = name;
            object.surveyHalfAngle = surveyHalfAngle;
            object.sourceField = sourceField.orElse(null);
            if (object instanceof MovableSimulatedObject movable) {
                movable.weight = weight;
                movable.velocity = new Vector2f(velocity);
            }
            if (object instanceof Asteroid asteroid) {
                asteroid.strange = strange;
                asteroid.materials = List.copyOf(materials);
                asteroid.landing = landing.orElse(null);
                asteroid.tugId = tug;
            }
            return object;
        }));

        public final UUID id;
        public final ObjectType type;
        public Vector2f currentPosition;
        public float radius;
        // Positive for an annular survey sector; zero keeps the ordinary circular cloud.
        public float surveyHalfAngle;
        public Identifier sourceField;
        public float surfaceGravity;
        public String name = "";
        public DetectionState currentState = DetectionState.HIDDEN;

        public SimulatedObject(ObjectType type) {

            this(UUID.randomUUID(), type);
        }

        public SimulatedObject(UUID id, ObjectType type) {

            this.id = id;
            this.type = type;
        }

    }

    // Untouched asteroids stay stationary; tugs move attached bodies and free drift is integrated each simulation tick.
    public static class MovableSimulatedObject extends SimulatedObject {

        public float weight;
        public Vector2f velocity = new Vector2f();

        public MovableSimulatedObject(UUID id, ObjectType type) {

            super(id, type);
        }
    }

    public static class Asteroid extends MovableSimulatedObject {

        public boolean strange;
        public List<AsteroidMaterial> materials = List.of();
        public SpaceSimulation.FlightPlanAction landing;
        public UUID tugId = SpaceSimulation.FlightPlanAction.NO_TARGET;
        public double driftRemainderX;
        public double driftRemainderY;

        public Asteroid() {

            this(UUID.randomUUID());
        }

        public Asteroid(UUID id) {

            super(id, ObjectType.ASTEROID);
        }
    }

    public record AsteroidMaterial(Identifier block, int amount) {

        public static final Codec<AsteroidMaterial> CODEC = RecordCodecBuilder.create(instance -> instance.group(
                Identifier.CODEC.fieldOf("block").forGetter(AsteroidMaterial::block),
                Codec.INT.fieldOf("amount").forGetter(AsteroidMaterial::amount)
        ).apply(instance, AsteroidMaterial::new));
    }
}
