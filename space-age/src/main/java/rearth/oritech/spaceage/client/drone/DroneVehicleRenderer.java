package rearth.oritech.spaceage.client.drone;

import com.geckolib.constant.DataTickets;
import com.geckolib.constant.dataticket.DataTicket;
import com.geckolib.renderer.GeoEntityRenderer;
import com.geckolib.renderer.base.GeoRenderState;
import com.geckolib.renderer.base.RenderPassInfo;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.math.Axis;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.entity.EntityRendererProvider;
import net.minecraft.client.renderer.entity.state.EntityRenderState;
import net.minecraft.util.Mth;
import net.minecraft.world.phys.AABB;
import net.neoforged.neoforge.client.event.RenderPlayerEvent;
import org.joml.Quaternionf;
import rearth.oritech.spaceage.entity.DroneVehicleEntity;

public final class DroneVehicleRenderer<R extends EntityRenderState & GeoRenderState> extends GeoEntityRenderer<DroneVehicleEntity, R> {

    private static final DataTicket<Float> BANK = DataTicket.create("oritech_space_age.drone_bank", Float.class);
    private static final float TILT_PIVOT = .23f;

    public DroneVehicleRenderer(EntityRendererProvider.Context context) {

        super(context, new DroneVehicleModel<>());
        shadowRadius = .55f;
    }

    public static void tiltPilot(RenderPlayerEvent.Pre<?> event) {

        var state = event.getRenderState();
        var level = Minecraft.getInstance().level;
        var pilot = level == null ? null : level.getEntity(state.id);
        if (pilot == null || !(pilot.getVehicle() instanceof DroneVehicleEntity drone)) return;

        var partial = state.partialTick;
        var yaw = drone.getYRot(partial);
        // Keep the head free to turn as the body follows the seat.
        state.yRot = Mth.clamp(Mth.wrapDegrees(state.yRot + state.bodyRot - yaw), -85, 85);
        state.bodyRot = yaw;

        // Player submission starts in world axes. Rotate around the same point as the drone.
        var rotation = tilt(drone.getXRot(partial), drone.getBank(partial))
                .rotateY(yaw * Mth.DEG_TO_RAD).premul(Axis.YP.rotationDegrees(-yaw));
        var pivotX = (float) (Mth.lerp((double) partial, drone.xOld, drone.getX()) - state.x);
        var pivotY = (float) (Mth.lerp((double) partial, drone.yOld, drone.getY()) - state.y) + TILT_PIVOT;
        var pivotZ = (float) (Mth.lerp((double) partial, drone.zOld, drone.getZ()) - state.z);
        event.getPoseStack().rotateAround(rotation, pivotX, pivotY, pivotZ);
    }

    private static Quaternionf tilt(float pitch, float bank) {

        return Axis.ZP.rotationDegrees(bank).rotateX(pitch * Mth.DEG_TO_RAD);
    }

    @Override
    public void addRenderData(DroneVehicleEntity drone, Void related, R state, float partialTick) {

        state.addGeckolibData(BANK, drone.getBank(partialTick));
    }

    @Override
    protected float calculateYRot(DroneVehicleEntity drone, float headYaw, float partialTick) {

        return drone.getYRot(partialTick);
    }

    @Override
    protected void applyRotations(RenderPassInfo<R> pass, PoseStack stack, float scale) {

        super.applyRotations(pass, stack, scale);
        // The model faces -Z, so its local pitch and roll axes are reversed.
        stack.rotateAround(tilt(-pass.getGeckolibData(DataTickets.ENTITY_PITCH), -pass.getGeckolibData(BANK)), 0, TILT_PIVOT, 0);
    }

    @Override
    protected AABB getBoundingBoxForCulling(DroneVehicleEntity drone) {

        return super.getBoundingBoxForCulling(drone).inflate(.7, .3, .7);
    }
}
