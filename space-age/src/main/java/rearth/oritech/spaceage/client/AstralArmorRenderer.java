package rearth.oritech.spaceage.client;

import com.geckolib.cache.model.BakedGeoModel;
import com.geckolib.cache.model.GeoBone;
import com.geckolib.constant.dataticket.DataTicket;
import com.geckolib.model.DefaultedEntityGeoModel;
import com.geckolib.renderer.GeoArmorRenderer;
import com.geckolib.renderer.base.GeoRenderState;
import com.geckolib.renderer.base.RenderPassInfo;
import com.geckolib.renderer.layer.GeoRenderLayer;
import com.geckolib.renderer.layer.builtin.AutoGlowingGeoLayer;
import com.geckolib.util.RenderUtil;
import com.mojang.blaze3d.vertex.VertexConsumer;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.Sheets;
import net.minecraft.client.renderer.SubmitNodeCollector;
import net.minecraft.client.renderer.entity.state.HumanoidRenderState;
import net.minecraft.client.resources.model.EquipmentClientInfo.LayerType;
import net.minecraft.core.component.DataComponents;
import net.minecraft.data.AtlasIds;
import net.minecraft.resources.Identifier;
import net.minecraft.world.entity.EquipmentSlot;
import rearth.oritech.spaceage.OritechSpaceAge;
import rearth.oritech.spaceage.item.AstralArmorItem;

public final class AstralArmorRenderer<R extends HumanoidRenderState & GeoRenderState> extends GeoArmorRenderer<AstralArmorItem, R> {

    private static final Identifier TRIM_MODEL = OritechSpaceAge.id("entity/armor/astral_trim");
    private static final DataTicket<Trim> TRIM = DataTicket.create("astral_trim", Trim.class);

    public AstralArmorRenderer() {

        // GeckoLib selects the equipped bones from the shared suit model.
        super(new DefaultedEntityGeoModel<>(OritechSpaceAge.id("armor/astral_armor")));
        withRenderLayer(new TrimLayer());
        withRenderLayer(new AutoGlowingGeoLayer<>(this));
    }

    private record Trim(Identifier sprite, boolean decal) {
    }

    private final class TrimLayer extends GeoRenderLayer<AstralArmorItem, RenderData, R> {

        private TrimLayer() {

            super(AstralArmorRenderer.this);
        }

        @Override
        public void addRenderData(AstralArmorItem item, RenderData data, R state, float partialTick) {

            var trim = data.itemStack().get(DataComponents.TRIM);
            if (trim == null) return;

            // Use the same pattern and material lookup as vanilla, including the separate leggings sheet.
            var layer = data.slot() == EquipmentSlot.LEGS ? LayerType.HUMANOID_LEGGINGS : LayerType.HUMANOID;
            var asset = data.itemStack().get(DataComponents.EQUIPPABLE).assetId().orElseThrow();
            state.addGeckolibData(TRIM, new Trim(trim.layerAssetId(layer.trimAssetPrefix(), asset), trim.pattern().value().decal()));
        }

        @Override
        public void submitRenderTask(RenderPassInfo<R> pass, SubmitNodeCollector collector) {

            var trim = pass.getGeckolibData(TRIM);
            if (trim == null || !pass.willRender()) return;

            var atlas = Minecraft.getInstance().getAtlasManager().getAtlasOrThrow(AtlasIds.ARMOR_TRIMS);
            var sprite = atlas.getSprite(trim.sprite());
            if (sprite == atlas.missingSprite()) return;

            var plates = getGeoModel().getBakedModel(TRIM_MODEL);
            var state = pass.renderState();
            var segments = getSegmentsForSlot(state, pass.getGeckolibData(CURRENT_SLOT));
            var stack = pass.poseStack();
            collector.order(1).submitCustomGeometry(stack, Sheets.armorTrimsSheet(trim.decal()), (pose, buffer) -> {
                var vertices = sprite.wrap(buffer);
                stack.pushPose();
                stack.last().set(pose);
                pass.renderPosed(() -> {
                    for (var segment : segments) {
                        pass.model().getBone(getBoneNameForSegment(state, segment))
                                .ifPresent(bone -> renderTrim(pass, bone, plates, vertices));
                    }
                });
                stack.popPose();
            });
        }

        private void renderTrim(RenderPassInfo<R> pass, GeoBone bone, BakedGeoModel plates, VertexConsumer vertices) {

            // The overlay supplies only the plate faces and vanilla UVs. Pose them with the animated suit.
            var stack = pass.poseStack();
            stack.pushPose();
            RenderUtil.prepMatrixForBone(stack, bone);
            plates.getBone(bone.name()).ifPresent(plate ->
                    plate.render(pass, stack, vertices, pass.packedLight(), pass.packedOverlay(), pass.renderColor()));
            for (var child : bone.children()) renderTrim(pass, child, plates, vertices);
            stack.popPose();
        }
    }
}
