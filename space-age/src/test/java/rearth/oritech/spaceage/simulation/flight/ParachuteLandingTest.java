package rearth.oritech.spaceage.simulation.flight;

import org.junit.jupiter.api.Test;
import rearth.oritech.spaceage.simulation.SpaceObjects;
import rearth.oritech.spaceage.simulation.SpaceSimulation.ActionType;
import rearth.oritech.spaceage.simulation.SpaceSimulation.ArrivalVelocityMode;
import rearth.oritech.spaceage.simulation.SpaceSimulation.FlightPlanAction;
import rearth.oritech.spaceage.simulation.SpaceSimulation.OrbitBand;

import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class ParachuteLandingTest {

    @Test
    void parachutesOnlyDiscountStoppedEarthSurfaceArrivals() {

        var action = FlightPlanAction.create(ActionType.NAVIGATE_TO).withTarget(SpaceObjects.EARTH_ID).withOrbit(OrbitBand.SURFACE);
        assertTrue(ParachuteLanding.eligible(action));
        assertFalse(ParachuteLanding.eligible(action.withVelocity(ArrivalVelocityMode.MAXIMUM, 0)));
        assertFalse(ParachuteLanding.eligible(action.withOrbit(OrbitBand.LOW)));
        assertFalse(ParachuteLanding.eligible(action.withTarget(UUID.randomUUID())));
    }
}
