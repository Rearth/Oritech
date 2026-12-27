package rearth.oritech.fabric.client;

import net.fabricmc.fabric.api.blockview.v2.FabricBlockView;
import net.fabricmc.fabric.api.client.model.loading.v1.ModelLoadingPlugin;
import net.fabricmc.fabric.api.client.model.loading.v1.ModelModifier;
import net.fabricmc.fabric.api.client.rendering.v1.ColorProviderRegistry;
import net.fabricmc.fabric.api.renderer.v1.RendererAccess;
import net.fabricmc.fabric.api.renderer.v1.material.BlendMode;
import net.fabricmc.fabric.api.renderer.v1.model.FabricBakedModel;
import net.fabricmc.fabric.api.renderer.v1.model.ForwardingBakedModel;
import net.fabricmc.fabric.api.renderer.v1.model.SpriteFinder;
import net.fabricmc.fabric.api.renderer.v1.render.RenderContext;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.ItemBlockRenderTypes;
import net.minecraft.client.renderer.texture.TextureAtlas;
import net.minecraft.client.resources.model.BakedModel;
import net.minecraft.core.BlockPos;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.BlockAndTintGetter;
import net.minecraft.world.level.block.state.BlockState;
import org.jetbrains.annotations.Nullable;
import rearth.oritech.block.blocks.pipes.FramedPipe;
import rearth.oritech.client.other.PipeFacadeQuads;

import java.util.function.Supplier;

final class FramedPipeModel extends ForwardingBakedModel {

    private FramedPipeModel(BakedModel wrapped) {
        super(wrapped);
    }

    static void register() {
        ModelLoadingPlugin.register(plugin -> plugin.modifyModelAfterBake().register(ModelModifier.WRAP_PHASE, (model, context) -> {
            var id = context.topLevelId();
            return model != null && id != null && PipeFacadeQuads.isFramedModel(id) ? new FramedPipeModel(model) : model;
        }));
        ColorProviderRegistry.BLOCK.register((state, world, pos, tint) -> {
            var material = getMaterial(world, pos);
            return material == null ? -1 : Minecraft.getInstance().getBlockColors().getColor(material, world, pos, tint);
        }, PipeFacadeQuads.framedBlocks());
    }

    private static @Nullable BlockState getMaterial(@Nullable BlockAndTintGetter world, @Nullable BlockPos pos) {
        if (world == null || pos == null) return null;
        var data = ((FabricBlockView) world).getBlockEntityRenderData(pos);
        return data instanceof BlockState material ? material : null;
    }

    @Override
    public boolean isVanillaAdapter() {
        return false;
    }

    @Override
    public void emitBlockQuads(BlockAndTintGetter world, BlockState state, BlockPos pos, Supplier<RandomSource> random, RenderContext context) {
        var material = getMaterial(world, pos);
        if (material == null) {
            super.emitBlockQuads(world, state, pos, random, context);
            return;
        }

        var client = Minecraft.getInstance();
        var sprites = SpriteFinder.get(client.getModelManager().getAtlas(TextureAtlas.LOCATION_BLOCKS));
        context.pushTransform(quad -> !PipeFacadeQuads.FRAME.equals(sprites.find(quad).contents().name()));
        super.emitBlockQuads(world, state, pos, random, context);
        context.popTransform();

        var model = (FabricBakedModel) client.getBlockRenderer().getBlockModel(material);
        var renderer = RendererAccess.INSTANCE.getRenderer();
        var layer = BlendMode.fromRenderLayer(ItemBlockRenderTypes.getChunkRenderType(material));
        var finder = renderer.materialFinder();
        // Buffer the cut faces until after the transform is popped to avoid clipping them recursively.
        var strips = renderer.meshBuilder();
        var emitter = strips.getEmitter();
        context.pushTransform(quad -> {
            if (quad.material().blendMode() == BlendMode.DEFAULT)
                quad.material(finder.copyFrom(quad.material()).blendMode(layer).find());
            if (!FramedPipe.connected(state, quad.lightFace())) return true;

            var baked = quad.toBakedQuad(sprites.find(quad));
            PipeFacadeQuads.emit(state, baked, vertices -> emitter.copyFrom(quad).fromVanilla(vertices, 0).emit());
            return false;
        });
        model.emitBlockQuads(world, material, pos, random, context);
        context.popTransform();
        strips.build().outputTo(context.getEmitter());
    }
}
