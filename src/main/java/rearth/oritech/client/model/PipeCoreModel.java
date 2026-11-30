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

    private final Material.Baked texture;
    private final BakedQuad.MaterialInfo material;
    private final BakedQuad.MaterialInfo contactMaterial;
    private final LoadingCache<LayoutKey, SimpleModelWrapper> bakedLayouts;

    private record LayoutKey(List<ModelPart> parts, boolean contactShadows) {}

    private PipeCoreModel(Material.Baked texture) {
        this.texture = texture;
        material = BakedQuad.MaterialInfo.of(texture, texture.sprite().contents().transparency(), CuboidFace.NO_TINT, true, 0, false);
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
                var uv = PipeRibbonAtlas.uv(part.kind(), panel);
                var quad = bakeFace(panel.bounds(), panel.direction(), uv, material, ExtraFaceData.DEFAULT);
                quads.addUnculledFace(shadeAtSupport(quad, part.supportFaces()));
            });
        }

        if (layout.contactShadows()) {
            PipeRibbonMesh.buildContactShadows(layout.parts(), shadow -> {
                var quad = bakeFace(shadow.bounds(), shadow.direction(), shadow.uv(), contactMaterial, ExtraFaceData.DEFAULT);
                var colors = BakedColors.of(shadow.color(quad.position0()), shadow.color(quad.position1()),
                    shadow.color(quad.position2()), shadow.color(quad.position3()));
                quads.addUnculledFace(withColors(quad, colors));
            });
        }
        return new SimpleModelWrapper(quads.build(), false, texture);
    }

    private static BakedQuad bakeFace(AABB box, Direction face, CuboidFace.UVs uv, BakedQuad.MaterialInfo material, ExtraFaceData color) {
        var from = new Vector3f((float) (box.minX * 16), (float) (box.minY * 16), (float) (box.minZ * 16));
        var to = new Vector3f((float) (box.maxX * 16), (float) (box.maxY * 16), (float) (box.maxZ * 16));
        return FaceBakery.bakeQuad(NO_INTERNING, from, to, uv, Quadrant.R0, material, face, IDENTITY, null, color);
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
        return texture;
    }

    @Override
    public int materialFlags() {
        return material.flags() | contactMaterial.flags();
    }

    public record Unbaked(Material texture) implements CustomUnbakedBlockStateModel {
        private static final MapCodec<Unbaked> CODEC = Material.CODEC.fieldOf("texture").xmap(Unbaked::new, Unbaked::texture);

        @Override
        public MapCodec<Unbaked> codec() {
            return CODEC;
        }

        @Override
        public PipeCoreModel bake(ModelBaker baker) {
            return new PipeCoreModel(baker.materials().get(texture, () -> "oritech:pipe_core"));
        }

        @Override
        public void resolveDependencies(Resolver resolver) {}
    }
}
