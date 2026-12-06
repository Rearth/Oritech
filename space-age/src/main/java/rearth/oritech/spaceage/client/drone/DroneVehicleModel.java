package rearth.oritech.spaceage.client.drone;

import com.geckolib.animatable.GeoAnimatable;
import com.geckolib.model.DefaultedEntityGeoModel;
import com.geckolib.renderer.base.GeoRenderState;
import net.minecraft.resources.Identifier;
import rearth.oritech.Oritech;
import rearth.oritech.spaceage.OritechSpaceAge;

public final class DroneVehicleModel<T extends GeoAnimatable> extends DefaultedEntityGeoModel<T> {

    public DroneVehicleModel() {

        super(OritechSpaceAge.id("drone_vehicle"));
    }

    @Override
    public Identifier getTextureResource(GeoRenderState state) {

        return Oritech.id("textures/models/drone_port.png");
    }
}
