package rearth.oritech.spaceage.simulation.flight;

import rearth.oritech.spaceage.simulation.AsteroidImpactRules;
import rearth.oritech.spaceage.simulation.SpaceBalance;
import rearth.oritech.spaceage.simulation.SpaceObjects;
import rearth.oritech.spaceage.simulation.SpaceSimulation;
import rearth.oritech.spaceage.simulation.SpaceSimulation.ActionAddonType;
import rearth.oritech.spaceage.simulation.flight.RocketFlightPathCalculator.ArrivalPrediction;
import rearth.oritech.spaceage.simulation.flight.RocketFlightPathCalculator.NavigationAbortMoment;
import rearth.oritech.spaceage.simulation.flight.RocketFlightPathCalculator.NavigationFailure;
import rearth.oritech.spaceage.simulation.flight.RocketFlightPathCalculator.PathPhase;
import rearth.oritech.spaceage.simulation.flight.RocketFlightPathCalculator.PathSample;
import rearth.oritech.spaceage.simulation.flight.RocketFlightPathCalculator.TerminalState;
import rearth.oritech.spaceage.simulation.flight.RocketFlightPathState.Context;
import rearth.oritech.spaceage.simulation.flight.RocketFlightPathState.Craft;
import rearth.oritech.spaceage.simulation.power.SolarPower;
import rearth.oritech.spaceage.simulation.survey.SurveyRules;

import java.util.ArrayList;
import java.util.List;
import java.util.Random;
import java.util.Set;

/**
 * Runs one Navigate To card against an already-created craft.
 */
final class RocketFlightNavigation {

    // Arrival tolerances absorb normal floating-point integration leftovers.
    private static final double POSITION_TOLERANCE = 0.01;
    private static final double VELOCITY_TOLERANCE = 0.01;

    private RocketFlightNavigation() {
    }

    static boolean navigate(SpaceSimulation.FlightPlanAction action, Craft craft, Context context) {

        var target = context.objects.get(action.targetId());
        if (target == null) {
            craft.blockedState = TerminalState.TARGET_UNAVAILABLE;
            return false;
        }

        if (target.type() == SpaceObjects.ObjectType.CRAFT) {
            // Stations are frozen when the card is created; any later host movement invalidates the card.
            var frozen = action.settings().docking();
            var station = context.stations.get(target.id());
            if (station == null || !frozen.host().equals(target.id()) || station.revision() != frozen.revision()
                    || Math.hypot(station.position().x() - frozen.x(), station.position().y() - frozen.y()) > .001) {
                craft.blockedState = TerminalState.TARGET_UNAVAILABLE;
                return false;
            }
        }

        if (missingSolar(target, craft, context)) return false;
        var angle = targetPointAngle(action, craft, target);
        return navigateLeg(action, craft, context, angle);
    }

    /**
     * Only solar craft may approach the Sun collector ring or stations inside it.
     */
    private static boolean missingSolar(SpaceSimulation.SpaceObjectData target, Craft craft, Context context) {

        var station = context.stations.get(target.id());
        var solarTarget = target.id().equals(SpaceSimulation.SUN_ID)
                || target.type() == SpaceObjects.ObjectType.CRAFT && station != null && SolarPower.sunRegion(station.position());

        if (!solarTarget || SolarPower.rating(SolarPower.structures(craft)) > 0) return false;
        craft.blockedState = TerminalState.SOLAR_REQUIRED;
        return true;
    }

    private static boolean fail(Craft craft, List<PathSample> samples, TerminalState state) {

        craft.blockedState = state;
        appendSamples(craft, samples);
        return false;
    }

    private static boolean exceedsTimeLimit(RocketTransferRoute.Route route, Craft craft) {

        if (route == null || route.duration() <= SpaceBalance.MAX_TRANSFER_SECONDS) return false;
        craft.navigationFailure = new NavigationFailure("time_limit", route.duration(), SpaceBalance.MAX_TRANSFER_SECONDS);
        craft.blockedState = TerminalState.INTEGRATION_TIME_LIMIT;
        return true;
    }

    /**
     * Flies the whole card at once: check the requirements, solve the route, then apply its events one by one.
     * Conditions can end the card early.
     */
    private static boolean navigateLeg(SpaceSimulation.FlightPlanAction action, Craft craft,
                                       Context context, double destinationAngle) {

        var target = context.objects.get(action.targetId());

        if (craft.segments.isEmpty()) {
            craft.blockedState = TerminalState.EMPTY_CRAFT;
            return false;
        }

        if (target.type() == SpaceObjects.ObjectType.ASTEROID && action.orbit() == SpaceSimulation.OrbitBand.SURFACE
                && target.detectionState() != SpaceObjects.DetectionState.PRECISE) {
            craft.blockedState = TerminalState.PRECISE_POSITION_REQUIRED;
            return false;
        }
        while (RocketFlightPathCalculator.finishStage(action, craft, context)) {
            // Empty stages are valid when a saved plan is reused on a smaller rocket.
        }

        var destination = targetPoint(target.xAt(craft.time), target.yAt(craft.time), SurveyRules.orbitRadius(target, action.orbit()), destinationAngle);

        var startTime = craft.time;

        // Custom arrival speeds point along the direct line to the target.
        var approachX = destination.x - craft.x;
        var approachY = destination.y - craft.y;
        var approachLength = Math.hypot(approachX, approachY);
        approachX = approachLength < 1 ? 1 : approachX / approachLength;
        approachY = approachLength < 1 ? 0 : approachY / approachLength;

        var targetSpeed = action.velocityMode() == SpaceSimulation.ArrivalVelocityMode.CUSTOM
                ? action.targetVelocity() : 0;
        var targetVelocityX = target.velocityXAt(craft.time) + approachX * targetSpeed;
        var targetVelocityY = target.velocityYAt(craft.time) + approachY * targetSpeed;

        // Landings always come straight down instead.
        if (action.orbit() == SpaceSimulation.OrbitBand.SURFACE && RocketTransferRoute.hasSurface(target)) {
            targetVelocityX = target.velocityXAt(craft.time) - Math.cos(destinationAngle) * targetSpeed;
            targetVelocityY = target.velocityYAt(craft.time) - Math.sin(destinationAngle) * targetSpeed;
        }

        var samples = new ArrayList<PathSample>();

        // An altitude condition can already be met before departure.
        var altitude = altitude(target, craft.x, craft.y, craft.time);
        var immediate = action.addons().stream().filter(addon -> addon.type().isAltitude()
                && addon.type().altitudeReached(altitude, addon.value())).findFirst().orElse(null);
        if (immediate != null) {
            samples.add(craft.createSample(PathPhase.COAST, action.targetId(), action.id(), Set.of()));
            appendSamples(craft, samples);
            abort(action, craft, context, new Abort(immediate, altitude), destination);
            return true;
        }

        // The craft may already be at its destination.
        if (completeArrival(action, craft, target, destination, targetVelocityX, targetVelocityY, samples, context, null))
            return true;

        var route = RocketTransferRoute.solve(craft, context, action, target, destination.x, destination.y);
        if (exceedsTimeLimit(route, craft)) return false;
        if (route == null) return fail(craft, samples, TerminalState.NO_FEASIBLE_TRANSFER);

        var transferPlan = new TransferPlan(craft.time, route);

        // The real arrival direction is only known now that the route is solved.
        var end = route.curve().atDistance(route.curve().length(), targetSpeed);
        targetVelocityX = target.velocityXAt(startTime + route.duration()) + end.vx();
        targetVelocityY = target.velocityYAt(startTime + route.duration()) + end.vy();

        samples.add(craft.createSample(PathPhase.COAST, action.targetId(), action.id(), Set.of()));
        for (var event : route.events()) {
            // The target may be moving, so aim for its current position.
            destination = targetPoint(target.xAt(craft.time), target.yAt(craft.time), SurveyRules.orbitRadius(target, action.orbit()), destinationAngle);
            var abort = navigationAbort(action, craft, destination, transferPlan, context);
            if (abort != null) {
                appendSamples(craft, samples);
                abort(action, craft, context, abort, destination);
                return true;
            }

            // Consume the resources, stopping within the event if the condition is reached before its end.
            var seconds = eventDuration(action, craft, target, destination, transferPlan, event);
            craft.atmosphere = event.atmosphere();
            EventTransfer.apply(craft, event.rates(), seconds);
            craft.time += seconds;

            // Move along the route. It is relative to the target, so the target's own motion is added on top.
            var fraction = seconds / event.seconds();
            var acceleration = (event.endSpeed() - event.initialSpeed()) / event.seconds();
            var travelled = fraction >= 1 ? event.end() : event.start() + event.initialSpeed() * seconds + .5 * acceleration * seconds * seconds;
            var velocity = fraction >= 1 ? event.endSpeed() : Math.max(0, event.initialSpeed() + acceleration * seconds);
            var position = route.curve().atDistance(travelled, velocity);
            craft.x = position.x() + target.xAt(craft.time) - target.xAt(startTime);
            craft.y = position.y() + target.yAt(craft.time) - target.yAt(startTime);
            craft.velocityX = position.vx() + target.velocityXAt(craft.time);
            craft.velocityY = position.vy() + target.velocityYAt(craft.time);

            var heading = route.curve().atDistance(travelled, 1);
            craft.headingX = heading.vx();
            craft.headingY = heading.vy();

            var phase = event.direction() > 0 ? PathPhase.ACCELERATE
                    : event.fuelFactor() == 0 ? PathPhase.PARACHUTE
                    : event.direction() < 0 ? PathPhase.BRAKE : PathPhase.COAST;
            samples.add(craft.createSample(phase, action.targetId(), action.id(), event.firing()).withResourceRates(event.rates()));

            // Check the condition again at the new position.
            destination = targetPoint(target.xAt(craft.time), target.yAt(craft.time), SurveyRules.orbitRadius(target, action.orbit()), destinationAngle);
            var stopped = navigationAbort(action, craft, destination, transferPlan, context);
            if (stopped != null) {
                appendSamples(craft, samples);
                abort(action, craft, context, stopped, destination);
                return true;
            }

            while (RocketFlightPathCalculator.finishStage(action, craft, context)) {
                samples.add(craft.createSample(PathPhase.COAST, action.targetId(), action.id(), Set.of()));
            }
        }

        craft.atmosphere = false;
        destination = targetPoint(target.xAt(craft.time), target.yAt(craft.time), SurveyRules.orbitRadius(target, action.orbit()), destinationAngle);

        if (completeArrival(action, craft, target, destination, targetVelocityX, targetVelocityY, samples, context, route))
            return true;

        return fail(craft, samples, TerminalState.NO_FEASIBLE_TRANSFER);
    }

    /**
     * Seconds of this event to fly until the condition of the card is reached, or its full duration.
     */
    private static double eventDuration(SpaceSimulation.FlightPlanAction action, Craft craft,
                                        SpaceSimulation.SpaceObjectData target, Point destination,
                                        TransferPlan plan, EventTransfer.Event event) {

        if (action.addons().isEmpty() || !action.addons().getFirst().type().isNavigationCondition())
            return event.seconds();

        var addon = action.addons().getFirst();
        if (addon.type() == ActionAddonType.TIME_BEFORE_ARRIVAL)
            return Math.min(event.seconds(), Math.max(0, plan.transfer.duration() - (craft.time - plan.startTime) - addon.value()));

        if (addon.type().isAltitude())
            return altitudeDuration(craft, target, plan, event, addon);

        // Distances to a moving target have no simple formula, so search the moment instead.
        var low = 0d;
        var high = event.seconds();
        var acceleration = (event.endSpeed() - event.initialSpeed()) / event.seconds();
        var found = false;
        for (int iteration = 0; iteration < 40; iteration++) {
            var seconds = iteration == 0 ? high : (low + high) * .5;
            var travelled = event.start() + event.initialSpeed() * seconds + .5 * acceleration * seconds * seconds;

            var position = plan.transfer.curve().atDistance(travelled, 0);
            var x = position.x() + target.xAt(craft.time + seconds) - target.xAt(plan.startTime);
            var y = position.y() + target.yAt(craft.time + seconds) - target.yAt(plan.startTime);
            var distance = Math.hypot(destination.x + target.xAt(craft.time + seconds) - target.xAt(craft.time) - x,
                    destination.y + target.yAt(craft.time + seconds) - target.yAt(craft.time) - y);

            var value = addon.type() == ActionAddonType.DESIRED_UNCERTAINTY
                    ? AsteroidImpactRules.landingUncertaintyBlocks(distance) : distance;
            if (value <= addon.value()) {
                found = true;
                high = seconds;
            } else {
                if (!found) return event.seconds();
                low = seconds;
            }
        }
        return high;
    }

    private static double altitudeDuration(Craft craft, SpaceSimulation.SpaceObjectData target,
                                           TransferPlan plan, EventTransfer.Event event, SpaceSimulation.ActionAddon addon) {

        var acceleration = (event.endSpeed() - event.initialSpeed()) / event.seconds();
        // A curved leg can cross the threshold twice within one event. Find the first crossing.
        for (int part = 1; part <= 32; part++) {
            var low = event.seconds() * (part - 1) / 32;

            var high = event.seconds() * part / 32;
            if (!addon.type().altitudeReached(altitudeAt(craft, target, plan, event, acceleration, high), addon.value()))
                continue;

            // Narrow it down within this part.
            for (int iteration = 0; iteration < 40; iteration++) {
                var seconds = (low + high) / 2;
                if (addon.type().altitudeReached(altitudeAt(craft, target, plan, event, acceleration, seconds), addon.value())) {
                    high = seconds;
                } else {
                    low = seconds;
                }
            }
            return high;
        }
        return event.seconds();
    }

    private static double altitudeAt(Craft craft, SpaceSimulation.SpaceObjectData target, TransferPlan plan,
                                     EventTransfer.Event event, double acceleration, double seconds) {

        var travelled = event.start() + event.initialSpeed() * seconds + .5 * acceleration * seconds * seconds;
        var position = plan.transfer.curve().atDistance(travelled, 0);
        return altitude(target, position.x() + target.xAt(craft.time + seconds) - target.xAt(plan.startTime),
                position.y() + target.yAt(craft.time + seconds) - target.yAt(plan.startTime), craft.time + seconds);
    }

    private static double altitude(SpaceSimulation.SpaceObjectData target, double x, double y, double time) {

        return Math.max(0, Math.hypot(x - target.xAt(time), y - target.yAt(time)) - target.radius());
    }

    /**
     * Records that the condition of a card stopped it early.
     */
    private static void abort(SpaceSimulation.FlightPlanAction action, Craft craft, Context context, Abort abort, Point destination) {

        if (action.targetId().equals(SpaceObjects.EARTH_ID) && action.orbit() == SpaceSimulation.OrbitBand.SURFACE)
            craft.lastEarthSurfaceAction = action;

        context.navigationAborts.add(new NavigationAbortMoment(action.id(), craft.branchId,
                abort.addon.id(), abort.actualValue, craft.time, craft.x, craft.y, destination.x, destination.y));
    }

    /**
     * Returns the condition of the card if it is currently reached, otherwise null.
     */
    private static Abort navigationAbort(SpaceSimulation.FlightPlanAction action, Craft craft,
                                         Point destination, TransferPlan transferPlan, Context context) {

        if (action.addons().isEmpty()) return null;

        var addon = action.addons().getFirst();
        if (!addon.type().isNavigationCondition()) return null;

        var distance = Math.hypot(destination.x - craft.x, destination.y - craft.y);
        var actual = switch (addon.type()) {
            case DISTANCE_FROM_TARGET -> distance;
            case TIME_BEFORE_ARRIVAL ->
                    Math.max(0, transferPlan.transfer.duration() - (craft.time - transferPlan.startTime));
            case DESIRED_UNCERTAINTY -> AsteroidImpactRules.landingUncertaintyBlocks(distance);
            case ALTITUDE_BELOW, ALTITUDE_ABOVE ->
                    altitude(context.objects.get(action.targetId()), craft.x, craft.y, craft.time);
            case LOW_RF, LOW_FUEL, DURATION -> Double.POSITIVE_INFINITY;
        };

        var reached = addon.type().isAltitude() ? addon.type().altitudeReached(actual, addon.value()) : actual <= addon.value() + 1e-7;
        return reached ? new Abort(addon, actual) : null;
    }

    /**
     * Finishes the card if the craft is at its destination with the right speed, and predicts what happens on impact.
     */
    private static boolean completeArrival(SpaceSimulation.FlightPlanAction action, Craft craft,
                                           SpaceSimulation.SpaceObjectData target, Point destination,
                                           double targetVelocityX, double targetVelocityY,
                                           List<PathSample> samples,
                                           Context context, RocketTransferRoute.Route route) {

        // Separations during the leg can remove the solar hardware.
        if (missingSolar(target, craft, context)) return false;

        var distance = Math.hypot(destination.x - craft.x, destination.y - craft.y);
        if (distance > POSITION_TOLERANCE || (action.velocityMode() != SpaceSimulation.ArrivalVelocityMode.MAXIMUM
                && !(Math.hypot(craft.velocityX - targetVelocityX, craft.velocityY - targetVelocityY)
                <= VELOCITY_TOLERANCE * 2))) return false;

        // Remove the remaining inaccuracy.
        craft.x = destination.x;
        craft.y = destination.y;
        if (action.velocityMode() != SpaceSimulation.ArrivalVelocityMode.MAXIMUM) {
            craft.velocityX = targetVelocityX;
            craft.velocityY = targetVelocityY;
        }

        samples.add(craft.createSample(PathPhase.COAST, action.targetId(), action.id(), Set.of()));
        appendSamples(craft, samples);
        craft.currentTarget = target.id();
        craft.currentOrbit = action.orbit();

        // Anything solid can be hit too hard.
        if (action.orbit() == SpaceSimulation.OrbitBand.SURFACE && target.type() != SpaceObjects.ObjectType.SURVEY_REGION
                && target.type() != SpaceObjects.ObjectType.CRAFT && target.type() != SpaceObjects.ObjectType.WAYPOINT) {
            if (target.id().equals(SpaceObjects.EARTH_ID)) craft.lastEarthSurfaceAction = action;

            var relativeSpeed = Math.hypot(craft.velocityX - target.velocityXAt(craft.time), craft.velocityY - target.velocityYAt(craft.time));
            var prediction = AsteroidImpactRules.predictArrival(craft.rocketMass(), target, relativeSpeed,
                    craft.attachedAsteroid, action, craft.explosiveEnergy());
            context.arrivalPredictions.add(new ArrivalPrediction(action.id(), craft.branchId,
                    target.id(), prediction, route == null ? ParachuteLanding.Result.NONE : route.parachutes()));
            if (prediction.outcome() != AsteroidImpactRules.ArrivalOutcome.SAFE_APPROACH) craft.destroyed = true;
        }

        return true;
    }

    /**
     * Adds samples to the path, and drops the ones lying on a continuous motion between their neighbours.
     */
    private static void appendSamples(Craft craft,
                                      List<PathSample> samples) {

        if (samples.isEmpty()) return;
        for (var sample : samples) {
            var size = craft.samples.size();
            if (size >= 2) {
                var a = craft.samples.get(size - 2);
                var b = craft.samples.get(size - 1);
                var first = b.timeSeconds() - a.timeSeconds();
                var second = sample.timeSeconds() - b.timeSeconds();

                if (first > 0 && second > 0 && b.phase() == sample.phase() && b.stage() == sample.stage()
                        && b.actionId().equals(sample.actionId()) && b.connectedSegments().equals(sample.connectedSegments())
                        && b.resourceRates().equals(sample.resourceRates())
                        && b.firingSegments().equals(sample.firingSegments()) && b.attachedAsteroidId().equals(sample.attachedAsteroidId())
                        && sameMotion(a, b, sample)) {
                    craft.samples.removeLast();
                }
            }
            craft.samples.add(sample);
        }
    }

    /**
     * Whether b is where a craft moving from a to c would be at that time.
     */
    private static boolean sameMotion(PathSample a, PathSample b, PathSample c) {

        var state = new FlightMotion(a, c).at((b.timeSeconds() - a.timeSeconds()) / (c.timeSeconds() - a.timeSeconds()));
        return Math.hypot(state.x() - b.x(), state.y() - b.y()) < 1e-5
                && Math.hypot(state.vx() - b.velocityX(), state.vy() - b.velocityY()) < 1e-7;
    }

    private static double targetPointAngle(SpaceSimulation.FlightPlanAction action, Craft craft,
                                           SpaceSimulation.SpaceObjectData target) {

        // Earth landings are set by their world coordinates.
        if (target.id().equals(SpaceObjects.EARTH_ID) && action.orbit() == SpaceSimulation.OrbitBand.SURFACE)
            return SpaceBalance.surfaceAngle((double) action.landingX() + action.landingOffsetX(),
                    (double) action.landingZ() + action.landingOffsetZ());

        var nearestAngle = Math.atan2(craft.y - target.yAt(craft.time), craft.x - target.xAt(craft.time));
        if (SpaceBalance.passesThroughOrbit(action)) {
            // Aim midway between stations so a full ring still has safe arrival points.
            var spacing = Math.TAU / SpaceBalance.slots(target.id(), action.orbit());
            return Math.PI + (Math.floor((nearestAngle - Math.PI) / spacing) + .5) * spacing;
        }

        // Orbits with slots use the angle of the reserved one.
        if (SpaceBalance.hasSlots(target.id(), action.orbit()) && action.service().slot() >= 0)
            return Math.PI + Math.PI * 2 * action.service().slot() / SpaceBalance.slots(target.id(), action.orbit());

        return nearestAngle + targetPointOffset(action);
    }

    /**
     * Stable per-card offset keeps each approach point in the same place after recalculation.
     */
    static double targetPointOffset(SpaceSimulation.FlightPlanAction action) {

        var seed = action.id().getMostSignificantBits() ^ Long.rotateLeft(action.id().getLeastSignificantBits(), 32);
        return (new Random(seed).nextDouble() * 2 - 1) * SpaceBalance.TARGET_ANGLE_SPREAD;
    }

    private static Point targetPoint(double x, double y, double orbitRadius, double angle) {

        return new Point(x + Math.cos(angle) * orbitRadius, y + Math.sin(angle) * orbitRadius);
    }

    /**
     * The complete card is solved before any fuel is consumed.
     */
    private record TransferPlan(double startTime, RocketTransferRoute.Route transfer) {

    }

    private record Abort(SpaceSimulation.ActionAddon addon, double actualValue) {

    }

    private record Point(double x, double y) {

    }
}
