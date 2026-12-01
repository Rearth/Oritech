package rearth.oritech.client.model;

import com.google.common.cache.CacheBuilder;
import com.google.common.cache.CacheLoader;
import com.google.common.cache.LoadingCache;
import com.mojang.blaze3d.platform.Transparency;
import com.mojang.math.Quadrant;
import com.mojang.serialization.MapCodec;
import net.minecraft.client.renderer.block.BlockAndTintGetter;
import net.minecraft.client.renderer.block.dispatch.BlockStateModelPart;
import net.minecraft.client.renderer.block.dispatch.ModelState;
import net.minecraft.client.resources.model.ModelBaker;
import net.minecraft.client.resources.model.SimpleModelWrapper;
import net.minecraft.client.resources.model.cuboid.CuboidFace;
import net.minecraft.client.resources.model.cuboid.FaceBakery;
import net.minecraft.client.resources.model.geometry.BakedQuad;
import net.minecraft.client.resources.model.geometry.QuadCollection;
import net.minecraft.client.resources.model.sprite.Material;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.util.ARGB;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.AABB;
import net.neoforged.neoforge.client.event.RegisterBlockStateModels;
import net.neoforged.neoforge.client.model.DynamicBlockStateModel;
import net.neoforged.neoforge.client.model.ExtraFaceData;
import net.neoforged.neoforge.client.model.block.CustomUnbakedBlockStateModel;
import net.neoforged.neoforge.client.model.quad.BakedColors;
import org.joml.Vector3f;
import org.joml.Vector3fc;
import rearth.oritech.Oritech;
import rearth.oritech.block.logistics.PipeCore.PipeKind;
import rearth.oritech.block.logistics.PipeCoreBlockEntity;
import rearth.oritech.block.logistics.PipeCoreBlockEntity.ModelPart;
import rearth.oritech.client.init.OritechClientConfig;

import java.util.List;
import java.util.Set;

public final class PipeCoreModel implements DynamicBlockStateModel {

    private static final int CACHED_QUAD_LIMIT = 16_384;
    private static final float SUPPORT_MIN_BRIGHTNESS = 0.30f;
    private static final float SUPPORT_SHADE_REACH = 2 / 16f;
    private static final ModelState IDENTITY = new ModelState() {};
    private static final Material PARTICLES = new Material(Oritech.id("block/machine_particle_texture"));
    private static final Material EXTRACTORS = new Material(Oritech.id("block/ribbon_pipe_extractors"));
    private static final Material MOTORIZED_EXTRACTORS = new Material(Oritech.id("block/ribbon_pipe_extractors_motorized"));
    private static final Direction[] DIRECTIONS = Direction.values();

    // chunk rebuilds only need the atlas material from the resource reload
    private static final ModelBaker.Interner NO_INTERNING = new ModelBaker.Interner() {
        @Override
        public Vector3fc vector(Vector3fc vector) {
            return vector;
        }

        @Override
        public BakedQuad.MaterialInfo materialInfo(BakedQuad.MaterialInfo material) {
            return material;
        }
    };

    private final Material.Baked particles;
    private final BakedQuad.MaterialInfo material;
    private final BakedQuad.MaterialInfo opaqueEnergyMaterial;
    private final BakedQuad.MaterialInfo extractorMaterial;
    private final BakedQuad.MaterialInfo motorizedExtractorMaterial;
    private final BakedQuad.MaterialInfo contactMaterial;
    private final LoadingCache<LayoutKey, SimpleModelWrapper> bakedLayouts;

    private record LayoutKey(List<ModelPart> parts, boolean contactShadows) {}

    private PipeCoreModel(Material.Baked texture, Material.Baked particles, Material.Baked extractors, Material.Baked motorizedExtractors) {
        this.particles = particles;
        material = BakedQuad.MaterialInfo.of(texture, texture.sprite().contents().transparency(), CuboidFace.NO_TINT, true, 0, false);
        opaqueEnergyMaterial = BakedQuad.MaterialInfo.of(texture, Transparency.NONE, CuboidFace.NO_TINT, true, 0, false);
        extractorMaterial = BakedQuad.MaterialInfo.of(extractors, extractors.sprite().contents().transparency(), CuboidFace.NO_TINT, true, 0, false);
        motorizedExtractorMaterial = BakedQuad.MaterialInfo.of(motorizedExtractors, motorizedExtractors.sprite().contents().transparency(),
            CuboidFace.NO_TINT, true, 0, false);
        contactMaterial = BakedQuad.MaterialInfo.of(texture, Transparency.TRANSLUCENT, CuboidFace.NO_TINT, false, 0, false);

        // each resource reload creates a new model and cache for the current atlas
        bakedLayouts = CacheBuilder.newBuilder()
            .maximumWeight(CACHED_QUAD_LIMIT)
            .weigher((LayoutKey layout, SimpleModelWrapper model) -> model.quads().getAll().size())
            .build(CacheLoader.from(this::bakeLayout));
    }

    public static void register(RegisterBlockStateModels event) {
        event.registerModel(Oritech.id("pipe_core"), Unbaked.CODEC);
    }

    // reuse the baked mesh when another core has the same boxes
    @Override
    public void collectParts(BlockAndTintGetter level, BlockPos pos, BlockState state, RandomSource random, List<BlockStateModelPart> output) {
        var layout = level.getModelData(pos).get(PipeCoreBlockEntity.MODEL_LAYOUT);
        if (layout == null) return;

        // use the current setting when a chunk builds, while keeping already built chunks as they are
        output.add(bakedLayouts.getUnchecked(new LayoutKey(layout, OritechClientConfig.renderEffects())));
    }

    // the atlas owns the colors, while the assembled geometry decides where the border goes
    private SimpleModelWrapper bakeLayout(LayoutKey layout) {
        var quads = new QuadCollection.Builder();
        for (var part : layout.parts()) {
            PipeRibbonMesh.build(part, panel -> {
                boolean opaqueEnergy = PipeRibbonAtlas.opaqueEnergyFace(part, panel);
                var uv = PipeRibbonAtlas.uv(part.kind(), panel, opaqueEnergy);
                var quad = bakeFace(panel.bounds(), panel.direction(), uv, Quadrant.R0, opaqueEnergy ? opaqueEnergyMaterial : material);
                quads.addUnculledFace(shadeAtSupport(quad, part.supportFaces()));
            });
            for (var fitting : part.extractingFittings()) {
                for (var face : DIRECTIONS) {
                    var quad = bakeExtractor(part.kind(), fitting, face);
                    quads.addUnculledFace(shadeAtSupport(quad, part.supportFaces()));
                }
            }
        }

        if (layout.contactShadows()) {
            PipeRibbonMesh.buildContactShadows(layout.parts(), shadow -> quads.addUnculledFace(bakeShadow(shadow)));
        }
        return new SimpleModelWrapper(quads.build(), false, particles);
    }

    private BakedQuad bakeExtractor(PipeKind kind, PipeCoreBlockEntity.ExtractionFitting fitting, Direction face) {
        var material = fitting.motorized() ? motorizedExtractorMaterial : extractorMaterial;
        int width = kind == PipeKind.ITEM ? 5 : 4;
        int row = kind == PipeKind.ITEM ? 1 : 9;
        var bounds = fitting.bounds();
        var port = fitting.port();
        if (face.getAxis() == port.getAxis()) {
            var uv = new CuboidFace.UVs(8, row, 8 + width, row + width);
            return bakeFace(bounds, face, uv, Quadrant.R0, material);
        }

        // the right edge of the painted strip faces the machine, even on vertical ports
        var uAxis = face.getAxis() == Direction.Axis.X ? Direction.Axis.Z : Direction.Axis.X;
        boolean alongU = port.getAxis() == uAxis;
        boolean positiveUv = alongU ? face != Direction.NORTH && face != Direction.EAST : face == Direction.UP;
        boolean flip = (port.getAxisDirection() == Direction.AxisDirection.POSITIVE) != positiveUv;
        // short connections crop the pipe end of the strip so the machine end keeps its paint
        float length = (float) Math.min(4, (bounds.max(port.getAxis()) - bounds.min(port.getAxis())) * 16);
        float start = 5 - length;
        var uv = new CuboidFace.UVs(flip ? 5 : start, row, flip ? start : 5, row + width);
        return bakeFace(bounds, face, uv, alongU ? Quadrant.R0 : Quadrant.R90, material);
    }

    private BakedQuad bakeShadow(PipeRibbonMesh.Shadow shadow) {
        var quad = bakeFace(shadow.bounds(), shadow.direction(), shadow.uv(), Quadrant.R0, contactMaterial);
        if (shadow.contacts().isEmpty()) return quad;

        // map each vertex to its coverage on the same ramp. the UVs interpolate the fade even around corners.
        var sprite = contactMaterial.sprite();
        return new BakedQuad(quad.position0(), quad.position1(), quad.position2(), quad.position3(),
            PipeRibbonAtlas.shadowFadeUv(sprite, shadow.coverage(quad.position0())),
            PipeRibbonAtlas.shadowFadeUv(sprite, shadow.coverage(quad.position1())),
            PipeRibbonAtlas.shadowFadeUv(sprite, shadow.coverage(quad.position2())),
            PipeRibbonAtlas.shadowFadeUv(sprite, shadow.coverage(quad.position3())),
            quad.direction(), quad.materialInfo(), quad.bakedNormals(), quad.bakedColors());
    }

    private static BakedQuad bakeFace(AABB box, Direction face, CuboidFace.UVs uv, Quadrant rotation, BakedQuad.MaterialInfo material) {
        var from = new Vector3f((float) (box.minX * 16), (float) (box.minY * 16), (float) (box.minZ * 16));
        var to = new Vector3f((float) (box.maxX * 16), (float) (box.maxY * 16), (float) (box.maxZ * 16));
        return FaceBakery.bakeQuad(NO_INTERNING, from, to, uv, rotation, material, face, IDENTITY, null, ExtraFaceData.DEFAULT);
    }

    // fade toward the mounting surface using vertex colors so the existing rail quads can stay whole
    private static BakedQuad shadeAtSupport(BakedQuad quad, Set<Direction> supports) {
        if (supports.isEmpty()) return quad;
        var colors = BakedColors.of(supportShade(quad.position0(), supports), supportShade(quad.position1(), supports),
            supportShade(quad.position2(), supports), supportShade(quad.position3(), supports));
        if (colors == BakedColors.DEFAULT) return quad;
        return withColors(quad, colors);
    }

    private static BakedQuad withColors(BakedQuad quad, BakedColors colors) {
        return new BakedQuad(quad.position0(), quad.position1(), quad.position2(), quad.position3(),
            quad.packedUV0(), quad.packedUV1(), quad.packedUV2(), quad.packedUV3(), quad.direction(),
            quad.materialInfo(), quad.bakedNormals(), colors);
    }

    private static int supportShade(Vector3fc position, Set<Direction> supports) {
        float distance = SUPPORT_SHADE_REACH;
        for (var support : supports) {
            // use the finite backing block so an outside elbow does not inherit shade past its edge
            // both arms of a wrap measure from the same block in their own coordinates
            float x = distanceToBlockAxis(position.x(), support.getStepX());
            float y = distanceToBlockAxis(position.y(), support.getStepY());
            float z = distanceToBlockAxis(position.z(), support.getStepZ());
            float fromSupport = Math.max(x, Math.max(y, z));
            distance = Math.min(distance, fromSupport);
        }
        float fade = Math.max(0, distance) / SUPPORT_SHADE_REACH;
        float brightness = SUPPORT_MIN_BRIGHTNESS + (1 - SUPPORT_MIN_BRIGHTNESS) * fade;
        return ARGB.scaleRGB(0xFFFFFFFF, brightness);
    }

    private static float distanceToBlockAxis(float coordinate, int blockStart) {
        return Math.max(blockStart - coordinate, coordinate - (blockStart + 1));
    }

    @Override
    public Material.Baked particleMaterial() {
        return particles;
    }

    @Override
    public int materialFlags() {
        return material.flags() | opaqueEnergyMaterial.flags() | contactMaterial.flags() | extractorMaterial.flags() | motorizedExtractorMaterial.flags();
    }

    public record Unbaked(Material texture) implements CustomUnbakedBlockStateModel {
        private static final MapCodec<Unbaked> CODEC = Material.CODEC.fieldOf("texture").xmap(Unbaked::new, Unbaked::texture);

        @Override
        public MapCodec<Unbaked> codec() {
            return CODEC;
        }

        @Override
        public PipeCoreModel bake(ModelBaker baker) {
            var materials = baker.materials();
            return new PipeCoreModel(materials.get(texture, () -> "oritech:pipe_core"), materials.get(PARTICLES, () -> "oritech:pipe_core"),
                materials.get(EXTRACTORS, () -> "oritech:pipe_core"), materials.get(MOTORIZED_EXTRACTORS, () -> "oritech:pipe_core"));
        }

        @Override
        public void resolveDependencies(Resolver resolver) {}
    }
}
