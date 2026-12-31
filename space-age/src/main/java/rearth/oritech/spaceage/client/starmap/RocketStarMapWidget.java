package rearth.oritech.spaceage.client.starmap;

import net.minecraft.ChatFormatting;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.render.TextureSetup;
import net.minecraft.client.renderer.RenderPipelines;
import net.minecraft.client.renderer.blockentity.AbstractEndPortalRenderer;
import net.minecraft.client.renderer.texture.AbstractTexture;
import net.minecraft.network.chat.Component;
import rearth.oritech.api.screen.OritechSurface;
import rearth.oritech.api.screen.UIComponent;
import rearth.oritech.api.screen.widgets.ButtonWidget;
import rearth.oritech.api.screen.widgets.ToggleWidget;
import rearth.oritech.spaceage.client.SpaceAgeButtons;
import rearth.oritech.spaceage.client.mission_control.FleetViewPreferences;
import rearth.oritech.spaceage.client.starmap.StarMapIconGroups.Icon;
import rearth.oritech.spaceage.simulation.SpaceBalance;
import rearth.oritech.spaceage.simulation.SpaceObjects;
import rearth.oritech.spaceage.simulation.SpaceSimulation;
import rearth.oritech.spaceage.simulation.flight.FlightMotion;
import rearth.oritech.spaceage.simulation.flight.NavigationWaypoint;
import rearth.oritech.spaceage.simulation.flight.RocketFlightPathCalculator;
import rearth.oritech.spaceage.simulation.rocket.ActiveRocketData;
import rearth.oritech.spaceage.simulation.rocket.RocketPayloads;
import rearth.oritech.spaceage.simulation.rocket.SpacecraftModel;
import rearth.oritech.spaceage.simulation.rocket.StaticRocketSegment;
import rearth.oritech.spaceage.simulation.power.SolarPower;
import rearth.oritech.spaceage.simulation.survey.SpaceCommunications;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;
import java.util.function.Consumer;
import java.util.stream.Collectors;

/**
 * A pannable and zoomable view of the shared solar-system plane.
 */
public final class RocketStarMapWidget extends UIComponent {

    // Celestial object state, orbit geometry, and object hover detection.
    private final StarMapObjects mapObjects = new StarMapObjects();
    private final StarMapIconGroups iconGroups = new StarMapIconGroups();

    // One rocket icon at the end of each surviving branch.
    private final List<BranchMarker> rocketMarkers = new ArrayList<>();

    private final ActiveRocketData rocket;
    // Group boosters released together into one map marker.
    private final List<SeparationMarker> separationMarkers = new ArrayList<>();

    // Find a branch preview for selection and statistics.
    private final Map<UUID, RocketFlightPathCalculator.CraftPath> pathsByBranch = new HashMap<>();
    // Full visible path detail for tooltips, rebuilt only when the view or flight changes.
    private final Map<UUID, List<RenderedPathSegment>> renderedPathsByBranch = new HashMap<>();

    // Find the card behind a sample or arrival event.
    private final Map<UUID, SpaceSimulation.FlightPlanAction> actionsById = new HashMap<>();
    // Stable fallback labels shared with the assembler's segment ordering.
    private final Map<SpaceSimulation.SegmentRef, String> defaultSegmentNames = new HashMap<>();

    // Tell the planner when the player selects a surface or orbit.
    private final Consumer<NavigationSelection> selectionListener;
    // Ask the planner to open the target's right-click menu.
    private final Consumer<NavigationContextRequest> contextMenuListener;

    private final StarMapCamera camera = new StarMapCamera();

    // Header controls restore useful views after manual panning and zooming.
    private final ButtonWidget fitSystemButton;
    private final ButtonWidget fitRouteButton;
    private final ToggleWidget beamsButton;
    private final ToggleWidget sunButton;

    // Fleet view: craft models, collapsed craft and the names of their segments.
    private Map<UUID, SpacecraftIcon.Pose> fleetCraft = Map.of();
    private Set<UUID> hiddenBranches = Set.of();
    private Map<UUID, Map<SpaceSimulation.SegmentRef, String>> branchSegmentNames = Map.of();

    // Options in the legend.
    private boolean showBeams = true;
    private Runnable sunVisibilityListener;

    // Simplified draw geometry is reused while the player is looking at a stationary map.
    private List<StarMapLineRenderer.Line> cachedLines = List.of();
    private List<StarMapLineRenderer.Line> cachedFlightLines = List.of();
    private List<StarMapBeamRenderer.Link> cachedBeamLinks = List.of();
    private View cachedView;
    // A stationary pointer does not need another search through all trajectory samples every frame.
    private PathHover cachedPathHover;

    // World-space curves rebuilt only when the flight preview changes.
    private RocketMapPaths mapPaths;

    // Current solar system and draft plan used for labels and selection.
    private SpaceSimulation.FlightPlannerSnapshot snapshot;
    // Calculated flight samples and events shown by the map.
    private RocketFlightPathCalculator.FlightPath flightPath;

    // Branch drawn brightly and used for the statistics panel.
    private UUID selectedBranch;
    // Surface or orbit currently selected in the planner.
    private NavigationSelection selectedTarget;

    // Object icon under the pointer this frame.
    private StarMapObjects.Entry hoveredObject;
    // Surface or orbit under the pointer, ready for selection.
    private NavigationSelection hoveredSelection;
    // Booster event under the pointer, shown before other tooltips.
    private SeparationMarker hoveredSeparation;
    // Path state under the pointer, including interpolated speed.
    private StarMapTooltip.PathPoint hoveredPathPoint;

    // Communication nodes whose relay slots are drawn as coverage rings.
    private List<SpaceCommunications.Node> coverageNodes = List.of();

    // A left-button press is active inside the map.
    private boolean dragging;
    // Prevent a pan from also selecting the target under the pointer.
    private boolean movedWhileDragging;

    // The planner can hide map tooltips while a popup is open.
    private boolean tooltipsEnabled = true;
    // The compact trajectory key expands only when requested.
    private boolean legendExpanded;

    private UIComponent hoveredMapControl;

    // Names of craft, and of those towing an asteroid.
    private Map<UUID, Component> craftLabels = Map.of();
    private Map<UUID, Component> tugNames = Map.of();

    // Range of the ground antennas. Negative values draw no ring.
    private double commandAltitude = -2;

    public RocketStarMapWidget(int x, int y, int width, int height,
                               SpaceSimulation.FlightPlannerSnapshot snapshot,
                               RocketFlightPathCalculator.FlightPath flightPath,
                               ActiveRocketData rocket,
                               UUID selectedBranch, NavigationSelection selectedTarget,
                               Consumer<NavigationSelection> selectionListener,
                               Consumer<NavigationContextRequest> contextMenuListener) {

        super(x, y, width, height);
        surface = OritechSurface.NONE;
        this.rocket = rocket;
        this.selectionListener = selectionListener;
        this.contextMenuListener = contextMenuListener;
        this.selectedTarget = selectedTarget;

        beamsButton = new ToggleWidget(0, 0, 130,
                Component.translatable("screen.oritech_space_age.map.beams"), showBeams, (toggle, value) -> {
            showBeams = value;
            cachedView = null;
        }).withTextColor(0xFFCAD8E5);
        beamsButton.withTooltip(Component.translatable("screen.oritech_space_age.map.beams_tooltip"));

        sunButton = new ToggleWidget(0, 0, 180, Component.translatable("screen.oritech_space_age.sun_filter"),
                FleetViewPreferences.showSun(), (toggle, value) -> {
            FleetViewPreferences.toggleSun();
            var currentSnapshot = this.snapshot;
            this.snapshot = null;
            updateFlightPath(currentSnapshot, this.flightPath, this.selectedBranch);
            if (sunVisibilityListener != null) sunVisibilityListener.run();
        }).withTextColor(0xFFCAD8E5);
        sunButton.withTooltip(Component.translatable("screen.oritech_space_age.sun_filter_tooltip"));

        fitSystemButton = SpaceAgeButtons.darkPanel(x + width - 118, y + 3, 52, 14,
                Component.translatable("screen.oritech_space_age.map.fit_system"), ignored -> fitSystem());
        fitSystemButton.withTooltip(
                Component.translatable("screen.oritech_space_age.map.fit_system_tooltip"),
                Component.translatable("screen.oritech_space_age.map_controls"));

        fitRouteButton = SpaceAgeButtons.darkPanel(x + width - 62, y + 3, 52, 14,
                Component.translatable("screen.oritech_space_age.map.fit_route"), ignored -> fitFlightPath());
        fitRouteButton.withTooltip(
                Component.translatable("screen.oritech_space_age.map.fit_route_tooltip"),
                Component.translatable("screen.oritech_space_age.map_controls"));

        var segments = SpaceSimulation.SegmentRef.displayOrder(rocket);
        for (int index = 0; index < segments.size(); index++) {
            defaultSegmentNames.put(segments.get(index), "S" + (index + 1));
        }

        updateFlightPath(snapshot, flightPath, selectedBranch);
        fitSystem();
        fitFlightPath();
    }

    private static double interpolatePathSpeed(RocketFlightPathCalculator.PathSample first,
                                               RocketFlightPathCalculator.PathSample second,
                                               double progress) {

        // Approximate speed along the short displayed chord between two trajectory samples.
        var velocityX = first.velocityX() + (second.velocityX() - first.velocityX()) * progress;
        var velocityY = first.velocityY() + (second.velocityY() - first.velocityY()) * progress;
        return Math.hypot(velocityX, velocityY);
    }

    public static Component objectName(SpaceObjects.ObjectType type) {

        return Component.translatable("screen.oritech_space_age.object." + type.name().toLowerCase(Locale.ROOT));
    }

    public static Component objectName(SpaceSimulation.SpaceObjectData object) {

        if (object.strange())
            return Component.literal("XzMxQrrVn").withStyle(ChatFormatting.OBFUSCATED, ChatFormatting.LIGHT_PURPLE);

        if (object.type() == SpaceObjects.ObjectType.WAYPOINT)
            return Component.translatable("screen.oritech_space_age.waypoint", Math.round(object.x()), Math.round(object.y()));

        if (object.type() == SpaceObjects.ObjectType.RESOURCE_BODY)
            return StarMapObjects.resourceBodyText(object, "name", object.name());
        return object.name().isBlank() ? objectName(object.type()) : Component.literal(object.name());
    }

    public static Component orbitName(SpaceSimulation.OrbitBand orbit) {

        return Component.translatable("screen.oritech_space_age.orbit." + orbit.name().toLowerCase(Locale.ROOT));
    }

    private static double finalHeading(RocketFlightPathCalculator.CraftPath path) {

        // A stopped arrival keeps facing the direction it was travelling before it stopped.
        for (var sample : path.samples().reversed()) {
            if (sample.speedMetersPerSecond() > .001) return Math.atan2(sample.velocityY(), sample.velocityX());
        }
        return -Math.PI / 2;
    }

    public void updateFlightPath(SpaceSimulation.FlightPlannerSnapshot snapshot,
                                 RocketFlightPathCalculator.FlightPath flightPath,
                                 UUID selectedBranch) {

        mapObjects.setStationCraft(snapshot.stations());

        if (flightPath.equals(this.flightPath) && Objects.equals(selectedBranch, this.selectedBranch)
                && this.snapshot != null && snapshot.objects().equals(this.snapshot.objects())
                && snapshot.plan().equals(this.snapshot.plan())) return;

        this.snapshot = snapshot;
        mapObjects.setSnapshot(snapshot);
        this.flightPath = flightPath;
        mapPaths = new RocketMapPaths(snapshot.plan(), flightPath, mapObjects::surfacePosition);
        this.selectedBranch = selectedBranch;
        fitRouteButton.setActive(flightPath.paths().stream().anyMatch(path -> path.samples().size() > 1));

        pathsByBranch.clear();
        renderedPathsByBranch.clear();
        cachedView = null;
        cachedPathHover = null;

        actionsById.clear();
        snapshot.plan().branches().forEach(branch -> branch.actions()
                .forEach(action -> actionsById.put(action.id(), action)));
        flightPath.paths().forEach(path -> pathsByBranch.put(path.branchId(), path));

        updateRocketMarkers();
        updateSeparationMarkers();
    }

    private void updateRocketMarkers() {

        rocketMarkers.clear();
        var choice = rocket.modelChoice();
        var structures = choice == SpacecraftModel.AUTO ? RocketPayloads.planView(rocket).getStaticSegments().values() : List.<StaticRocketSegment>of();

        for (var path : flightPath.paths()) {
            if (path.samples().isEmpty()
                    || path.terminalState() == RocketFlightPathCalculator.TerminalState.EXPLODED
                    || path.terminalState() == RocketFlightPathCalculator.TerminalState.STATION_KEEPING_EXHAUSTED
                    || path.terminalState() == RocketFlightPathCalculator.TerminalState.DESTROYED) continue;

            var last = path.samples().getLast();
            var model = choice;
            if (choice == SpacecraftModel.AUTO) {
                // Count only the panels on this branch, including hardware from a deployed cube-sat.
                var branchStructures = structures.stream()
                        .filter(segment -> last.connectedSegments().contains(SpaceSimulation.SegmentRef.of(segment))).toList();
                model = choice.resolve(SolarPower.rating(branchStructures) > 0);
            }

            rocketMarkers.add(new BranchMarker(path.branchId(), last.timeSeconds(), last.x(), last.y(),
                    new SpacecraftIcon.Pose(model, finalHeading(path))));
        }
    }

    private void updateSeparationMarkers() {

        // Several boosters can detach at once; list them together instead of drawing overlapping crosses.
        separationMarkers.clear();
        for (var event : flightPath.boosterEvents()) {
            var marker = separationMarkers.stream().filter(existing -> existing.matches(event)).findFirst().orElse(null);
            if (marker == null) {
                marker = new SeparationMarker(event.branchId(), event.stage(), event.timeSeconds(),
                        event.x(), event.y(), new ArrayList<>(), new ArrayList<>());
                separationMarkers.add(marker);
            }

            marker.segments.add(event.segment());
            marker.childBranches.add(event.childBranchId());
        }
    }

    public void setSelectedTarget(NavigationSelection selection) {

        selectedTarget = selection;
    }

    public void focusTarget(NavigationSelection selection) {

        selectedTarget = selection;
        camera.focus(mapObjects.focusPoints(selection), viewportX(), viewportY(), viewportWidth(), viewportHeight());
    }

    public void copyViewFrom(RocketStarMapWidget previous) {

        if (previous == null || !previous.snapshot.simulationId().equals(snapshot.simulationId())) return;
        camera.copyFrom(previous.camera);
        legendExpanded = previous.legendExpanded;
        showBeams = previous.showBeams;
        beamsButton.setValue(showBeams);
    }

    private void fitSystem() {

        camera.fit(mapObjects.positions(),
                viewportX(), viewportY(), viewportWidth(), viewportHeight());
    }

    private void fitFlightPath() {

        var points = new ArrayList<StarMapCamera.Point>();
        for (var path : flightPath.paths()) {
            if (path.samples().isEmpty()) continue;
            for (int i = 0; i < path.samples().size(); i++) {
                var sample = path.samples().get(i);
                points.add(new StarMapCamera.Point(sample.x(), sample.y()));

                // Include where the craft is heading, as the path between two samples is curved.
                if (i + 1 < path.samples().size()) {
                    var duration = path.samples().get(i + 1).timeSeconds() - sample.timeSeconds();
                    points.add(new StarMapCamera.Point(sample.x() + sample.velocityX() * duration * .5,
                            sample.y() + sample.velocityY() * duration * .5));
                }
            }

            for (var moment : path.actionMoments()) {
                var action = actionsById.get(moment.actionId());
                if (action != null && action.type() == SpaceSimulation.ActionType.NAVIGATE_TO) {
                    points.add(new StarMapCamera.Point(moment.x(), moment.y()));
                }
            }
        }

        if (points.size() > 1) {
            var first = points.getFirst();
            var hasRoute = points.stream().anyMatch(point -> Math.hypot(
                    point.x() - first.x(), point.y() - first.y()) > 1);
            if (hasRoute) camera.focus(points,
                    viewportX(), viewportY(), viewportWidth(), viewportHeight());
        }
    }

    @Override
    protected void renderContent(GuiGraphicsExtractor graphics, int mouseX, int mouseY, float delta) {

        camera.advanceZoom();
        camera.advancePan();

        var viewportX = viewportX();
        var viewportY = viewportY();
        var viewportWidth = viewportWidth();
        var viewportHeight = viewportHeight();

        graphics.enableScissor(viewportX, viewportY, viewportX + viewportWidth, viewportY + viewportHeight);
        // Keep the animated portal backdrop; a dark veil preserves path and label contrast above it.
        var textures = Minecraft.getInstance().getTextureManager();
        AbstractTexture skyTexture = textures.getTexture(AbstractEndPortalRenderer.END_SKY_LOCATION);
        AbstractTexture portalTexture = textures.getTexture(AbstractEndPortalRenderer.END_PORTAL_LOCATION);
        var textureSetup = TextureSetup.doubleTexture(skyTexture.getTextureView(), skyTexture.getSampler(),
                portalTexture.getTextureView(), portalTexture.getSampler());
        graphics.fill(RenderPipelines.END_PORTAL, textureSetup,
                viewportX, viewportY, viewportX + viewportWidth, viewportY + viewportHeight);
        graphics.fill(viewportX, viewportY, viewportX + viewportWidth, viewportY + viewportHeight, 0x99030810);

        var viewport = new StarMapObjects.Viewport(viewportX, viewportY, viewportWidth, viewportHeight);
        // Towed asteroids follow the craft along its path.
        mapObjects.beginTugFrame();
        for (var marker : rocketMarkers) {
            var path = pathsByBranch.get(marker.branchId);
            if (path == null || path.samples().isEmpty()) continue;
            var motion = FlightMotion.sample(path.samples(), marker.timeSeconds);
            var position = mapPaths.renderedWorldPosition(marker.branchId, marker.timeSeconds, motion.x(), motion.y());
            mapObjects.moveTug(marker.branchId, motion.x(), motion.y(), position.x(), position.y(), motion.vx(), motion.vy(), camera);
        }

        mapObjects.renderSurfaceDiscs(graphics, camera, viewport);
        mapObjects.renderSunGlow(graphics, camera, viewport);

        hoveredObject = null;
        hoveredSelection = null;
        hoveredSeparation = null;
        hoveredPathPoint = null;

        // Hide icons which would overlap others.
        var icons = mapObjects.groupIcons(camera, viewport, selectedTarget);
        for (var marker : rocketMarkers) {
            var position = renderedPosition(marker.branchId, marker.timeSeconds, marker.worldX, marker.worldY);
            if (!StarMapLineSimplifier.intersects(position.x, position.y, position.x, position.y,
                    viewportX(), viewportY(), viewportWidth(), viewportHeight(), 8)) continue;
            icons.add(new Icon(marker.branchId, SpaceObjects.ObjectType.CRAFT, position.x, position.y,
                    marker.branchId.equals(selectedBranch) || selectedTarget != null && selectedTarget.objectId().equals(marker.branchId)));
        }

        var hiddenIcons = iconGroups.hidden(icons);
        var visibleIcons = mapObjects.visibleIcons(camera, viewport, hiddenIcons);

        prepareLines(viewport, visibleIcons);
        StarMapLineRenderer.submit(graphics, cachedLines, viewportX, viewportY, viewportWidth, viewportHeight);

        var tugLines = new ArrayList<StarMapLineRenderer.Line>();
        mapObjects.addTugReferenceLines(tugLines, camera, viewport, selectedTarget, visibleIcons);
        StarMapLineRenderer.submit(graphics, tugLines, viewportX, viewportY, viewportWidth, viewportHeight);

        findHoveredPath(mouseX, mouseY);
        hoveredObject = mapObjects.renderIcons(graphics, camera, viewport, selectedTarget, mouseX, mouseY, delta,
                isInsideViewport(mouseX, mouseY), visibleIcons);

        graphics.nextStratum();
        StarMapLineRenderer.submit(graphics, cachedFlightLines, viewportX, viewportY, viewportWidth, viewportHeight);
        StarMapBeamRenderer.submit(graphics, cachedBeamLinks, viewportX, viewportY, viewportWidth, viewportHeight);

        if (isInsideViewport(mouseX, mouseY))
            hoveredSelection = mapObjects.findHoveredOrbit(mouseX, mouseY, camera, viewport, hoveredObject);

        if (hoveredPathPoint != null && hoveredObject != null
                && hoveredObject.data().type() == SpaceObjects.ObjectType.SURVEY_REGION) {
            hoveredObject = null;
            hoveredSelection = null;
        }

        for (var marker : rocketMarkers)
            if (!hiddenIcons.contains(marker.branchId)) renderRocket(graphics, marker, mouseX, mouseY, delta);

        renderSeparations(graphics, mouseX, mouseY);
        graphics.disableScissor();

        StarMapOverlay.render(graphics, x, y, width, height, selectedTargetLabel(), legendExpanded, commandAltitude >= 0);

        fitSystemButton.render(graphics, mouseX, mouseY, delta);
        fitRouteButton.render(graphics, mouseX, mouseY, delta);
        if (legendExpanded) {
            StarMapOverlay.positionOptions(beamsButton, sunButton, x, y, width, height);
            beamsButton.render(graphics, mouseX, mouseY, delta);
            sunButton.render(graphics, mouseX, mouseY, delta);
        }

        hoveredMapControl = fitSystemButton.isMouseOver(mouseX, mouseY) ? fitSystemButton
                : fitRouteButton.isMouseOver(mouseX, mouseY) ? fitRouteButton
                  : legendExpanded && beamsButton.isMouseOver(mouseX, mouseY) ? beamsButton
                    : legendExpanded && sunButton.isMouseOver(mouseX, mouseY) ? sunButton : null;
    }

    private void prepareLines(StarMapObjects.Viewport viewport, Set<UUID> visibleIcons) {

        var view = new View(camera.revision(), x, y, width, height, selectedTarget, visibleIcons);
        if (view.equals(cachedView)) return;

        var lines = new ArrayList<StarMapLineRenderer.Line>();
        mapObjects.addReferenceLines(lines, camera, viewport, selectedTarget, visibleIcons);
        addCoverage(lines, viewport);
        cachedLines = StarMapLineSimplifier.simplify(lines, viewport.x(), viewport.y(), viewport.width(), viewport.height());

        lines.clear();
        addFlightPaths(lines);

        cachedBeamLinks = List.of();
        if (showBeams) addBeamLinks(lines, viewport);
        cachedFlightLines = StarMapLineSimplifier.simplify(lines, viewport.x(), viewport.y(), viewport.width(), viewport.height());

        cachedView = view;
        cachedPathHover = null;
    }

    private void addBeamLinks(List<StarMapLineRenderer.Line> lines, StarMapObjects.Viewport viewport) {

        var links = new ArrayList<StarMapBeamRenderer.Link>();
        var targets = snapshot.mapObjects().stream().collect(Collectors.toMap(target -> target.id(), target -> target, (first, second) -> first));

        for (var branch : snapshot.plan().branches()) {
            var action = branch.actions().stream().filter(a -> !a.isGenerated()).findFirst().orElse(null);
            if (action == null || action.type() != SpaceSimulation.ActionType.BEAM_POWER) continue;

            var path = pathsByBranch.get(branch.id());
            if (path == null || path.samples().isEmpty()) continue;
            var sample = path.samples().getFirst();

            var target = targets.get(action.targetId());
            if (target == null) continue;
            var from = camera.project(sample.x(), sample.y(), viewport.x(), viewport.y(), viewport.width(), viewport.height());
            var to = camera.project(target.x(), target.y(), viewport.x(), viewport.y(), viewport.width(), viewport.height());

            var selected = branch.id().equals(selectedBranch);
            if (!StarMapLineSimplifier.intersects(from.x(), from.y(), to.x(), to.y(),
                    viewport.x(), viewport.y(), viewport.width(), viewport.height(), 4)) continue;

            if (selected)
                lines.add(new StarMapLineRenderer.Line(from.x(), from.y(), to.x(), to.y(), 0x2467DEFF, 4, true));
            lines.add(new StarMapLineRenderer.Line(from.x(), from.y(), to.x(), to.y(), selected ? 0xDD67DEFF : 0x7267DEFF,
                    selected ? 1.6f : 1.0f, true));

            var link = StarMapBeamRenderer.project(from.x(), from.y(), to.x(), to.y(), branch.id(), selected,
                    viewport.x(), viewport.y(), viewport.width(), viewport.height());
            if (link != null) links.add(link);
        }
        cachedBeamLinks = List.copyOf(links);
    }

    public void setBranchSegmentNames(Map<UUID, Map<SpaceSimulation.SegmentRef, String>> names) {

        branchSegmentNames = Map.copyOf(names);
    }

    public void setCraftLabels(Map<UUID, Component> labels) {

        craftLabels = Map.copyOf(labels);
    }

    public Component flightSummary() {

        return StarMapOverlay.flightSummary(selectedBranchLabel(), pathsByBranch.get(selectedBranch));
    }

    public void setTugNames(Map<UUID, Component> craft) {

        if (!tugNames.keySet().equals(craft.keySet())) cachedView = null;
        tugNames = Map.copyOf(craft);
    }

    public void setFleetCraft(Map<UUID, SpacecraftIcon.Pose> craft) {

        fleetCraft = Map.copyOf(craft);
    }

    public void setFleetTimes(Map<UUID, Double> times) {

        rocketMarkers.clear();
        mapObjects.setFleetMarkers(times.keySet());

        times.forEach((id, time) -> {
            var path = pathsByBranch.get(id);
            var craft = fleetCraft.get(id);
            if (path == null || path.samples().isEmpty() || craft == null) return;
            var position = FlightMotion.sample(path.samples(), time);
            rocketMarkers.add(new BranchMarker(id, time, position.x(), position.y(), craft));
        });
    }

    public void setSunVisibilityListener(Runnable listener) {

        sunVisibilityListener = listener;
    }

    public void setHiddenBranches(Set<UUID> branches) {

        if (hiddenBranches.equals(branches)) return;
        hiddenBranches = Set.copyOf(branches);
        cachedView = null;
        cachedPathHover = null;
    }

    public void setCoverage(List<SpaceCommunications.Node> nodes) {

        if (!coverageNodes.equals(nodes)) {
            coverageNodes = List.copyOf(nodes);
            cachedView = null;
        }
    }

    public void setCommandCoverage(double altitude) {

        if (commandAltitude != altitude) {
            commandAltitude = altitude;
            cachedView = null;
        }
    }

    private void addCoverage(List<StarMapLineRenderer.Line> lines, StarMapObjects.Viewport viewport) {

        // Ground antennas are shown as a dashed ring.
        if (commandAltitude >= 0) {
            var radius = SpaceObjects.EARTH_RADIUS + commandAltitude;
            for (int part = 0; part < 128; part += 2)
                addEarthArc(lines, viewport, radius, part * Math.PI * 2 / 128, (part + 1) * Math.PI * 2 / 128, 0xFF5AD6EB, 1.4f);
        }

        // Relay slots in orbit are shown as arcs, and are green once a craft with an antenna is in place.
        for (var band : List.of(SpaceSimulation.OrbitBand.LOW, SpaceSimulation.OrbitBand.HIGH)) {
            var count = SpaceBalance.slots(band);
            var covered = coverageNodes.stream().filter(n -> n.orbit() == band && !n.ground() && n.slot() >= 0 && n.antennas() > 0)
                    .map(SpaceCommunications.Node::slot).collect(Collectors.toSet());

            for (int slot = 0; slot < count; slot++)
                for (int part = 0; part < 8; part++) {
                    var start = Math.PI + (slot - .45 + part * .9 / 8) * Math.PI * 2 / count;
                    var end = start + .9 / 8 * Math.PI * 2 / count;
                    addEarthArc(lines, viewport, SpaceObjects.EARTH_RADIUS + band.altitude(), start, end,
                            covered.contains(slot) ? 0xFF69CE95 : 0x88535B68, 1.8f);
                }
        }
    }

    private void addEarthArc(List<StarMapLineRenderer.Line> lines, StarMapObjects.Viewport viewport, double radius,
                             double start, double end, int color, float width) {

        var a = camera.project(SpaceObjects.EARTH_X + Math.cos(start) * radius, Math.sin(start) * radius,
                viewport.x(), viewport.y(), viewport.width(), viewport.height());
        var b = camera.project(SpaceObjects.EARTH_X + Math.cos(end) * radius, Math.sin(end) * radius,
                viewport.x(), viewport.y(), viewport.width(), viewport.height());
        lines.add(new StarMapLineRenderer.Line(a.x(), a.y(), b.x(), b.y(), color, width));
    }

    private void addFlightPaths(List<StarMapLineRenderer.Line> lines) {

        if (flightPath == null) return;
        renderedPathsByBranch.clear();
        for (var path : flightPath.paths()) {
            if (hiddenBranches.contains(path.branchId())) continue;

            var renderedSegments = renderedPathSegments(path);
            renderedPathsByBranch.put(path.branchId(), renderedSegments);

            var arrowActions = new HashSet<UUID>();
            for (var segment : renderedSegments) {
                var second = segment.secondSample;
                var color = switch (second.phase()) {
                    case ACCELERATE -> 0xFFFF8A20;
                    case REDIRECT -> 0xFF8FDB68;
                    case COAST -> 0xFF66B9D5;
                    case BRAKE -> 0xFFB68CFF;
                    case PARACHUTE -> 0xFF80E0CA;
                };
                if (!path.branchId().equals(selectedBranch)) color = color & 0x00FFFFFF | 0x66000000;

                lines.add(new StarMapLineRenderer.Line(segment.from.x, segment.from.y, segment.to.x, segment.to.y, color,
                        path.branchId().equals(selectedBranch) ? 1.3f : 0.8f, true));

                // One arrow per card, on its first piece which is long enough.
                var dx = segment.to.x - segment.from.x;
                var dy = segment.to.y - segment.from.y;
                var length = Math.hypot(dx, dy);
                if (length >= 12 && arrowActions.add(second.actionId())) {
                    var x = (segment.from.x + segment.to.x) * .5;
                    var y = (segment.from.y + segment.to.y) * .5;
                    var ux = dx / length;
                    var uy = dy / length;
                    lines.add(new StarMapLineRenderer.Line(x - ux * 4 - uy * 2.5, y - uy * 4 + ux * 2.5, x, y, color, 1, true));
                    lines.add(new StarMapLineRenderer.Line(x - ux * 4 + uy * 2.5, y - uy * 4 - ux * 2.5, x, y, color, 1, true));
                }
            }
        }

        // Navigation boundaries remain visible even when the following turn happens inside the target region.
        for (var path : flightPath.paths()) {
            if (hiddenBranches.contains(path.branchId())) continue;
            var color = path.branchId().equals(selectedBranch) ? 0xFFE2E8F0 : 0x88E2E8F0;
            for (var moment : path.actionMoments()) {
                var action = actionsById.get(moment.actionId());
                if (!moment.completed() || action == null || action.type() != SpaceSimulation.ActionType.NAVIGATE_TO)
                    continue;

                var point = renderedPosition(path.branchId(), moment.timeSeconds(), moment.x(), moment.y());
                if (!StarMapLineSimplifier.intersects(point.x, point.y, point.x, point.y,
                        viewportX(), viewportY(), viewportWidth(), viewportHeight(), 4)) continue;

                lines.add(new StarMapLineRenderer.Line(point.x, point.y - 3, point.x + 3, point.y, color, 1, true));
                lines.add(new StarMapLineRenderer.Line(point.x + 3, point.y, point.x, point.y + 3, color, 1, true));
                lines.add(new StarMapLineRenderer.Line(point.x, point.y + 3, point.x - 3, point.y, color, 1, true));
                lines.add(new StarMapLineRenderer.Line(point.x - 3, point.y, point.x, point.y - 3, color, 1, true));
            }
        }

        for (var path : flightPath.asteroidPaths()) {
            for (var segment : mapPaths.renderedAsteroidPathSegments(path)) {
                var from = project(segment.from().x(), segment.from().y());
                var to = project(segment.to().x(), segment.to().y());
                lines.add(new StarMapLineRenderer.Line(from.x, from.y, to.x, to.y, 0xFFD89A62, 1.1f, true));
            }
        }
    }

    private List<RenderedPathSegment> renderedPathSegments(RocketFlightPathCalculator.CraftPath path) {

        return mapPaths.renderedPathSegments(path, point -> {
            var projected = project(point.x(), point.y());
            return new RocketMapPaths.Point(projected.x, projected.y);
        }, viewportX(), viewportY(), viewportWidth(), viewportHeight()).stream().map(segment -> new RenderedPathSegment(
                new Point(segment.from().x(), segment.from().y()), new Point(segment.to().x(), segment.to().y()),
                segment.firstSample(), segment.secondSample(), segment.sampleProgressFrom(), segment.sampleProgressTo())).toList();
    }

    private void renderRocket(GuiGraphicsExtractor graphics, BranchMarker marker,
                              int mouseX, int mouseY, float delta) {

        var position = renderedPosition(marker.branchId, marker.timeSeconds, marker.worldX, marker.worldY);
        if (!StarMapLineSimplifier.intersects(position.x, position.y, position.x, position.y,
                viewportX(), viewportY(), viewportWidth(), viewportHeight(), 8)) return;
        SpacecraftIcon.draw(graphics, position.x, position.y, marker.craft, StarMapCamera.PLANE_TILT);

        var label = craftLabels.get(marker.branchId);
        if (label != null && camera.zoom() >= StarMapObjects.CRAFT_NAME_ZOOM) {
            var font = Minecraft.getInstance().font;
            var labelWidth = font.width(label);
            var labelX = (int) Math.clamp(position.x + 9, viewportX() + 3, Math.max(viewportX() + 3, viewportX() + viewportWidth() - labelWidth - 3));
            var labelY = (int) Math.max(viewportY() + 3, position.y - 15);
            graphics.fill(labelX - 2, labelY - 2, labelX + labelWidth + 2, labelY + 10, 0xCC080D18);
            graphics.text(font, label, labelX, labelY, 0xFF5AD6EB, true);
        }
    }

    private void renderSeparations(GuiGraphicsExtractor graphics, int mouseX, int mouseY) {

        for (var marker : separationMarkers) {
            var position = renderedPosition(marker.branchId, marker.timeSeconds, marker.worldX, marker.worldY);
            if (!StarMapLineSimplifier.intersects(position.x, position.y, position.x, position.y,
                    viewportX(), viewportY(), viewportWidth(), viewportHeight(), 8)) continue;

            var markerX = (int) Math.round(position.x);
            var markerY = (int) Math.round(position.y);
            var selected = marker.branchId.equals(selectedBranch) || marker.childBranches.contains(selectedBranch);
            var color = selected ? 0xFFFFD45C : 0xAAFFD45C;
            graphics.fill(markerX - 1, markerY - 5, markerX + 2, markerY + 6, color);
            graphics.fill(markerX - 5, markerY - 1, markerX + 6, markerY + 2, color);

            if (isInsideViewport(mouseX, mouseY) && Math.hypot(mouseX - position.x, mouseY - position.y) <= 7) {
                hoveredSeparation = marker;
            }
        }
    }

    private Point renderedPosition(UUID branchId, double timeSeconds, double worldX, double worldY) {

        var position = mapPaths.renderedWorldPosition(branchId, timeSeconds, worldX, worldY);
        return project(position.x(), position.y());
    }

    private void findHoveredPath(double mouseX, double mouseY) {

        if (flightPath == null || !isInsideViewport(mouseX, mouseY)) return;
        if (cachedPathHover != null && cachedPathHover.x == mouseX && cachedPathHover.y == mouseY) {
            hoveredPathPoint = cachedPathHover.point;
            return;
        }

        double closestDistance = 6;
        for (var path : flightPath.paths()) {
            var renderedSegments = renderedPathsByBranch.get(path.branchId());
            if (hiddenBranches.contains(path.branchId())) continue;
            if (renderedSegments == null) renderedSegments = renderedPathSegments(path);
            for (var segment : renderedSegments) {
                var from = segment.from;
                var to = segment.to;
                if (mouseX < Math.min(from.x, to.x) - closestDistance || mouseX > Math.max(from.x, to.x) + closestDistance
                        || mouseY < Math.min(from.y, to.y) - closestDistance || mouseY > Math.max(from.y, to.y) + closestDistance)
                    continue;

                var lineX = to.x - from.x;
                var lineY = to.y - from.y;
                var lengthSquared = lineX * lineX + lineY * lineY;
                var progress = lengthSquared <= 0 ? 0 : Math.clamp(
                        ((mouseX - from.x) * lineX + (mouseY - from.y) * lineY) / lengthSquared, 0, 1);
                var nearestX = from.x + lineX * progress;
                var nearestY = from.y + lineY * progress;
                var distance = Math.hypot(mouseX - nearestX, mouseY - nearestY);

                if (distance < closestDistance) {
                    closestDistance = distance;
                    // Samples describe the interval ending at that sample, matching the path's colour.
                    var sampleProgress = segment.sampleProgressFrom
                            + (segment.sampleProgressTo - segment.sampleProgressFrom) * progress;
                    hoveredPathPoint = new StarMapTooltip.PathPoint(path.branchId(), segment.secondSample,
                            interpolatePathSpeed(segment.firstSample, segment.secondSample, sampleProgress));
                }
            }
        }

        cachedPathHover = new PathHover(mouseX, mouseY, hoveredPathPoint);
    }

    private Component selectedTargetLabel() {

        if (selectedTarget == null) return null;
        var object = mapObjects.byId(selectedTarget.objectId);
        if (object != null && (object.data().type() == SpaceObjects.ObjectType.SURVEY_REGION
                || object.data().type() == SpaceObjects.ObjectType.WAYPOINT))
            return objectName(object.data());

        return object == null ? null : Component.translatable("screen.oritech_space_age.selected_target",
                objectName(object.data()), orbitName(selectedTarget.orbit));
    }

    private Component selectedBranchLabel() {

        var branches = snapshot.plan().branches();
        for (int index = 0; index < branches.size(); index++) {
            var branch = branches.get(index);
            if (!branch.id().equals(selectedBranch)) continue;
            return branch.isRoot() ? Component.translatable("screen.oritech_space_age.branch.root")
                    : Component.translatable("screen.oritech_space_age.branch.number", index + 1);
        }
        return Component.literal("–");
    }

    @Override
    public boolean handleMouseScroll(double mouseX, double mouseY, double scrollDelta) {

        if (!isInsideViewport(mouseX, mouseY)) return false;
        camera.zoomAt(mouseX, mouseY, scrollDelta, viewportX(), viewportY(), viewportWidth(), viewportHeight());
        return true;
    }

    @Override
    public boolean handleClick(double mouseX, double mouseY, int button) {

        if (legendExpanded) {
            StarMapOverlay.positionOptions(beamsButton, sunButton, x, y, width, height);
            if (beamsButton.isMouseOver(mouseX, mouseY) && beamsButton.handleClick(mouseX, mouseY, button)) return true;
            if (sunButton.isMouseOver(mouseX, mouseY) && sunButton.handleClick(mouseX, mouseY, button)) return true;
        }

        if (fitSystemButton.isMouseOver(mouseX, mouseY)
                && fitSystemButton.handleClick(mouseX, mouseY, button)) return true;
        if (fitRouteButton.isMouseOver(mouseX, mouseY)
                && fitRouteButton.handleClick(mouseX, mouseY, button)) return true;

        if (button == 0 && StarMapOverlay.isOverLegend(mouseX, mouseY, x, y, width, height, legendExpanded)) {
            legendExpanded = !legendExpanded;
            return true;
        }

        if (!isInsideViewport(mouseX, mouseY)) return false;

        if (button == 1 && hoveredSelection != null) {
            contextMenuListener.accept(new NavigationContextRequest(hoveredSelection, (int) mouseX, (int) mouseY));
            return true;
        }

        if (button == 1) {
            var point = camera.unproject(mouseX, mouseY, viewportX(), viewportY(), viewportWidth(), viewportHeight());
            var selection = new NavigationSelection(UUID.randomUUID(), SpaceSimulation.OrbitBand.SURFACE,
                    new NavigationWaypoint(point.x(), point.y()));
            contextMenuListener.accept(new NavigationContextRequest(selection, (int) mouseX, (int) mouseY));
            return true;
        }

        if (button != 0) return false;

        dragging = true;
        movedWhileDragging = false;
        camera.beginDrag();
        return true;
    }

    public boolean handleDoubleClick(double mouseX, double mouseY, int button) {

        if (button != 0 || !isInsideViewport(mouseX, mouseY)) return false;
        var focus = hoveredSelection;
        if (hoveredObject != null && (focus == null || focus.orbit() == SpaceSimulation.OrbitBand.SURFACE)) {
            focus = mapObjects.outermostOrbit(hoveredObject);
        }

        if (focus == null) return false;

        dragging = false;
        selectedTarget = focus;
        selectionListener.accept(focus);
        camera.focus(mapObjects.focusPoints(focus),
                viewportX(), viewportY(), viewportWidth(), viewportHeight());
        return true;
    }

    @Override
    public boolean handleDrag(double mouseX, double mouseY, double deltaX, double deltaY, int button) {

        if (!dragging || button != 0) return false;
        camera.dragBy(deltaX, deltaY);
        movedWhileDragging |= Math.abs(deltaX) + Math.abs(deltaY) > 0.5;
        return true;
    }

    @Override
    public boolean handleMouseRelease(double mouseX, double mouseY, int button) {

        if (beamsButton.handleMouseRelease(mouseX, mouseY, button) || fitSystemButton.handleMouseRelease(mouseX, mouseY, button)
                || fitRouteButton.handleMouseRelease(mouseX, mouseY, button)) return true;
        if (!dragging || button != 0) return false;

        dragging = false;
        camera.endDrag();

        if (!movedWhileDragging && hoveredSelection != null) {
            selectedTarget = hoveredSelection;
            selectionListener.accept(selectedTarget);
        }
        return true;
    }

    @Override
    public boolean hasTooltip() {

        if (hoveredMapControl != null) return tooltipsEnabled && hoveredMapControl.hasTooltip();
        return tooltipsEnabled && (hoveredSeparation != null
                || hoveredObject != null || hoveredSelection != null
                || hoveredPathPoint != null);
    }

    @Override
    public List<Component> getTooltip() {

        if (!tooltipsEnabled) return List.of();

        if (hoveredMapControl != null)
            return hoveredMapControl.hasTooltip() ? hoveredMapControl.getTooltip() : List.of();

        StarMapObjects.Entry object = hoveredSelection == null ? hoveredObject : mapObjects.byId(hoveredSelection.objectId);
        var separation = hoveredSeparation == null ? null
                : new StarMapTooltip.Separation(hoveredSeparation.stage, hoveredSeparation.timeSeconds, hoveredSeparation.segments);

        return StarMapTooltip.build(separation, object == null ? null : mapObjects.displayedData(object), hoveredSelection,
                hoveredPathPoint,
                snapshot.plan(), defaultSegmentNames, branchSegmentNames, id -> {
                    var found = mapObjects.byId(id);
                    return found == null ? null : found.data();
                }, tugNames);
    }

    private boolean isInsideViewport(double mouseX, double mouseY) {

        var insideMap = mouseX >= viewportX() && mouseX < viewportX() + viewportWidth()
                && mouseY >= viewportY() && mouseY < viewportY() + viewportHeight();
        return insideMap && !StarMapOverlay.isOverLegend(mouseX, mouseY, x, y, width, height, legendExpanded);
    }

    private Point project(double worldX, double worldY) {

        var point = camera.project(worldX, worldY, viewportX(), viewportY(), viewportWidth(), viewportHeight());
        return new Point(point.x(), point.y());
    }

    private int viewportX() {

        return x;
    }

    private int viewportY() {

        return y + 20;
    }

    private int viewportWidth() {

        return width;
    }

    private int viewportHeight() {

        return height - 20;
    }

    public void setTooltipsEnabled(boolean enabled) {

        tooltipsEnabled = enabled;
    }

    /**
     * @param objectId Selected celestial object.
     * @param orbit    Selected surface or orbit band.
     */
    public record NavigationSelection(UUID objectId, SpaceSimulation.OrbitBand orbit, NavigationWaypoint waypoint) {

        public NavigationSelection(UUID objectId, SpaceSimulation.OrbitBand orbit) {

            this(objectId, orbit, null);
        }

    }

    /**
     * @param selection Target for the context menu.
     * @param mouseX    Pointer X in screen pixels.
     * @param mouseY    Pointer Y in screen pixels.
     */
    public record NavigationContextRequest(NavigationSelection selection, int mouseX, int mouseY) {

    }

    /**
     * Camera revision, panel bounds, selected ring and visible icons determine projected line geometry.
     */
    private record View(long cameraRevision, int x, int y, int width, int height, NavigationSelection target,
                        Set<UUID> visibleIcons) {

    }

    /**
     * Pointer position and its last path hit; a null point means nothing was close enough.
     */
    private record PathHover(double x, double y, StarMapTooltip.PathPoint point) {

    }

    /**
     * @param branchId    Branch owning this result.
     * @param timeSeconds Seconds since the root branch started.
     * @param worldX      Unmodified simulation X used as a fallback.
     * @param worldY      Unmodified simulation Y used as a fallback.
     * @param widget      Icon drawn at this position.
     */
    private record BranchMarker(UUID branchId, double timeSeconds,
                                double worldX, double worldY, SpacecraftIcon.Pose craft) {

    }

    /**
     * @param branchId      Branch owning this result.
     * @param stage         One-based engine stage.
     * @param timeSeconds   Seconds since the root branch started.
     * @param worldX        Unmodified simulation X used as a fallback.
     * @param worldY        Unmodified simulation Y used as a fallback.
     * @param segments      Boosters grouped at this marker.
     * @param childBranches Branches released together at this marker.
     */
    private record SeparationMarker(UUID branchId, int stage, double timeSeconds,
                                    double worldX, double worldY,
                                    List<SpaceSimulation.SegmentRef> segments, List<UUID> childBranches) {

        private boolean matches(RocketFlightPathCalculator.BoosterEvent event) {

            return branchId.equals(event.branchId()) && stage == event.stage()
                    && Math.abs(timeSeconds - event.timeSeconds()) < 0.01
                    && Math.hypot(worldX - event.x(), worldY - event.y()) < 1;
        }
    }

    /**
     * Projected geometry keeps the original samples and interpolation range for hover details.
     *
     * @param from               Start of this line piece.
     * @param to                 End of this line piece.
     * @param firstSample        Simulation state before this piece.
     * @param secondSample       State after this piece, including phase and firing engines.
     * @param sampleProgressFrom Fraction of the original sample interval where this piece starts.
     * @param sampleProgressTo   Fraction of the original sample interval where this piece ends.
     */
    private record RenderedPathSegment(Point from, Point to,
                                       RocketFlightPathCalculator.PathSample firstSample,
                                       RocketFlightPathCalculator.PathSample secondSample,
                                       double sampleProgressFrom, double sampleProgressTo) {

    }

    /**
     * @param x X coordinate; projection converts between world and screen space.
     * @param y Y coordinate; projection converts between world and screen space.
     */
    private record Point(double x, double y) {

    }

}
