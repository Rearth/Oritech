package rearth.oritech.neoforge.client;

import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.block.model.BakedQuad;
import net.minecraft.client.renderer.texture.TextureAtlasSprite;
import net.minecraft.client.resources.model.BakedModel;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.BlockAndTintGetter;
import net.minecraft.world.level.block.state.BlockState;
import net.neoforged.neoforge.client.ChunkRenderTypeSet;
import net.neoforged.neoforge.client.model.BakedModelWrapper;
import net.neoforged.neoforge.client.model.data.ModelData;
import net.neoforged.neoforge.client.model.data.ModelProperty;
import org.jetbrains.annotations.Nullable;
import rearth.oritech.client.other.PipeFacadeQuads;

import java.util.ArrayList;
import java.util.List;

final class FramedPipeModel extends BakedModelWrapper<BakedModel> {
    private static final ModelProperty<MaterialModel> MATERIAL_MODEL = new ModelProperty<>();

    private record MaterialModel(BlockState state, BakedModel model, ModelData data) {
        ChunkRenderTypeSet renderTypes(RandomSource random) {
            return model.getRenderTypes(state, random, data);
        }
    }

    FramedPipeModel(BakedModel originalModel) {
        super(originalModel);
    }

    @Override
    public ModelData getModelData(BlockAndTintGetter world, BlockPos pos, BlockState state, ModelData entityData) {
        var pipeData = super.getModelData(world, pos, state, entityData);
        var material = entityData.get(PipeFacadeModels.MATERIAL);
        if (material == null) {
            return pipeData;
        }
        var model = Minecraft.getInstance().getBlockRenderer().getBlockModel(material);
        var materialData = model.getModelData(world, pos, material, ModelData.EMPTY);
        return pipeData.derive().with(MATERIAL_MODEL, new MaterialModel(material, model, materialData)).build();
    }

    @Override
    public ChunkRenderTypeSet getRenderTypes(BlockState state, RandomSource random, ModelData data) {
        var pipeTypes = super.getRenderTypes(state, random, data);
        var material = data.get(MATERIAL_MODEL);
        return material == null ? pipeTypes : ChunkRenderTypeSet.union(pipeTypes, material.renderTypes(random));
    }

    @Override
    public TextureAtlasSprite getParticleIcon(ModelData data) {
        var material = data.get(MATERIAL_MODEL);
        if (material != null) {
            return material.model().getParticleIcon(material.data());
        }
        var state = data.get(PipeFacadeModels.MATERIAL);
        return state == null ? super.getParticleIcon(data)
                : Minecraft.getInstance().getBlockRenderer().getBlockModel(state).getParticleIcon(ModelData.EMPTY);
    }

    @Override
    public List<BakedQuad> getQuads(@Nullable BlockState state, @Nullable Direction side, RandomSource random,
                                    ModelData data, @Nullable RenderType layer) {
        var material = data.get(MATERIAL_MODEL);
        if (state == null || material == null) {
            return super.getQuads(state, side, random, data, layer);
        }

        var quads = new ArrayList<BakedQuad>();
        if (layer == null || super.getRenderTypes(state, random, data).contains(layer)) {
            for (var quad : super.getQuads(state, side, random, data, layer)) {
                if (!PipeFacadeQuads.FRAME.equals(quad.getSprite().contents().name())) {
                    quads.add(quad);
                }
            }
        }
        if (layer == null || material.renderTypes(random).contains(layer)) {
            for (var quad : material.model().getQuads(material.state(), side, random, material.data(), layer)) {
                PipeFacadeQuads.emit(state, quad, vertices -> quads.add(vertices == quad.getVertices() ? quad
                  : new BakedQuad(vertices, quad.getTintIndex(), quad.getDirection(), quad.getSprite(),
                    quad.isShade(), quad.hasAmbientOcclusion())));
            }
        }
        return quads;
    }
}
