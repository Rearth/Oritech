package rearth.oritech.spaceage.client.planner;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.input.KeyEvent;
import net.minecraft.client.input.MouseButtonEvent;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.level.block.state.BlockState;
import net.neoforged.neoforge.client.network.ClientPacketDistributor;
import rearth.oritech.api.screen.Insets;
import rearth.oritech.api.screen.OritechSurface;
import rearth.oritech.api.screen.UIComponent;
import rearth.oritech.api.screen.widgets.BoxWidget;
import rearth.oritech.api.screen.widgets.ButtonWidget;
import rearth.oritech.api.screen.widgets.LabelWidget;
import rearth.oritech.api.screen.widgets.OverlayWidget;
import rearth.oritech.api.screen.widgets.ScrollWidget;
import rearth.oritech.api.screen.widgets.SurfaceWidget;
import rearth.oritech.spaceage.block.assembler.RocketAssemblerMenu;
import rearth.oritech.spaceage.block.launch_ramp.LaunchRampBlockEntity.Outcome;
import rearth.oritech.spaceage.block.launch_ramp.LaunchRampMenu;
import rearth.oritech.spaceage.block.mission_control.MissionControlMenu;
import rearth.oritech.spaceage.client.SpaceAgeButtons;
import rearth.oritech.spaceage.client.SpaceAgeClientRecipes;
import rearth.oritech.spaceage.client.assembler.RocketAssemblerClientController;
import rearth.oritech.spaceage.client.assembler.RocketAssemblerScreen;
import rearth.oritech.spaceage.client.launch_ramp.LaunchRampPreviewSpeed;
import rearth.oritech.spaceage.client.launch_ramp.LaunchRampScreen;
import rearth.oritech.spaceage.client.mission_control.CraftStatusScreen;
import rearth.oritech.spaceage.client.mission_control.FleetViewPreferences;
import rearth.oritech.spaceage.client.mission_control.MissionControlScreen;
import rearth.oritech.spaceage.client.starmap.RocketStarMapWidget;
import rearth.oritech.spaceage.client.starmap.SpacecraftIcon;
import rearth.oritech.spaceage.init.SpaceAgeBlocks;
import rearth.oritech.spaceage.init.SpaceAgeSounds;
import rearth.oritech.spaceage.network.MissionNetworking;
import rearth.oritech.spaceage.network.RocketNetworking;
import rearth.oritech.spaceage.simulation.AsteroidTarget;
import rearth.oritech.spaceage.simulation.SpaceBalance;
import rearth.oritech.spaceage.simulation.SpaceObjects;
import rearth.oritech.spaceage.simulation.SpaceSimulation;
import rearth.oritech.spaceage.simulation.flight.LaunchSpeedRules;
import rearth.oritech.spaceage.simulation.flight.NavigationComputerRules;
import rearth.oritech.spaceage.simulation.flight.RocketFlightPathCalculator;
import rearth.oritech.spaceage.simulation.flight.RocketFlightPlanRules;
import rearth.oritech.spaceage.simulation.mission.MissionForecast;
import rearth.oritech.spaceage.simulation.mission.MissionState;
import rearth.oritech.spaceage.simulation.rocket.ActiveRocketData;
import rearth.oritech.spaceage.simulation.rocket.CubeSatData;
import rearth.oritech.spaceage.simulation.rocket.RocketPayloads;
import rearth.oritech.util.TooltipHelper;

import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;

/**
 * Edits mission intent while the analytical calculator supplies paths and automatic booster events.
 */
public class RocketFlightPlannerScreen extends FlightPlannerEditors {

    // Keep a small border around the resizable screen panel.
    private static final int WINDOW_PADDING = 6;
    private static final int PANEL_INSET = 6;
    private static final int PANEL_GAP = 4;
    private static final int HEADER_BUTTON_HEIGHT = 20;
    private static final int SPEED_BUTTON_WIDTH = 62;
    private static final int SPEED_POPUP_WIDTH = 224;
    private static final int SPEED_POPUP_HEIGHT = 128;

    // Biomes known to the server, listed by the Earth scan target menu.
    private static List<Identifier> earthBiomes = List.of();

    // Inventory passed back when switching to the assembler screen.
    private final Inventory screenInventory;
    // Title retained when switching to the assembler screen.
    private final Component screenTitle;

    // Refreshed in place while the mission is running.
    private final List<LabelWidget> currentActionLabels = new ArrayList<>();
    private final Map<UIComponent, List<Component>> powerTooltipCards = new HashMap<>();

    // Last assembler preview displayed; a new revision replaces the rocket model.
    private int previewRevision = -1;
    // Last server planner snapshot displayed.
    private int flightPlannerRevision = -1;
    // Revision which initialized the local draft, so rebuilding does not overwrite edits.
    private int draftSourceRevision = -1;

    // Mission currently being edited; the map and cards share it and the assembler menu keeps a copy.
    private SpaceSimulation.FlightPlan draftPlan = SpaceSimulation.FlightPlan.empty();
    // Current preview used by the map, cards and editor availability checks.
    private RocketFlightPathCalculator.FlightPath calculatedFlight =
            new RocketFlightPathCalculator.FlightPath(List.of(), List.of(), 0);
    private List<RocketFlightPlanRules.Issue> validationIssues = List.of();

    // State the current preview was calculated from.
    private SpaceSimulation.FlightPlan calculatedPlan;
    private int calculatedPreviewRevision = -1;
    private int calculatedSnapshotRevision = -1;
    private MissionState.Position calculatedPosition;

    // Map widget whose view is retained across component rebuilds.
    private RocketStarMapWidget flightPlanMap;
    // Assembly used to validate and calculate the current draft.
    private ActiveRocketData flightPlanRocket;

    // Branch-card area; popup positioning uses its content coordinates.
    private ScrollWidget flightPlanActionScroll;
    // Saved horizontal card scroll when components are rebuilt.
    private float flightPlanActionScrollX;
    // Saved vertical card scroll when components are rebuilt.
    private float flightPlanActionScrollY;

    // Branch selected for new cards and highlighted on the map.
    private UUID activeBranchId;
    // Map target used as the default for new navigation cards.
    private RocketStarMapWidget.NavigationSelection selectedTarget =
            new RocketStarMapWidget.NavigationSelection(SpaceObjects.EARTH_ID, SpaceSimulation.OrbitBand.LOW);

    // Current screen panel width in GUI pixels.
    private int panelWidth;
    // Current screen panel height in GUI pixels.
    private int panelHeight;
    // Top of the branch-card area below the map.
    private int editorY;
    // Height available to scroll through branch cards.
    private int editorHeight;

    // Widgets updated without rebuilding the screen.
    private ButtonWidget sendMissionButton;
    private LabelWidget missionStateLabel;
    private LabelWidget capacityLabel;
    private LabelWidget flightSummaryLabel;

    private int fleetTicks;

    // expected launch speed popup
    private int speedWindowRevision = -1;
    private boolean editingRampSpeed;
    private EditBox speedField;

    // A changed mission waits until no popup is open.
    private boolean pendingMissionRefresh;

    public RocketFlightPlannerScreen(RocketAssemblerMenu menu, Inventory inventory, Component title) {

        super(menu, inventory, title);
        screenInventory = inventory;
        screenTitle = title;
    }

    public static void receiveEarthBiomes(List<Identifier> biomes) {

        earthBiomes = List.copyOf(biomes);
    }

    static List<Identifier> earthBiomes() {

        return earthBiomes;
    }

    private static ArrayList<SpaceSimulation.FlightPlanAction> withoutGenerated(
            List<SpaceSimulation.FlightPlanAction> actions) {

        var result = new ArrayList<SpaceSimulation.FlightPlanAction>();
        actions.stream().filter(action -> !action.isGenerated()).forEach(result::add);
        return result;
    }

    private static boolean canConnectAfter(SpaceSimulation.FlightPlanAction action) {

        return switch (action.velocityMode()) {
            case ZERO -> true;
            case CUSTOM -> action.targetVelocity() <= SpaceBalance.MAX_ASTEROID_CONNECTION_SPEED;
            case MAXIMUM -> false;
        };
    }

    private static Component speedSummary(LaunchRampMenu ramp) {

        var previewSpeed = ramp.previewSpeed();
        if (previewSpeed > LaunchSpeedRules.sampleLimit())
            return Component.translatable("screen.oritech_space_age.launch_ramp.chip.custom_preview",
                    LaunchRampPreviewSpeed.number(previewSpeed), LaunchRampPreviewSpeed.metersPerSecond(previewSpeed));

        var advice = LaunchRampPreviewSpeed.speedAdvice(ramp);
        if (advice != null) return advice;

        return LaunchRampPreviewSpeed.windowSummary(ramp).append(Component.translatable("screen.oritech_space_age.launch_ramp.chip.preview",
                LaunchRampPreviewSpeed.metersPerSecond(previewSpeed)));
    }

    static String cubeName(CubeSatData cube) {

        return cube.name().isBlank() ? Component.translatable("block.oritech_space_age.cube_sat").getString() : cube.name();
    }

    private static Component speedText(String key) {

        return Component.translatable("screen.oritech_space_age.launch_ramp." + key);
    }

    boolean isReadOnly() {

        return menu instanceof MissionControlMenu control && !control.connected;
    }

    Component currentActionLabel() {

        return currentActionLabel(0);
    }

    private Component currentActionLabel(long extraTicks) {

        if (!(menu instanceof MissionControlMenu control)
                || control.selectedTelemetry == null)
            return Component.translatable("screen.oritech_space_age.mission.now");

        if (control.selectedTelemetry.status().equals(MissionState.STATUS_TRANSFER_BLOCKED)
                || control.selectedTelemetry.status().equals(MissionState.STATUS_NO_FEASIBLE_TRANSFER))
            return Component.translatable("screen.oritech_space_age.mission.blocked");

        var progress = MissionControlScreen.progressPercent(control.selectedTelemetry, branchPath(draftPlan.root().id()), extraTicks);
        return progress < 0 ? Component.translatable("screen.oritech_space_age.mission.now")
                : Component.translatable("screen.oritech_space_age.mission.percent", progress);
    }

    List<SpaceSimulation.FlightPlanAction> completedActions() {

        return menu instanceof MissionControlMenu control ? control.completed : List.of();
    }

    boolean isCurrentAction(UUID id) {

        return menu instanceof MissionControlMenu control && id.equals(control.currentAction);
    }

    void refreshCurrentMission(SpaceSimulation.FlightPlannerSnapshot snapshot, boolean commandsAvailable) {

        if (!commandsAvailable) closeEditorState();
        menu.setFlightPlannerSnapshot(snapshot);
    }

    public void receiveLiveMission(SpaceSimulation.FlightPlannerSnapshot snapshot, ActiveRocketData rocket,
                                   boolean structureChanged) {

        menu.updatePreviewData(rocket);
        menu.updateFlightPlannerSnapshotData(snapshot);
        flightPlanRocket = rocket;

        // The cards changed. Rebuilding them now could close an open popup, so the next free tick does it.
        if (structureChanged || pendingMissionRefresh) {
            pendingMissionRefresh = true;
            updateMissionStateLabel();
            return;
        }

        refreshLivePresentation();
    }

    private void refreshLivePresentation() {

        if (flightPlanRocket == null || flightPlanMap == null) return;

        calculatedFlight = calculateDraft(currentDraftSnapshot());
        updateValidation();

        flightPlanMap.updateFlightPath(currentDraftSnapshot(), calculatedFlight, activeBranchId);
        if (menu instanceof MissionControlMenu) {
            updateLiveMarker(livePathTime());
            flightPlanMap.setCraftLabels(Map.of(draftPlan.root().id(),
                    Component.translatable("screen.oritech_space_age.mission.current_position")));
        }

        updateMissionStateLabel();
        var progress = currentActionLabel();
        currentActionLabels.forEach(label -> label.setText(progress));
        updateSendButton();
    }

    private void advanceLivePresentation() {

        if (!(menu instanceof MissionControlMenu control)
                || control.selectedTelemetry == null || flightPlanMap == null
                || Minecraft.getInstance().level == null) return;

        var elapsedTicks = Math.max(0,
                Minecraft.getInstance().level.getGameTime() - control.receivedWorldTick) * control.debugSpeed;

        var path = branchPath(draftPlan.root().id());
        // Cached navigation starts at the action's beginning, not the latest telemetry update.
        if (path != null) updateLiveMarker(Math.min(livePathTime() + elapsedTicks / 20.0, path.durationSeconds()));

        var progress = currentActionLabel(elapsedTicks);
        currentActionLabels.forEach(label -> label.setText(progress));
    }

    private RocketFlightPathCalculator.CraftPath branchPath(UUID branchId) {

        return calculatedFlight.paths().stream().filter(item -> item.branchId().equals(branchId)).findFirst().orElse(null);
    }

    private void ensureActiveBranch() {

        if (activeBranchId == null || draftPlan.branches().stream().noneMatch(branch -> branch.id().equals(activeBranchId)))
            activeBranchId = draftPlan.root().id();
    }

    private Component missionStateText(MissionControlMenu control) {

        var description = MissionState.isRecovered(control.missionStatus)
                ? Component.translatable("screen.oritech_space_age.mission.recovered_summary")
                : Component.translatable("screen.oritech_space_age.mission.state_location",
                MissionState.statusComponent(control.missionStatus),
                MissionControlScreen.location(control.selectedTelemetry, currentDraftSnapshot().objects()));

        return Component.translatable(isReadOnly() ? "screen.oritech_space_age.mission.read_only_state"
                : "screen.oritech_space_age.mission.connected_state", description);
    }

    private void updateMissionStateLabel() {

        if (missionStateLabel == null
                || !(menu instanceof MissionControlMenu control)
                || control.selectedTelemetry == null) return;

        var state = missionStateText(control);
        var visibleState = fitLabel(state, missionStateLabel.getWidth());
        missionStateLabel.setText(visibleState);

        updatePowerTooltips();
        missionStateLabel.withColor(isReadOnly() ? 0xFF65532C : 0xFF285522);
        missionStateLabel.setTooltip(List.of(Component.translatable(isReadOnly()
                ? "screen.oritech_space_age.mission.read_only_state_tooltip"
                : "screen.oritech_space_age.mission.connected_state_tooltip")));
        if (visibleState != state) missionStateLabel.addTooltipLine(state);

        MissionControlScreen.serviceDetails(control.selectedTelemetry, control.debugSpeed).forEach(missionStateLabel::addTooltipLine);
    }

    private Component fitLabel(Component text, int maxWidth) {

        return font.width(text) <= maxWidth ? text
                : Component.literal(font.plainSubstrByWidth(text.getString(), Math.max(0, maxWidth - font.width("…"))) + "…");
    }

    void registerPowerTooltip(UIComponent card) {

        powerTooltipCards.put(card, card.getTooltip() == null ? List.of() : List.copyOf(card.getTooltip()));
        updatePowerTooltips();
    }

    private void updatePowerTooltips() {

        var power = craftPowerTooltip();
        powerTooltipCards.forEach((card, original) -> {
            var details = new ArrayList<>(original);
            details.addAll(power);
            card.setTooltip(details);
        });
    }

    private List<Component> craftPowerTooltip() {

        var result = new ArrayList<Component>();
        result.add(Component.translatable("screen.oritech_space_age.power.craft_tooltip"));

        if (menu instanceof MissionControlMenu control && control.selectedTelemetry != null) {
            result.add(MissionControlScreen.compactPower(control.selectedTelemetry, control.debugSpeed));
            result.addAll(MissionControlScreen.serviceDetails(control.selectedTelemetry, control.debugSpeed));
        } else if (flightPlanRocket != null) {
            var stored = flightPlanRocket.getDynamicSegments().values().stream().mapToDouble(segment -> segment.rf()).sum();
            var capacity = flightPlanRocket.getDynamicSegments().values().stream().mapToDouble(segment -> segment.rfCapacity).sum();
            result.add(Component.translatable("screen.oritech_space_age.aperture.stored",
                    TooltipHelper.getEnergyText((long) stored), TooltipHelper.getEnergyText((long) capacity)));
            result.add(Component.translatable("screen.oritech_space_age.power.solar_rating",
                    TooltipHelper.getEnergyText((long) flightPlanRocket.powerHardware().solar())));
        }

        return result;
    }

    void registerCurrentActionLabel(LabelWidget label) {

        currentActionLabels.add(label);
    }

    List<RocketFlightPlanRules.Issue> computerIssues() {

        return validationIssues;
    }

    Component capacityText() {

        return Component.translatable("screen.oritech_space_age.computer.capacity", editableActionCount(),
                NavigationComputerRules.capacity(flightPlanRocket));
    }

    private void updateCapacityLabel() {

        if (capacityLabel == null || flightPlanRocket == null) return;

        var computers = NavigationComputerRules.computers(flightPlanRocket,
                NavigationComputerRules.allSegments(flightPlanRocket));
        var text = capacityText();

        // Stay aligned to the right while the width changes.
        var right = capacityLabel.getX() + capacityLabel.getWidth();
        var textWidth = font.width(text);
        capacityLabel.setText(text);
        capacityLabel.setPosition(right - textWidth, capacityLabel.getY());
        capacityLabel.setWidth(textWidth);
        capacityLabel.withColor(computerIssues().isEmpty() ? LabelWidget.DARK_TEXT : 0xFFB53525);

        var tooltip = new ArrayList<Component>();
        tooltip.add(Component.translatable("screen.oritech_space_age.computer.capacity_help", editableActionCount(),
                NavigationComputerRules.capacity(flightPlanRocket), computers));
        tooltip.add(Component.translatable("screen.oritech_space_age.computer.automation_help"));
        computerIssues().stream().map(RocketFlightPlanRules.Issue::description).forEach(tooltip::add);

        capacityLabel.setTooltip(tooltip);
    }

    boolean canAddStep(UUID branchId) {

        var branch = findBranch(branchId);
        return branch != null && !FlightPlannerLabels.endsCraft(branch, calculatedFlight)
                && flightPlanRocket != null && editableActionCount() < NavigationComputerRules.capacity(flightPlanRocket);
    }

    private boolean hasMissionChanges() {

        return menu instanceof MissionControlMenu control && control.hasMissionChanges(draftPlan);
    }

    private void updateSendButton() {

        if (sendMissionButton == null || !(menu instanceof MissionControlMenu control))
            return;

        var issues = computerIssues();
        sendMissionButton.setActive(control.connected && hasMissionChanges() && issues.isEmpty());

        if (!issues.isEmpty()) {
            sendMissionButton.withTooltip(List.copyOf(issues.getFirst().lines()));
            return;
        }

        sendMissionButton.withTooltip(Component.translatable(!control.connected ? "screen.oritech_space_age.mission.send_unavailable"
                : hasMissionChanges() ? "screen.oritech_space_age.mission.send_tooltip" : "screen.oritech_space_age.mission.no_changes"));
    }

    @Override
    protected void changeLaunchCategory(String category) {

        draftPlan = draftPlan.withCategory(category);
        menu.setDraftFlightPlan(draftPlan);
    }

    @Override
    protected SpaceSimulation.FlightPlan draftPlan() {

        return draftPlan;
    }

    @Override
    protected RocketFlightPathCalculator.FlightPath calculatedFlight() {

        return calculatedFlight;
    }

    @Override
    protected ActiveRocketData flightPlanRocket() {

        return flightPlanRocket;
    }

    @Override
    protected ScrollWidget flightPlanActionScroll() {

        return flightPlanActionScroll;
    }

    @Override
    protected UUID activeBranchId() {

        return activeBranchId;
    }

    @Override
    protected RocketStarMapWidget.NavigationSelection selectedTarget() {

        return selectedTarget;
    }

    @Override
    protected void setSelectedTarget(RocketStarMapWidget.NavigationSelection target) {

        selectedTarget = target;
    }

    @Override
    protected int panelWidth() {

        return panelWidth;
    }

    @Override
    protected int panelHeight() {

        return panelHeight;
    }

    @Override
    public boolean mouseClicked(MouseButtonEvent event, boolean doubleClick) {

        if (speedField != null && speedField.isMouseOver(event.x(), event.y()))
            return speedField.mouseClicked(event, doubleClick);

        if (doubleClick && !hasOpenPopup() && flightPlanMap != null
                && flightPlanMap.handleDoubleClick(event.x() - leftPos, event.y() - topPos, event.button())) {
            return true;
        }
        return super.mouseClicked(event, doubleClick);
    }

    @Override
    protected boolean hasOpenPopup() {

        return editingRampSpeed || super.hasOpenPopup();
    }

    @Override
    public boolean keyPressed(KeyEvent event) {

        if (speedField == null) return super.keyPressed(event);
        if (event.isEscape()) closeSpeedPopup();
        else if (event.isConfirmation()) applyPreviewSpeed((LaunchRampMenu) menu);
        else speedField.keyPressed(event);
        return true;
    }

    @Override
    protected void renderOverlays(GuiGraphicsExtractor graphics, int mouseX, int mouseY, float partialTick) {

        super.renderOverlays(graphics, mouseX, mouseY, partialTick);
        if (speedField != null) {
            graphics.nextStratum();
            speedField.extractRenderState(graphics, mouseX, mouseY, partialTick);
        }
    }

    @Override
    protected void buildComponents() {

        // Keep what was typed into the speed popup.
        var speedInput = speedField == null ? null : speedField.getValue();
        if (speedField != null && getFocused() == speedField) setFocused(null);
        speedField = null;

        missionStateLabel = null;
        powerTooltipCards.clear();
        capacityLabel = null;
        flightSummaryLabel = null;

        panelWidth = width - WINDOW_PADDING * 2;
        panelHeight = height - WINDOW_PADDING * 2;
        setPanelSize(panelWidth, panelHeight);
        previewRevision = menu.getPreviewRevision();
        flightPlannerRevision = menu.getFlightPlannerRevision();

        addComponent(new SurfaceWidget(0, 0, panelWidth, panelHeight, OritechSurface.PANEL));

        if (menu instanceof MissionControlMenu control) {
            SpaceAgeButtons.missionTabs(2,
                    () -> Minecraft.getInstance().setScreen(new MissionControlScreen(control, screenInventory, screenTitle)),
                    this::switchToRocketScreen, () -> {
                    }).forEach(this::addHeaderTab);
        } else if (menu instanceof LaunchRampMenu ramp) {
            ramp.slotsVisible = false;
            addHeaderTab(SpaceAgeButtons.launcherBack(() -> {
                RocketAssemblerClientController.submitFlightPlanIfDirty(menu);
                Minecraft.getInstance().setScreen(new LaunchRampScreen(ramp, screenInventory, screenTitle));
            }));
            addComponent(SpaceAgeButtons.panel(92, PANEL_INSET, panelWidth < 375 ? 54 : 82, HEADER_BUTTON_HEIGHT,
                    Component.translatable("screen.oritech_space_age.rocket"), ignored -> switchToRocketScreen()));
        } else {
            SpaceAgeButtons.assemblerTabs(1, this::switchToRocketScreen, () -> {
            }).forEach(this::addHeaderTab);
        }

        // Narrow panels use shorter buttons, or move them onto a second row.
        var showFlightSummary = !(menu instanceof MissionControlMenu || menu instanceof LaunchRampMenu);
        var compactHeader = menu instanceof MissionControlMenu && panelWidth < 505
                || showFlightSummary && panelWidth < 394;
        var compactRamp = menu instanceof LaunchRampMenu && panelWidth < 375;
        var actionsX = compactHeader ? 9
                : menu instanceof MissionControlMenu ? 252
                  : compactRamp ? 150
                    : menu instanceof LaunchRampMenu ? 179 : 200;
        var cardWidth = compactRamp ? 48 : 70;
        var cardEnd = actionsX + (cardWidth + 3) * 2;

        var actionsY = PANEL_INSET + (compactHeader ? HEADER_BUTTON_HEIGHT + PANEL_GAP : 0);
        var headerBottom = actionsY + HEADER_BUTTON_HEIGHT + PANEL_GAP;

        addComponent(SpaceAgeButtons.panel(actionsX, actionsY, cardWidth, HEADER_BUTTON_HEIGHT,
                Component.translatable(compactRamp ? "screen.oritech_space_age.launch_ramp.save_card_short"
                        : "screen.oritech_space_age.mission.save_card"), ignored -> card(true)));
        var loadCard = SpaceAgeButtons.panel(actionsX + cardWidth + 3, actionsY, cardWidth, HEADER_BUTTON_HEIGHT,
                Component.translatable(compactRamp ? "screen.oritech_space_age.launch_ramp.load_card_short"
                        : "screen.oritech_space_age.mission.load_card"), ignored -> card(false));
        loadCard.setActive(!isReadOnly());
        addComponent(loadCard);

        if (menu instanceof MissionControlMenu control) {
            sendMissionButton = SpaceAgeButtons.orangePanel(actionsX + 146, actionsY, 95, HEADER_BUTTON_HEIGHT,
                    Component.translatable("screen.oritech_space_age.mission.send_changes"), ignored -> {
                        ClientPacketDistributor.sendToServer(
                                new RocketNetworking.SubmitFlightPlanPayload(menu.blockPos, flightPlanRocket.getRocketId(), draftPlan));
                    }).withClickSound(SpaceAgeSounds.UI_SEND_PLAN);
            addComponent(sendMissionButton);
        }

        // The map starts below all header rows.
        var categoryWidth = Math.max(36, Math.min(150, panelWidth - cardEnd - 12));
        var summarySpace = panelWidth - PANEL_INSET - cardEnd - categoryWidth - PANEL_GAP;
        var summaryOnOwnRow = showFlightSummary && summarySpace < 260;
        var mapY = headerBottom + (menu instanceof MissionControlMenu ? font.lineHeight + PANEL_GAP : 0)
                + (summaryOnOwnRow ? HEADER_BUTTON_HEIGHT + PANEL_GAP : 0);

        buildFlightPlanTab(mapY);

        if (showFlightSummary && capacityLabel != null) {
            var summaryWidth = Math.min(470, summaryOnOwnRow ? panelWidth - 2 * PANEL_INSET : summarySpace);
            var summaryY = summaryOnOwnRow ? headerBottom : PANEL_INSET;
            flightSummaryLabel = new LabelWidget(panelWidth - PANEL_INSET - summaryWidth + 8, summaryY + 6,
                    summaryWidth - 16, Component.empty());
            flightSummaryLabel.withSurface(OritechSurface.PANEL_DARK).withPadding(Insets.of(6, 8, 5, 8));
            updateFlightSummary();
            addComponent(flightSummaryLabel);
        }

        if (!(menu instanceof MissionControlMenu) && draftPlan != null) {
            var label = Component.translatable("screen.oritech_space_age.fleet.launch_category_value",
                    FleetViewPreferences.CATEGORIES.label(draftPlan.category()));
            var categoryButton = SpaceAgeButtons.panel(cardEnd, actionsY, categoryWidth, HEADER_BUTTON_HEIGHT,
                    Component.literal(font.plainSubstrByWidth(label.getString(), categoryWidth - 8)), ignored -> {
                        closeEditorState();
                        categoryEditor = true;
                        rebuildComponents();
                    });
            categoryButton.withTooltip(label, Component.translatable("screen.oritech_space_age.fleet.launch_category_help"));
            addComponent(categoryButton);
        }

        updateSendButton();

        if (menu instanceof MissionControlMenu control && control.selectedTelemetry != null) {
            missionStateLabel = new LabelWidget(PANEL_INSET, headerBottom, panelWidth - 2 * PANEL_INSET, Component.empty());
            updateMissionStateLabel();
            addComponent(missionStateLabel);
        }

        if (flightPlanMap != null) flightPlanMap.setTooltipsEnabled(!hasOpenPopup());
        buildEditors();
        if (editingRampSpeed && menu instanceof LaunchRampMenu ramp) buildSpeedPopup(ramp, speedInput);
    }

    private void addHeaderTab(ButtonWidget tab) {

        tab.setY(PANEL_INSET);
        addComponent(tab);
    }

    private void updateFlightSummary() {

        if (flightSummaryLabel == null) return;

        var summary = flightPlanMap.flightSummary();
        flightSummaryLabel.setText(fitLabel(summary, flightSummaryLabel.getWidth()));
        flightSummaryLabel.withTooltip(summary);

        var path = branchPath(activeBranchId);
        flightSummaryLabel.withColor(path != null && path.terminalState().isFailure() ? 0xFFFF9999 : 0xFFCAD8E5);
    }

    private void buildFlightPlanTab(int mapY) {

        var rocket = menu.getRocket();
        var snapshot = menu.getFlightPlannerSnapshot();
        if (rocket == null) {
            addMessagePanel(mapY, Component.translatable(menu instanceof LaunchRampMenu ? "screen.oritech_space_age.launch_ramp.no_pattern"
                    : "screen.oritech_space_age.invalid_rocket"));
            return;
        }
        if (snapshot == null || !snapshot.rocketId().equals(rocket.getRocketId())) {
            addMessagePanel(mapY, Component.translatable("screen.oritech_space_age.loading_flight_plan"));
            return;
        }

        // Start from the shared draft whenever a new snapshot arrived.
        if (draftSourceRevision != menu.getFlightPlannerRevision()) {
            var sharedDraft = menu instanceof MissionControlMenu control ? control.displayedPlan() : menu.getDraftFlightPlan();
            draftPlan = RocketFlightPlanRules.normalize(sharedDraft == null ? snapshot.plan() : sharedDraft);
            draftSourceRevision = menu.getFlightPlannerRevision();
        }

        flightPlanRocket = rocket;
        recalculateAndSynchronize();
        ensureActiveBranch();

        // The cards get about a third of the space, and the map the rest.
        var controlsHeight = menu instanceof LaunchRampMenu ? 20 : font.lineHeight + PANEL_GAP;
        var availableHeight = panelHeight - mapY - PANEL_INSET - PANEL_GAP;
        var contentHeight = availableHeight - controlsHeight;
        editorHeight = controlsHeight + Math.min(Math.clamp(contentHeight / 3, 164, 276), Math.max(64, contentHeight - 114));
        var mapHeight = availableHeight - editorHeight;
        editorY = mapY + mapHeight + PANEL_GAP;

        var contentWidth = panelWidth - 2 * PANEL_INSET;

        var previousMap = flightPlanMap;
        flightPlanMap = new RocketStarMapWidget(PANEL_INSET, mapY, contentWidth, mapHeight,
                currentDraftSnapshot(), calculatedFlight, rocket, activeBranchId, selectedTarget,
                this::selectMapTarget, this::openMapContextMenu);
        flightPlanMap.copyViewFrom(previousMap);

        if (menu instanceof MissionControlMenu) {
            updateLiveMarker(livePathTime());
            flightPlanMap.setCraftLabels(Map.of(draftPlan.root().id(),
                    Component.translatable("screen.oritech_space_age.mission.current_position")));
        }

        addComponent(flightPlanMap);
        addFlightPlanEditor(rocket);
        addCardPanelControls();
    }

    private void addCardPanelControls() {

        var labelPadding = Insets.of(3, 5, 4, 5);
        var bottom = editorY + editorHeight - 6;
        var labelY = bottom - font.lineHeight - labelPadding.bottom();
        var right = panelWidth - PANEL_INSET - 7;
        var speedButtonSpace = menu instanceof LaunchRampMenu ? SPEED_BUTTON_WIDTH + PANEL_GAP : 0;
        var capacityX = right - 58 - speedButtonSpace - labelPadding.right();

        capacityLabel = new LabelWidget(capacityX, labelY, 58, capacityText())
                .withDarkColor().withAlignment(LabelWidget.Alignment.RIGHT);
        capacityLabel.withSurface(OritechSurface.PANEL).withPadding(labelPadding).withZIndex(1);
        updateCapacityLabel();
        addComponent(capacityLabel);

        if (menu instanceof LaunchRampMenu ramp) {
            speedWindowRevision = ramp.speedWindowRevision;

            var advice = LaunchRampPreviewSpeed.speedAdvice(ramp);
            var summary = speedSummary(ramp);

            var left = PANEL_INSET + 6 + labelPadding.left();
            var summaryWidth = capacityX - left - labelPadding.horizontal() - PANEL_GAP;
            var visibleSummary = fitLabel(summary, summaryWidth);
            var speedLabel = new LabelWidget(left, labelY, font.width(visibleSummary), visibleSummary)
                    .withColor(advice == null ? LabelWidget.DARK_TEXT : 0xFFB53525);

            var tooltip = new ArrayList<>(LaunchRampPreviewSpeed.speedRules());
            tooltip.add(summary);
            if (ramp.previewSpeed() > LaunchSpeedRules.sampleLimit())
                tooltip.add(LaunchRampPreviewSpeed.windowSummary(ramp));
            tooltip.add(flightPlanMap.flightSummary());
            tooltip.add(Component.translatable("screen.oritech_space_age.launch_ramp.footer_help"));
            speedLabel.withTooltip(tooltip);
            speedLabel.withSurface(OritechSurface.PANEL).withPadding(labelPadding).withZIndex(1);

            addComponent(speedLabel);

            var button = SpaceAgeButtons.darkPanel(right - SPEED_BUTTON_WIDTH, bottom - 16,
                    SPEED_BUTTON_WIDTH, 16, speedText("preview_options"), ignored -> {
                        editingRampSpeed = true;
                        rebuildComponents();
                    });
            button.withTooltip(speedText("preview_options_help"));
            button.withZIndex(1);
            addComponent(button);
        }
    }

    private void buildSpeedPopup(LaunchRampMenu ramp, String previousInput) {

        var x = (panelWidth - SPEED_POPUP_WIDTH) / 2;
        var y = (panelHeight - SPEED_POPUP_HEIGHT) / 2;
        var popup = new OverlayWidget(width, height).withDismissHandler(this::closeSpeedPopup);
        popup.setPosition(-leftPos, -topPos);
        popup.addChild(new SurfaceWidget(x, y, SPEED_POPUP_WIDTH, SPEED_POPUP_HEIGHT, OritechSurface.PANEL));

        var title = speedText("expected");
        popup.addChild(new LabelWidget(x + 14, y + 13, SPEED_POPUP_WIDTH - 28, title).withDarkColor());
        popup.addChild(BoxWidget.filled(x + 14, y + 29, SPEED_POPUP_WIDTH - 28, 1, 0xFF96989B));

        var inputLabel = speedText("speed_input");
        popup.addChild(new LabelWidget(x + 14, y + 45, 98, inputLabel).withDarkColor());

        speedField = addWidget(new EditBox(font, leftPos + x + 111, topPos + y + 39, 99, 20, inputLabel));
        speedField.setMaxLength(19);
        speedField.setFilter(value -> value.matches("[0-9]*(\\.[0-9]*)?"));
        speedField.setHint(speedText("speed_auto"));
        speedField.setValue(previousInput != null ? previousInput
                : ramp.expectedSpeed < 0 ? "" : LaunchRampPreviewSpeed.metersPerSecond(ramp.expectedSpeed));
        setFocused(speedField);

        popup.addChild(new LabelWidget(x + 14, y + 72, SPEED_POPUP_WIDTH - 28, speedText("expected_help")).withDarkColor());
        popup.addChild(SpaceAgeButtons.darkPanel(x + 14, y + 93, 60, 20, speedText("use_lowest"),
                ignored -> setPreviewSpeed(ramp, -1)));
        var last = SpaceAgeButtons.darkPanel(x + 82, y + 93, 60, 20, speedText("use_last"),
                ignored -> setPreviewSpeed(ramp, ramp.status.lastSpeed()));
        last.setActive(ramp.status.outcome() != Outcome.NONE.ordinal());
        popup.addChild(last);
        popup.addChild(SpaceAgeButtons.darkPanel(x + 150, y + 93, 60, 20, speedText("preview_apply"),
                ignored -> applyPreviewSpeed(ramp)));

        addComponent(popup);
    }

    private void closeSpeedPopup() {

        editingRampSpeed = false;
        rebuildComponents();
    }

    private void applyPreviewSpeed(LaunchRampMenu ramp) {

        var value = speedField.getValue();
        if (value.equals(".")) return;
        setPreviewSpeed(ramp, value.isEmpty() ? -1 : LaunchSpeedRules.particleSpeedForVelocity(Double.parseDouble(value)));
    }

    private void setPreviewSpeed(LaunchRampMenu ramp, long speed) {

        ramp.expectedSpeed = speed;
        closeSpeedPopup();
    }

    private void updateLiveMarker(double time) {

        if (!(menu instanceof MissionControlMenu control) || control.selectedTelemetry == null) return;

        var telemetry = control.selectedTelemetry;
        var branchId = draftPlan.root().id();

        flightPlanMap.setFleetCraft(Map.of(branchId,
                new SpacecraftIcon.Pose(telemetry.rocket().spacecraftModel(), telemetry.position().headingAngle())));
        flightPlanMap.setFleetTimes(Map.of(branchId, time));
    }

    private double livePathTime() {

        if (menu instanceof MissionControlMenu control && control.selectedTelemetry != null
                && draftPlan.equals(control.selectedTelemetry.plan())
                && control.fleet.stream().anyMatch(entry -> entry.id().equals(control.selected) && !entry.navigation().paths().isEmpty()))
            return control.selectedTelemetry.actionTicks() / 20.0;
        return 0;
    }

    private RocketFlightPathCalculator.FlightPath calculateDraft(SpaceSimulation.FlightPlannerSnapshot snapshot) {

        if (menu instanceof MissionControlMenu control) {
            var report = control.selectedTelemetry;
            var fleetEntry = control.fleet.stream().filter(entry -> entry.id().equals(control.selected)).findFirst().orElse(null);

            // The server already calculated the path of an unchanged plan.
            if (report != null && draftPlan.equals(report.plan()) && fleetEntry != null && !fleetEntry.navigation().paths().isEmpty())
                return fleetEntry.navigation().flight();

            // Progress only carries over while the draft still starts with the reported card.
            var sameAction = report != null && Objects.equals(draftPlan.currentAction(), report.plan().currentAction());
            var forecastPlan = MissionForecast.remainingServices(draftPlan, sameAction ? report.actionTicks() : 0);

            return RocketFlightPathCalculator.calculateFrom(flightPlanRocket, snapshot.objects(), forecastPlan, control.knownPosition,
                    SpaceAgeClientRecipes.vacuum(), snapshot.stations());
        }

        return RocketFlightPathCalculator.calculateFrom(flightPlanRocket, snapshot.objects(), snapshot.resolvedPlan(draftPlan),
                menu.launchPosition(snapshot.objects()), SpaceAgeClientRecipes.vacuum(), snapshot.stations());
    }

    /**
     * Shares the ramp's speed window search and redraws the preview when its expected speed follows the window.
     */
    private void tickRamp(LaunchRampMenu ramp) {

        LaunchRampPreviewSpeed.tick(ramp);
        if (speedWindowRevision != ramp.speedWindowRevision && speedWindowRevision >= 0 && !hasOpenPopup())
            rebuildComponents();
    }

    List<Component> navigationProblem(UUID actionId, RocketFlightPathCalculator.TerminalState state) {

        var result = new ArrayList<Component>();
        result.addAll(FlightPlannerLabels.blockedTooltip(calculatedFlight, actionId, state));
        result.addAll(navigationContext(actionId));
        return result;
    }

    List<Component> navigationContext(UUID actionId) {

        var result = new ArrayList<Component>();

        if (menu instanceof LaunchRampMenu ramp && draftPlan.currentAction() != null
                && draftPlan.currentAction().type() == SpaceSimulation.ActionType.NAVIGATE_TO && draftPlan.currentAction().id().equals(actionId)) {
            var advice = LaunchRampPreviewSpeed.speedAdvice(ramp);
            if (advice != null) result.add(advice);

            var resolved = currentDraftSnapshot().resolvedPlan(draftPlan).currentAction();
            if (resolved != null && resolved.service().slot() >= 0)
                result.add(Component.translatable("screen.oritech_space_age.launch_ramp.resolved_slot", resolved.service().slot() + 1));
            result.add(Component.translatable("screen.oritech_space_age.launch_ramp.preview_only"));
        }

        return result;
    }

    private void card(boolean save) {

        if (!save && isReadOnly()) return;
        ClientPacketDistributor.sendToServer(
                new MissionNetworking.CardRequest(save, draftPlan));
    }

    private void recalculateAndSynchronize() {

        var snapshot = currentDraftSnapshot();
        var position = menu.launchPosition(snapshot.objects());

        // Component rebuilds and selection changes do not change a ramp/assembler forecast.
        if (!(menu instanceof MissionControlMenu) && draftPlan.equals(calculatedPlan)
                && calculatedPreviewRevision == menu.getPreviewRevision()
                && calculatedSnapshotRevision == menu.getFlightPlannerRevision()
                && Objects.equals(position, calculatedPosition)) return;

        calculatedFlight = calculateDraft(snapshot);

        // Released boosters add their own cards and branches, which have to be simulated as well.
        var synchronizedPlan = RocketFlightPlanRules.synchronizeBoosterEvents(
                draftPlan, calculatedFlight.boosterEvents());
        if (!synchronizedPlan.equals(draftPlan)) {
            draftPlan = synchronizedPlan;
            if (!isReadOnly()) menu.setDraftFlightPlan(draftPlan);
            calculatedFlight = calculateDraft(snapshot);
        }

        updateValidation();

        calculatedPlan = draftPlan;
        calculatedPreviewRevision = menu.getPreviewRevision();
        calculatedSnapshotRevision = menu.getFlightPlannerRevision();
        calculatedPosition = position;
    }

    private void updateValidation() {

        validationIssues = RocketFlightPlanRules.inspect(draftPlan, flightPlanRocket, currentDraftSnapshot().objects(),
                !(menu instanceof MissionControlMenu), menu instanceof MissionControlMenu c ? c.knownPosition : menu.launchPosition(currentDraftSnapshot().objects()),
                SpaceAgeClientRecipes.vacuum(), currentDraftSnapshot().stations(), calculatedFlight,
                currentDraftSnapshot().coverageAltitude()).issues();
    }

    @Override
    protected void showBeamTarget(UUID target) {

        var solar = currentDraftSnapshot().stations().stream().anyMatch(station -> station.id().equals(target)
                && station.position().target().equals(SpaceSimulation.SUN_ID));
        if (solar && !FleetViewPreferences.showSun()) FleetViewPreferences.toggleSun();
        selectedTarget = new RocketStarMapWidget.NavigationSelection(target, SpaceSimulation.OrbitBand.SURFACE);
        closeActionEditor();
        flightPlanMap.focusTarget(selectedTarget);
    }

    private void selectMapTarget(RocketStarMapWidget.NavigationSelection selection) {

        selectedTarget = selection;
    }

    private void openMapContextMenu(RocketStarMapWidget.NavigationContextRequest request) {

        if (isReadOnly()) return;
        closeEditorState();
        mapContextRequest = request;
        rebuildComponents();
    }

    private void addFlightPlanEditor(ActiveRocketData rocket) {

        currentActionLabels.clear();
        powerTooltipCards.clear();
        flightPlanActionScroll = new FlightPlannerCards(this).build(rocket, PANEL_INSET, editorY,
                panelWidth - 2 * PANEL_INSET, editorHeight,
                flightPlanActionScrollX, flightPlanActionScrollY);
        addComponent(flightPlanActionScroll);
    }

    @Override
    protected void addAction(UUID branchId, ActiveRocketData rocket, SpaceSimulation.ActionType type) {

        var branch = findBranch(branchId);
        if (branch == null || !canAddStep(branchId)) return;

        var action = SpaceSimulation.FlightPlanAction.create(type);
        action = configureAction(action, type, branch, action.id());
        if (action == null) return;

        var actions = withoutGenerated(branch.actions());
        actions.add(action);
        updateBranchActions(branchId, actions, rocket);

        if (type == SpaceSimulation.ActionType.MAINTAIN_POSITION || type == SpaceSimulation.ActionType.SCAN)
            openActionEditor(action.id());
    }

    void removeAction(UUID branchId, int index, ActiveRocketData rocket) {

        var branch = findBranch(branchId);
        if (branch == null || index < 0 || index >= branch.actions().size()
                || branch.actions().get(index).isGenerated()) return;

        var actions = new ArrayList<>(branch.actions());
        actions.remove(index);
        updateBranchActions(branchId, withoutGenerated(actions), rocket);
    }

    void moveAction(UUID branchId, int index, int direction, ActiveRocketData rocket) {

        var branch = findBranch(branchId);
        if (branch == null || branch.actions().get(index).isGenerated()) return;

        var editable = withoutGenerated(branch.actions());
        var action = branch.actions().get(index);
        var current = editable.indexOf(action);
        var target = current + direction;
        if (target < 0 || target >= editable.size()) return;

        Collections.swap(editable, current, target);
        updateBranchActions(branchId, editable, rocket);
    }

    @Override
    protected void cycleActionParameter(UUID branchId, int index, ActiveRocketData rocket) {

        var branch = findBranch(branchId);
        if (branch == null) return;
        var action = branch.actions().get(index);

        if (action.type() == SpaceSimulation.ActionType.NAVIGATE_TO) {
            var objects = currentDraftSnapshot().objects();
            if (objects.isEmpty()) return;

            var current = objects.stream().map(SpaceSimulation.SpaceObjectData::id).toList().indexOf(action.targetId());
            var target = objects.get((current + 1) % objects.size());
            var changed = action.withAsteroidTarget(AsteroidTarget.DEFAULT).withTarget(target.id()).withOrbit(
                    RocketFlightPlanRules.compatibleOrbit(target.type(), action.orbit()));

            selectedTarget = new RocketStarMapWidget.NavigationSelection(changed.targetId(), changed.orbit());
            replaceAction(branchId, action.id(), changed, rocket);
        } else if (action.type() == SpaceSimulation.ActionType.CONNECT_ASTEROID) {
            var anchors = RocketFlightPlanRules.asteroidAnchorSegments(hardwareFor(action));
            if (anchors.isEmpty()) return;

            var current = action.segments().isEmpty() ? null : action.segments().getFirst();
            var anchorIndex = anchors.indexOf(current);
            replaceAction(branchId, action.id(), action.withSegments(
                    List.of(anchors.get((anchorIndex + 1) % anchors.size()))), rocket);
        } else if (action.type() == SpaceSimulation.ActionType.DECOUPLE) {
            if (!action.targetId().equals(SpaceSimulation.FlightPlanAction.NO_TARGET)) return;
            var pairs = connectedPairs(hardwareFor(action));
            if (pairs.isEmpty()) return;

            var current = pairs.indexOf(action.segments());
            replaceAction(branchId, action.id(), action.withSegments(pairs.get((current + 1) % pairs.size())), rocket);
        } else if (action.type() == SpaceSimulation.ActionType.DEPLOY_CUBESAT) {
            var payloads = List.copyOf(RocketPayloads.all(hardwareFor(action)).keySet());
            if (payloads.isEmpty()) return;

            var current = payloads.indexOf(action.payload());
            replaceAction(branchId, action.id(), action.withSegments(
                    List.of(new SpaceSimulation.SegmentRef(payloads.get((current + 1) % payloads.size())))), rocket);
        }
    }

    @Override
    protected void replaceAction(UUID branchId, UUID actionId, SpaceSimulation.FlightPlanAction changed,
                                 ActiveRocketData rocket) {

        var branch = findBranch(branchId);
        if (branch == null) return;

        var actions = withoutGenerated(branch.actions());
        var index = actions.stream().map(SpaceSimulation.FlightPlanAction::id).toList().indexOf(actionId);
        if (index < 0) return;

        actions.set(index, RocketFlightPlanRules.applyLandingUncertainty(changed));
        updateBranchActions(branchId, actions, rocket);
    }

    private void updateBranchActions(UUID branchId, List<SpaceSimulation.FlightPlanAction> actions,
                                     ActiveRocketData rocket) {

        if (isReadOnly()) return;

        var branches = new ArrayList<SpaceSimulation.FlightPlanBranch>();
        for (var branch : draftPlan.branches()) {
            branches.add(branch.id().equals(branchId)
                    ? branch.withActions(RocketFlightPlanRules.preserveBoosterLinks(branch, actions)) : branch);
        }

        draftPlan = RocketFlightPlanRules.normalize(draftPlan.withBranches(branches));
        menu.setDraftFlightPlan(draftPlan);
        flightPlanRocket = rocket;
        refreshFlightPlanner();
    }

    private void refreshFlightPlanner() {

        refreshFlightPlanner(true);
    }

    private void refreshFlightPlanner(boolean recalculate) {

        if (flightPlanRocket == null) return;

        if (flightPlanActionScroll != null) {
            flightPlanActionScrollX = flightPlanActionScroll.getScrollX();
            flightPlanActionScrollY = flightPlanActionScroll.getScrollY();
            removeComponent(flightPlanActionScroll);
        }

        if (recalculate) recalculateAndSynchronize();
        ensureActiveBranch();

        if (flightPlanMap != null) {
            flightPlanMap.updateFlightPath(currentDraftSnapshot(), calculatedFlight, activeBranchId);
            flightPlanMap.setSelectedTarget(selectedTarget);
        }

        addFlightPlanEditor(flightPlanRocket);
        updateFlightSummary();
        updateCapacityLabel();
        updateSendButton();
    }

    void selectBranch(UUID branchId) {

        activeBranchId = branchId;
        refreshFlightPlanner(false);
    }

    @Override
    protected SpaceSimulation.FlightPlanBranch findBranch(UUID branchId) {

        return draftPlan.branches().stream().filter(branch -> branch.id().equals(branchId)).findFirst().orElse(null);
    }

    @Override
    protected SpaceSimulation.FlightPlanAction findAction(UUID actionId) {

        return draftPlan.branches().stream().flatMap(branch -> branch.actions().stream())
                .filter(action -> action.id().equals(actionId)).findFirst().orElse(null);
    }

    private int editableActionCount() {

        return (int) draftPlan.branches().stream().flatMap(branch -> branch.actions().stream())
                .filter(action -> !action.isGenerated()).count();
    }

    @Override
    protected SpaceSimulation.FlightPlannerSnapshot currentDraftSnapshot() {

        var source = menu.getFlightPlannerSnapshot();
        if (source == null) throw new IllegalStateException("Flight planner snapshot is not loaded");

        return new SpaceSimulation.FlightPlannerSnapshot(
                source.simulationId(), source.rocketId(), source.objects(), draftPlan, source.stations(), source.occupiedSlots(), source.coverageAltitude());
    }

    @Override
    protected Component actionParameter(SpaceSimulation.FlightPlanAction action, ActiveRocketData rocket) {

        if (action.type() == SpaceSimulation.ActionType.EXPLODE)
            return Component.translatable("screen.oritech_space_age.action.explode_summary");

        if (action.type() == SpaceSimulation.ActionType.PROCESS)
            return Component.translatable("screen.oritech_space_age.service.processing_summary", action.settings().processing().modules().size());

        if (action.type() == SpaceSimulation.ActionType.DOCK)
            return currentDraftSnapshot().stations().stream().filter(t -> t.id().equals(action.settings().docking().host())).findFirst()
                    .map(t -> Component.literal(t.name())).orElse(Component.translatable("screen.oritech_space_age.service.choose_host"));

        if (action.type() == SpaceSimulation.ActionType.DEPLOY_CUBESAT) {
            var cube = RocketPayloads.all(rocket).get(action.payload());
            return cube == null ? Component.translatable("screen.oritech_space_age.action.no_cube_sat")
                    : Component.translatable("screen.oritech_space_age.action.deploy_summary", cubeName(cube));
        }

        if (action.type() == SpaceSimulation.ActionType.UNDOCK)
            return Component.translatable("screen.oritech_space_age.service.undock_help");

        if (action.type() == SpaceSimulation.ActionType.SCAN) {
            var scan = action.settings().earthScan().orElse(null);
            if (scan == null) return Component.translatable("screen.oritech_space_age.action.scan_instant");

            var target = scan.target().label();
            var estimate = FlightPlannerLabels.scanEstimate(calculatedFlight, action.id());
            return estimate == null || estimate.radius() == 0 ? target
                    : Component.translatable("screen.oritech_space_age.earth_survey.card", target, estimate.radius());
        }

        if (action.type() == SpaceSimulation.ActionType.TRANSMIT_INFORMATION)
            return Component.translatable("screen.oritech_space_age.action.upload_survey_data");

        if (action.type() == SpaceSimulation.ActionType.NAVIGATE_TO || action.type() == SpaceSimulation.ActionType.BEAM_POWER) {
            if (action.settings().waypoint().isPresent()) {
                var point = action.settings().waypoint().get();
                return Component.translatable("screen.oritech_space_age.waypoint", Math.round(point.x()), Math.round(point.y()));
            }

            if (action.asteroidTarget().closest()) {
                var resolved = calculatedFlight.paths().stream().flatMap(path -> path.samples().stream())
                        .filter(sample -> sample.actionId().equals(action.id())).map(sample -> findObject(sample.targetId()))
                        .filter(Objects::nonNull).findFirst().orElse(null);
                return resolved == null ? Component.translatable("screen.oritech_space_age.action.closest_asteroid")
                        : Component.translatable("screen.oritech_space_age.action.closest_asteroid_resolved", RocketStarMapWidget.objectName(resolved));
            }

            var target = findObject(action.targetId());
            return target == null ? Component.translatable("screen.oritech_space_age.action.no_target")
                    : RocketStarMapWidget.objectName(target);
        }

        if (action.type() == SpaceSimulation.ActionType.CONNECT_ASTEROID) {
            var asteroid = objectName(action.targetId());
            var segment = action.segments().isEmpty() ? "?" : segmentName(action.segments().getFirst(), rocket);
            return Component.translatable("screen.oritech_space_age.action.asteroid_connection", asteroid, segment);
        }

        if (action.type() == SpaceSimulation.ActionType.DECOUPLE) {
            if (!action.targetId().equals(SpaceSimulation.FlightPlanAction.NO_TARGET)) {
                return Component.translatable("screen.oritech_space_age.action.release_asteroid",
                        objectName(action.targetId()));
            }

            if (action.segments().size() != 2) {
                return Component.translatable("screen.oritech_space_age.action.no_segment");
            }

            var retained = segmentName(action.segments().get(0), rocket);
            var detached = segmentName(action.segments().get(1), rocket);
            return Component.translatable("screen.oritech_space_age.action.decouple_summary",
                    retained, detached, retained, detached);
        }

        return Component.translatable("screen.oritech_space_age.action.no_parameter");
    }

    @Override
    protected Component actionOrbit(SpaceSimulation.FlightPlanAction action) {

        if (action.type() != SpaceSimulation.ActionType.NAVIGATE_TO
                && action.type() != SpaceSimulation.ActionType.CONNECT_ASTEROID) {
            return Component.translatable("screen.oritech_space_age.action.no_scope");
        }

        if (action.type() == SpaceSimulation.ActionType.CONNECT_ASTEROID) {
            return Component.translatable("screen.oritech_space_age.action.asteroid_connection_range",
                    (int) SpaceBalance.MAX_ASTEROID_CONNECTION_SPEED);
        }

        if (action.settings().waypoint().isPresent())
            return Component.translatable("screen.oritech_space_age.waypoint.fixed");

        var target = findObject(action.targetId());
        if (target != null && target.type() == SpaceObjects.ObjectType.SURVEY_REGION) {
            return Component.translatable("screen.oritech_space_age.region_boundary");
        }

        if (target != null && target.type() == SpaceObjects.ObjectType.CRAFT)
            return Component.translatable("screen.oritech_space_age.action.rendezvous");

        return RocketStarMapWidget.orbitName(action.orbit());
    }

    @Override
    protected String segmentName(SpaceSimulation.SegmentRef ref, ActiveRocketData rocket) {

        var customName = draftPlan.configurationFor(ref).name();
        return customName.isBlank() ? SpaceSimulation.SegmentRef.defaultName(ref, rocket) : customName;
    }

    @Override
    protected List<List<SpaceSimulation.SegmentRef>> connectedPairs(ActiveRocketData rocket) {

        var refsById = new HashMap<UUID, SpaceSimulation.SegmentRef>();
        rocket.getStaticSegments().forEach((id, segment) -> refsById.put(id, SpaceSimulation.SegmentRef.of(segment)));

        var pairs = new ArrayList<List<SpaceSimulation.SegmentRef>>();

        rocket.getDynamicSegments().forEach((id, segment) -> segment.getConnectedSegments().forEach(connected -> {
            var first = refsById.get(id);
            var second = refsById.get(connected);
            if (first != null && second != null) pairs.add(List.of(first, second));
        }));

        pairs.sort(Comparator.comparingLong((List<SpaceSimulation.SegmentRef> pair) -> pair.get(0).anchor().asLong())
                .thenComparingLong(pair -> pair.get(1).anchor().asLong()));
        return pairs;
    }

    private void addMessagePanel(int mapY, Component message) {

        var contentHeight = panelHeight - mapY - PANEL_INSET;
        addComponent(new SurfaceWidget(PANEL_INSET, mapY, panelWidth - 2 * PANEL_INSET, contentHeight, OritechSurface.PANEL_INSET));

        var label = new LabelWidget(32, mapY + contentHeight / 2 - 15, panelWidth - 64, 30, message);
        label.withAlignment(LabelWidget.Alignment.CENTER).withBrightColor().withWrap(true);
        addComponent(label);
    }

    private void switchToRocketScreen() {

        RocketAssemblerClientController.submitFlightPlanIfDirty(menu);
        Minecraft.getInstance().setScreen(menu instanceof MissionControlMenu control
                ? new CraftStatusScreen(control, screenInventory, screenTitle) : new RocketAssemblerScreen(menu, screenInventory, screenTitle));
    }

    @Override
    public void onClose() {

        RocketAssemblerClientController.submitFlightPlanIfDirty(menu);
        super.onClose();
    }

    @Override
    protected void containerTick() {

        super.containerTick();
        components.forEach(UIComponent::tick);

        if (flightPlanActionScroll != null) {
            flightPlanActionScrollX = flightPlanActionScroll.getScrollX();
            flightPlanActionScrollY = flightPlanActionScroll.getScrollY();
        }

        if (menu instanceof LaunchRampMenu ramp) tickRamp(ramp);

        if (menu instanceof MissionControlMenu control) {
            if (++fleetTicks >= 20) {
                fleetTicks = 0;
                ClientPacketDistributor.sendToServer(
                        MissionNetworking.FleetRequest.POLL);
            }

            if (pendingMissionRefresh && !hasOpenPopup() && menu.getFlightPlannerSnapshot() != null) {
                pendingMissionRefresh = false;
                refreshCurrentMission(menu.getFlightPlannerSnapshot(), control.connected);
                rebuildComponents();
                return;
            }

            if (!pendingMissionRefresh) advanceLivePresentation();
        }

        if (previewRevision != menu.getPreviewRevision()
                || flightPlannerRevision != menu.getFlightPlannerRevision()) rebuildComponents();
    }

    @Override
    public boolean shouldCreateTitle() {

        return false;
    }

    @Override
    public BlockState getTitleState() {

        return (menu instanceof LaunchRampMenu ? SpaceAgeBlocks.LAUNCH_RAMP : SpaceAgeBlocks.ROCKET_ASSEMBLER).get().defaultBlockState();
    }

    @Override
    protected SpaceSimulation.SpaceObjectData selectedObject() {

        return findObject(selectedTarget.objectId());
    }

    private Component objectName(UUID id) {

        if (id.equals(SpaceSimulation.FlightPlanAction.CLOSEST_ASTEROID))
            return Component.translatable("screen.oritech_space_age.action.arrival_asteroid");
        var object = findObject(id);
        return object == null ? Component.literal("?") : RocketStarMapWidget.objectName(object);
    }

    private SpaceSimulation.SpaceObjectData findObject(UUID id) {

        return currentDraftSnapshot().mapObjects().stream().filter(object -> object.id().equals(id))
                .findFirst().orElse(null);
    }

    @Override
    protected boolean canAddNavigationAddon(SpaceSimulation.FlightPlanBranch branch,
                                            SpaceSimulation.FlightPlanAction action) {

        var hardware = hardwareBefore(branch, action.id());
        return NavigationComputerRules.computers(hardware, NavigationComputerRules.allSegments(hardware)) > 0;
    }

    @Override
    protected SpaceSimulation.FlightPlanAction connectedAsteroidBefore(
            SpaceSimulation.FlightPlanBranch branch, UUID beforeAction) {

        SpaceSimulation.FlightPlanAction connected = null;
        for (var action : branch.actions()) {
            if (action.id().equals(beforeAction)) break;
            if (action.type() == SpaceSimulation.ActionType.CONNECT_ASTEROID) connected = action;
            if (action.type() == SpaceSimulation.ActionType.DECOUPLE
                    && !action.targetId().equals(SpaceSimulation.FlightPlanAction.NO_TARGET)) connected = null;
        }
        return connected;
    }

    @Override
    protected SpaceSimulation.FlightPlanAction asteroidArrivalBefore(
            SpaceSimulation.FlightPlanBranch branch, UUID beforeAction) {

        SpaceSimulation.FlightPlanAction arrival = null;
        for (var action : branch.actions()) {
            if (action.id().equals(beforeAction)) break;
            if (action.type() != SpaceSimulation.ActionType.NAVIGATE_TO) continue;

            var target = findObject(action.targetId());
            arrival = (action.asteroidTarget().closest() || target != null && target.type() == SpaceObjects.ObjectType.ASTEROID)
                    && action.orbit() == SpaceSimulation.OrbitBand.SURFACE
                    && canConnectAfter(action) ? action : null;
        }
        return arrival;
    }

}
