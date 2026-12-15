package rearth.oritech.spaceage.client.drone;

import com.geckolib.animatable.GeoAnimatable;
import com.geckolib.model.DefaultedEntityGeoModel;
import rearth.oritech.spaceage.OritechSpaceAge;

public final class DroneVehicleModel<T extends GeoAnimatable> extends DefaultedEntityGeoModel<T> {

    public DroneVehicleModel() {

        super(OritechSpaceAge.id("drone_vehicle"));
    }
}
