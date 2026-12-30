package rearth.oritech.spaceage.client.rocket;

import com.mojang.blaze3d.pipeline.DepthStencilState;
import com.mojang.blaze3d.platform.CompareOp;
import net.minecraft.client.Camera;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.particle.SingleQuadParticle;
import net.minecraft.client.renderer.RenderPipelines;
import net.minecraft.client.renderer.state.level.QuadParticleRenderState;
import net.minecraft.client.renderer.texture.TextureAtlas;
import net.minecraft.client.renderer.texture.TextureAtlasSprite;
import net.minecraft.data.AtlasIds;
import net.minecraft.util.LightCoordsUtil;
import net.minecraft.util.Mth;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.client.event.RegisterRenderPipelinesEvent;
import rearth.oritech.client.renderers.util.RenderHelpers;
import rearth.oritech.spaceage.OritechSpaceAge;

/**
 * Smoke expands and catches world light; hot embers shrink and remain emissive.
 */
public final class ExhaustParticle extends SingleQuadParticle {

    // Faint foreground puffs must not occlude the smoke behind them.
    private static final Layer EXHAUST_LAYER = new Layer(true, TextureAtlas.LOCATION_PARTICLES,
            RenderPipelines.TRANSLUCENT_PARTICLE.toBuilder()
                    .withLocation(OritechSpaceAge.id("pipeline/exhaust_particle"))
                    .withDepthStencilState(new DepthStencilState(CompareOp.LESS_THAN_OR_EQUAL, false))
                    .build());
    private final Kind kind;
    private final float size;

    ExhaustParticle(ClientLevel level, Vec3 position, Vec3 velocity, float size, Kind kind) {

        super(level, position.x, position.y, position.z, sprite(kind));
        this.kind = kind;
        this.size = size;
        quadSize = size;
        xd = velocity.x;
        yd = velocity.y;
        zd = velocity.z;
        lifetime = kind.isSmoke() ? 40 + random.nextInt(25) : 15 + random.nextInt(9);
        friction = kind.isSmoke() ? .93f : .96f;
        gravity = kind.isSmoke() ? -.025f : .12f;
        hasPhysics = true;
        roll = random.nextFloat() * (float) Math.PI * 2;
        oRoll = roll;
        if (kind == Kind.ION) setColor(.25f, .65f, 1);
    }

    public static void registerPipelines(RegisterRenderPipelinesEvent event) {

        event.registerPipeline(EXHAUST_LAYER.pipeline());
    }

    private static TextureAtlasSprite sprite(Kind kind) {

        var name = switch (kind) {
            case SMOKE, HOT_SMOKE -> "smoke";
            case EMBER -> "spark";
            case EXOTIC -> "exotic_spark";
            case ION -> "ion_spark";
        };
        return Minecraft.getInstance().getAtlasManager().getAtlasOrThrow(AtlasIds.PARTICLES)
                .getSprite(OritechSpaceAge.id("effect/thruster_" + name));
    }

    @Override
    public void tick() {

        super.tick();
        var progress = Math.min(1, age / (float) lifetime);
        if (kind == Kind.EXOTIC) {
            oRoll = roll;
            roll += .22f;
            setColor(1 - .45f * progress, 1 - .8f * progress, 1);
        }
        alpha = (kind.isSmoke() ? .65f : 1) * (1 - progress) * Math.min(1, age / 3f);
    }

    @Override
    public void extract(QuadParticleRenderState renderState, Camera camera, float partialTick) {

        if (kind == Kind.HOT_SMOKE) {
            var heat = heat(partialTick);
            setColor(1, Mth.lerp(heat, 1, .48f), Mth.lerp(heat, 1, .08f));
        }
        super.extract(renderState, camera, partialTick);
    }

    private float heat(float partialTick) {

        return Math.max(0, 1 - (age + partialTick) / (lifetime * .45f));
    }

    @Override
    public float getQuadSize(float partialTick) {

        var progress = Math.min(1, (age + partialTick) / lifetime);
        return size * (kind.isSmoke() ? 1 + 2.5f * progress : 1 - .7f * progress);
    }

    @Override
    protected int getLightCoords(float partialTick) {

        if (!kind.isSmoke()) return RenderHelpers.FULL_BRIGHT;
        var light = super.getLightCoords(partialTick);
        return kind == Kind.HOT_SMOKE ? LightCoordsUtil.addSmoothBlockEmission(light, heat(partialTick)) : light;
    }

    @Override
    protected Layer getLayer() {

        return EXHAUST_LAYER;
    }

    enum Kind {
        SMOKE, HOT_SMOKE, EMBER, ION, EXOTIC;

        boolean isSmoke() {

            return this == SMOKE || this == HOT_SMOKE;
        }
    }
}
