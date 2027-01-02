package rearth.oritech.spaceage.client.deity_siphon;

import com.geckolib.constant.dataticket.DataTicket;
import com.geckolib.model.GeoModel;
import com.geckolib.renderer.GeoBlockRenderer;
import com.geckolib.renderer.base.BoneSnapshots;
import com.geckolib.renderer.base.GeoRenderState;
import com.geckolib.renderer.base.RenderPassInfo;
import com.geckolib.renderer.layer.builtin.AutoGlowingGeoLayer;
import net.minecraft.client.renderer.blockentity.BlockEntityRendererProvider;
import net.minecraft.client.renderer.blockentity.state.BlockEntityRenderState;
import net.minecraft.resources.Identifier;
import net.minecraft.world.phys.AABB;
import org.joml.Vector2f;
import rearth.oritech.client.renderers.blocks.MachineRenderer;
import rearth.oritech.spaceage.OritechSpaceAge;
import rearth.oritech.spaceage.block.deity_siphon.DeitySiphonBlockEntity;
import rearth.oritech.spaceage.entity.AlienDeityEntity;
import rearth.oritech.util.ColorableMachine;

import static rearth.oritech.spaceage.block.deity_siphon.DeitySiphonBlockEntity.TRACKING_SCALE;

public final class DeitySiphonRenderer<R extends BlockEntityRenderState & GeoRenderState> extends GeoBlockRenderer<DeitySiphonBlockEntity, R> {

    private static final DataTicket<Vector2f> AIM = DataTicket.create("deity_siphon_aim", Vector2f.class);

    public DeitySiphonRenderer(BlockEntityRendererProvider.Context context) {

        super(context, new Model());
        withRenderLayer(new AutoGlowingGeoLayer<>(this) {
            @Override
            protected boolean shouldRespectWorldLighting(R state) {

                return true;
            }
        });
    }

    @Override
    public void addRenderData(DeitySiphonBlockEntity siphon, Void related, R state, float partialTick) {

        super.addRenderData(siphon, related, state, partialTick);
        state.addGeckolibData(MachineRenderer.TEXTURE_OVERRIDE_TICKET, siphon.getCurrentColor());
        // Render states are reused. Leave the authored pose intact during deployment and soul release.
        state.addGeckolibData(AIM, null);
        if (siphon.releasingSouls || siphon.deityId == -1 || !siphon.isAssembled(siphon.getBlockState())) return;
        if (!(siphon.getLevel().getEntity(siphon.deityId) instanceof AlienDeityEntity deity) || !deity.isAlive()) return;

        var manager = siphon.getAnimatableInstanceCache().getManagerForId(getInstanceId(siphon, related));
        var animation = manager.getAnimationControllers().get("machine").getCurrentRawAnimation();
        if (DeitySiphonBlockEntity.PACKAGED.equals(animation) || DeitySiphonBlockEntity.SETUP.equals(animation)) return;

        // GeckoLib already rotates the base to the block facing, so the yoke needs a relative yaw.
        var delta = deity.eye(partialTick).subtract(siphon.headPivot());
        var forward = siphon.getFacingForMultiblock();
        var yaw = Math.atan2(delta.dot(forward.getCounterClockWise().getUnitVec3()), delta.dot(forward.getUnitVec3()));
        var pitch = Math.atan2(delta.y, delta.horizontalDistance());
        state.addGeckolibData(AIM, new Vector2f((float) yaw, (float) pitch));
    }

    @Override
    public void adjustModelBonesForRender(RenderPassInfo<R> pass, BoneSnapshots bones) {

        super.adjustModelBonesForRender(pass, bones);
        var aim = pass.getGeckolibData(AIM);
        if (aim == null) return;

        bones.ifPresent("yoke", bone -> {
            bone.setRotY(aim.x);
            bone.setScale(TRACKING_SCALE, TRACKING_SCALE, TRACKING_SCALE);
        });
        bones.ifPresent("ring_tilt", bone -> bone.setRotX(aim.y - bone.getBone().baseRotX()));
    }

    @Override
    public AABB getRenderBoundingBox(DeitySiphonBlockEntity siphon) {

        return new AABB(siphon.getBlockPos()).expandTowards(0, 1, 0);
    }

    private static final class Model extends GeoModel<DeitySiphonBlockEntity> {

        @Override
        public Identifier getModelResource(GeoRenderState state) {

            return OritechSpaceAge.id("deity_siphon");
        }

        @Override
        public Identifier getTextureResource(GeoRenderState state) {

            var color = state.getOrDefaultGeckolibData(MachineRenderer.TEXTURE_OVERRIDE_TICKET, ColorableMachine.ColorVariant.ORANGE);
            return ColorableMachine.getTextureForColor(OritechSpaceAge.id("textures/models/deity_siphon.png"), color);
        }

        @Override
        public Identifier getAnimationResource(DeitySiphonBlockEntity siphon) {

            return OritechSpaceAge.id("deity_siphon");
        }
    }
}
