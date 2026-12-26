package rearth.oritech.client.drone;

import com.geckolib.animatable.GeoAnimatable;
import com.geckolib.model.DefaultedEntityGeoModel;
import rearth.oritech.Oritech;

public final class DroneVehicleModel<T extends GeoAnimatable> extends DefaultedEntityGeoModel<T> {

    public DroneVehicleModel() {

        super(Oritech.id("drone_vehicle"));
    }
}
