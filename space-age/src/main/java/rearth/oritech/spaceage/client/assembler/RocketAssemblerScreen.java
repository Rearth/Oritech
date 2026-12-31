package rearth.oritech.spaceage.client.assembler;

import rearth.oritech.spaceage.block.NetworkMenu;
import net.minecraft.ChatFormatting;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.input.KeyEvent;
import net.minecraft.client.input.MouseButtonEvent;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Vec3i;
import net.minecraft.network.chat.Component;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.neoforged.neoforge.client.network.ClientPacketDistributor;
import rearth.oritech.api.screen.OritechSurface;
import rearth.oritech.api.screen.UIComponent;
import rearth.oritech.api.screen.widgets.BlockPreviewWidget;
import rearth.oritech.api.screen.widgets.LabelWidget;
import rearth.oritech.api.screen.widgets.OverlayWidget;
import rearth.oritech.api.screen.widgets.SurfaceWidget;
import rearth.oritech.client.ui.OritechWidgetScreen;
import rearth.oritech.client.ui.render.BlockPreviewEntities;
import rearth.oritech.client.ui.render.BlockPreviewRenderState;
import rearth.oritech.spaceage.block.assembler.RocketAssemblerMenu;
import rearth.oritech.spaceage.block.basic.AssemblyBlock;
import rearth.oritech.spaceage.block.launch_ramp.LaunchRampMenu;
import rearth.oritech.spaceage.block.vacuum_crafter.BlockPairController;
import rearth.oritech.spaceage.block.vacuum_crafter.VacuumCrafterBlock;
import rearth.oritech.spaceage.client.NetworkScreen;
import rearth.oritech.spaceage.client.SpaceAgeButtons;
import rearth.oritech.spaceage.client.SpaceAgeClientRecipes;
import rearth.oritech.spaceage.client.launch_ramp.LaunchRampScreen;
import rearth.oritech.spaceage.client.planner.RocketFlightPlannerScreen;
import rearth.oritech.spaceage.client.rocket.RocketPartTooltips;
import rearth.oritech.spaceage.client.starmap.SpacecraftIcon;
import rearth.oritech.spaceage.init.SpaceAgeBlocks;
import rearth.oritech.spaceage.init.SpaceAgeSounds;
import rearth.oritech.spaceage.network.RocketNetworking;
import rearth.oritech.spaceage.simulation.SpaceSimulation;
import rearth.oritech.spaceage.simulation.SpaceUnits;
import rearth.oritech.spaceage.simulation.flight.NavigationComputerRules;
import rearth.oritech.spaceage.simulation.flight.RocketFlightPlanRules;
import rearth.oritech.spaceage.simulation.mission.MissionState;
import rearth.oritech.spaceage.simulation.rocket.ActiveRocketData;
import rearth.oritech.spaceage.simulation.rocket.RocketLayout;
import rearth.oritech.spaceage.simulation.rocket.RocketPerformanceCalculator;
import rearth.oritech.spaceage.simulation.rocket.SpacecraftModel;
import rearth.oritech.spaceage.simulation.rocket.StaticRocketSegment;
import rearth.oritech.spaceage.simulation.service.PhysicalCrafting;
import rearth.oritech.spaceage.simulation.service.RocketServiceSettings;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.function.Supplier;
import java.util.stream.Collectors;

/**
 * Shows the assembled rocket. The flight planner uses a separate screen class to keep both screens manageable.
 */
public class RocketAssemblerScreen extends OritechWidgetScreen<RocketAssemblerMenu> {

    private static final int WINDOW_PADDING = 6;
    private static final float SEGMENT_HIGHLIGHT = 0.25f;
    private static final float BLOCK_HIGHLIGHT = 0.5f;
    private static final int TOOLTIP_SEPARATOR = 7;

    private final Inventory screenInventory;
    private final Component screenTitle;

    // Last menu state shown.
    private int previewRevision = -1;
    private int flightPlannerRevision = -1;

    private int panelWidth;
    private int panelHeight;

    private boolean requestedFlightPlanner;

    // segment popup
    private UUID selectedSegment;
    private UUID pendingSegment;
    private boolean segmentStagesExpanded;

    // widgets
    private EditBox rocketNameField;
    private EditBox segmentNameField;
    private OverlayWidget modelPicker;
    private RocketPreviewWidget rocketPreview;

    // Keeps the camera while the preview is rebuilt.
    private BlockPreviewWidget.ViewState previewViewState;

    public RocketAssemblerScreen(RocketAssemblerMenu menu, Inventory inventory, Component title) {

        super(menu, inventory, title, 0, 0);
        this.screenInventory = inventory;
        this.screenTitle = title;
    }

    private static Component stat(String name, Object value) {

        return Component.translatable("screen.oritech_space_age.stat." + name, value);
    }

    private static String format(double value) {

        return String.format(Locale.ROOT, "%,.1f", value);
    }

    private static UIComponent modelIcon(int centerX, int centerY, int size, Supplier<SpacecraftModel> model) {

        return new UIComponent(centerX - size / 2, centerY - size / 2, size, size) {
            @Override
            protected void renderContent(GuiGraphicsExtractor graphics, int mouseX, int mouseY, float delta) {

                SpacecraftIcon.drawPreview(graphics, centerX, centerY, model.get(), size);
            }
        };
    }

    @Override
    protected void buildComponents() {

        segmentNameField = null;
        rocketNameField = null;
        modelPicker = null;

        panelWidth = width - WINDOW_PADDING * 2;
        panelHeight = height - WINDOW_PADDING * 2;
        setPanelSize(panelWidth, panelHeight);

        previewRevision = menu.getPreviewRevision();
        flightPlannerRevision = menu.getFlightPlannerRevision();

        if (!requestedFlightPlanner && menu.getFlightPlannerSnapshot() == null) {
            requestedFlightPlanner = true;
            ClientPacketDistributor.sendToServer(new RocketNetworking.RequestFlightPlannerPayload(menu.blockPos));
        }

        addComponent(new SurfaceWidget(0, 0, panelWidth, panelHeight, OritechSurface.PANEL));

        if (menu instanceof LaunchRampMenu ramp) {
            ramp.slotsVisible = false;
            addComponent(SpaceAgeButtons.launcherBack(() -> {
                RocketAssemblerClientController.submitFlightPlanIfDirty(menu);
                Minecraft.getInstance().setScreen(new LaunchRampScreen(ramp, screenInventory, screenTitle));
            }));
            addComponent(SpaceAgeButtons.panel(92, 9, 92, 20, Component.translatable("screen.oritech_space_age.flight_plan"),
                    ignored -> openFlightPlanner()));
        } else {
            SpaceAgeButtons.assemblerTabs(0, () -> {
            }, this::openFlightPlanner).forEach(this::addComponent);
            addComponent(NetworkScreen.gear(panelWidth - 30, 10, () -> {
                RocketAssemblerClientController.submitFlightPlanIfDirty(menu);
                minecraft.gameMode.handleInventoryButtonClick(menu.containerId, NetworkMenu.SETTINGS);
            }));
        }

        buildRocketPanel();
        if (selectedSegment != null) addSegmentConfigurationPopup();
    }

    private void buildRocketPanel() {

        if (!menu.isPreviewLoaded()) {
            addMessagePanel(Component.translatable("screen.oritech_space_age.scanning"));
            return;
        }

        var rocket = menu.getRocket();
        if (rocket == null) {
            addMessagePanel(Component.translatable(menu instanceof LaunchRampMenu ? "screen.oritech_space_age.launch_ramp.no_pattern"
                    : "screen.oritech_space_age.invalid_rocket"));
            return;
        }

        var nameX = 205;
        var headerControlSize = 18;
        var nameWidth = Math.clamp(panelWidth - nameX - headerControlSize - (menu instanceof LaunchRampMenu ? 16 : 38), 1, 220);
        rocketNameField = addRenderableWidget(new EditBox(font, leftPos + nameX, topPos + 10,
                nameWidth, headerControlSize, Component.translatable("screen.oritech_space_age.rocket_name")));
        rocketNameField.setMaxLength(RocketFlightPlanRules.MAX_ROCKET_NAME_LENGTH);
        rocketNameField.setHint(Component.translatable("screen.oritech_space_age.rocket_name"));
        rocketNameField.setValue(currentPlan().name());
        rocketNameField.setResponder(name -> menu.setDraftFlightPlan(currentPlan().withName(name)));

        var modelX = nameX + nameWidth + 4;
        addComponent(SpaceAgeButtons.darkPanel(modelX, 10, headerControlSize, headerControlSize, Component.empty(),
                        ignored -> openModelPicker(rocket, modelX + headerControlSize))
                .withTooltip(Component.translatable("screen.oritech_space_age.spacecraft_model.tooltip")));
        addComponent(modelIcon(modelX + headerControlSize / 2, 10 + headerControlSize / 2, 16, rocket::spacecraftModel));

        var contentTop = 39;
        var contentHeight = panelHeight - contentTop - 12;
        var statsWidth = Math.clamp(panelWidth / 3, 130, 240);
        var statsX = panelWidth - statsWidth - 12;
        var previewWidth = statsX - 19;

        var preview = new RocketPreviewWidget(12, contentTop, previewWidth, contentHeight, rocket);
        preview.withSurface(OritechSurface.PANEL_INSET);
        preview.withRotationSpeed(0.18f);
        preview.withDragRotation();
        preview.withViewState(previewViewState);
        rocketPreview = preview;
        addComponent(preview);

        addComponent(new SurfaceWidget(statsX, contentTop, statsWidth, contentHeight, OritechSurface.PANEL_INSET));
        addComponent(new LabelWidget(statsX + 11, contentTop + 12, statsWidth - 19,
                Component.translatable("screen.oritech_space_age.general_stats").withStyle(ChatFormatting.BOLD)));

        var performance = RocketPerformanceCalculator.calculate(rocket);
        var blockCount = rocket.getStaticSegments().values().stream()
                .mapToInt(segment -> (int) segment.blocks().stream().filter(b -> !b.state().isAir()).count()).sum();
        var statsSpacing = Math.clamp((contentHeight - 100) / 14, 8, 15);

        var resources = rocket.getDynamicSegments().values();
        var storedRF = resources.stream().mapToLong(segment -> segment.availableRF).sum();
        var rfCapacity = resources.stream().mapToLong(segment -> segment.rfCapacity).sum();
        var storedFuel = resources.stream().mapToLong(segment -> segment.availableFuelBurnTimeTicks).sum();
        var fuelCapacity = resources.stream().mapToLong(segment -> segment.fuelCapacity).sum();

        addStatLines(statsX + 11, contentTop + 32, statsWidth - 19, statsSpacing, List.of(
                Component.translatable("screen.oritech_space_age.resource_pool", "RF", format(storedRF), format(rfCapacity)),
                Component.translatable("screen.oritech_space_age.resource_pool", "Fuel", format(storedFuel), format(fuelCapacity)),
                stat("exotic", format(resources.stream().mapToDouble(segment -> segment.strangeMatter).sum())),
                stat("segments", rocket.getStaticSegments().size()),
                stat("stages", RocketFlightPlanRules.stageCount(currentPlan(), rocket.getStaticSegments().size())),
                stat("blocks", blockCount),
                stat("computers", NavigationComputerRules.computers(rocket,
                        NavigationComputerRules.allSegments(rocket))),
                stat("parachutes", rocket.getStaticSegments().values().stream().flatMap(s -> s.blocks().stream())
                        .filter(b -> b.state().is(SpaceAgeBlocks.PARACHUTE)).count()),
                stat("wet_mass", format(performance.wetMassKilograms())),
                stat("engines", performance.engineCount()),
                stat("thrust", SpaceUnits.force(performance.thrustNewtons())),
                stat("burn_time", format(performance.availableBurnSeconds())),
                stat("delta_v", format(performance.availableDeltaVMetersPerSecond())),
                stat("acceleration", format(performance.liftoffAccelerationMetersPerSecondSquared()))
        ));

        // Launch ramps fire whatever cube arrives; only the assembler launches from this screen.
        if (!menu.canLaunch()) return;

        var readiness = RocketPerformanceCalculator.getLaunchReadiness(rocket, currentPlan());
        if (readiness == RocketPerformanceCalculator.LaunchReadiness.READY) {
            var launchButton = SpaceAgeButtons.orangePanel(statsX + 16, contentTop + contentHeight - 55,
                    statsWidth - 32, 40,
                    Component.translatable("screen.oritech_space_age.launch").withStyle(ChatFormatting.BOLD),
                    ignored -> launch()).withClickSound(SpaceAgeSounds.UI_ROCKET_LAUNCH);

            var snapshot = menu.getFlightPlannerSnapshot();
            if (snapshot != null) {
                var validation = RocketFlightPlanRules.inspect(currentPlan(), rocket, snapshot.objects(), true, null, SpaceAgeClientRecipes.vacuum(), snapshot.stations(),
                        null, snapshot.coverageAltitude());
                launchButton.setActive(validation.valid());
                launchButton.withTooltip(validation.valid() ? List.of(Component.translatable("screen.oritech_space_age.recovery.reset"))
                        : validation.issues().stream().map(RocketFlightPlanRules.Issue::description).toList());
            }

            addComponent(launchButton);
        } else {
            var warningX = statsX + 11;
            var warningY = contentTop + contentHeight - 74;
            var warningPanel = SpaceAgeButtons.panel(warningX, warningY, statsWidth - 22, 61,
                    Component.empty(), ignored -> {
                    });
            warningPanel.setActive(false);
            addComponent(warningPanel);

            addComponent(new LabelWidget(warningX + 8, warningY + 7, statsWidth - 38,
                    Component.translatable("screen.oritech_space_age.launch_warning").withStyle(ChatFormatting.BOLD)));

            var warning = new LabelWidget(warningX + 8, warningY + 22, statsWidth - 38, 32,
                    Component.translatable("screen.oritech_space_age.warning."
                            + readiness.name().toLowerCase(Locale.ROOT)));
            warning.withWrap(true);
            addComponent(warning);
        }
    }

    private void openFlightPlanner() {

        if (menu.getFlightPlannerSnapshot() == null) {
            ClientPacketDistributor.sendToServer(new RocketNetworking.RequestFlightPlannerPayload(menu.blockPos));
        }
        Minecraft.getInstance().setScreen(new RocketFlightPlannerScreen(menu, screenInventory, screenTitle));
    }

    private void addSegmentConfigurationPopup() {

        var rocket = menu.getRocket();
        if (rocket == null || menu.getFlightPlannerSnapshot() == null) return;
        var segment = rocket.getStaticSegments().get(selectedSegment);
        if (segment == null) {
            selectedSegment = null;
            return;
        }

        var ref = SpaceSimulation.SegmentRef.of(segment);
        var configuration = currentPlan().configurationFor(ref);
        var popupWidth = Math.min(330, panelWidth - 36);
        var stageCount = RocketFlightPlanRules.editableStageCount(currentPlan(), NavigationComputerRules.allSegments(rocket));
        var stageRows = Math.max(1, (stageCount + 4) / 5);
        var popupHeight = segmentStagesExpanded ? 143 + stageRows * 23 : 143;
        var popupX = (panelWidth - popupWidth) / 2;
        var popupY = Math.max(34, (panelHeight - popupHeight) / 2);

        addComponent(new SegmentPopupPanel(panelWidth, panelHeight, popupX, popupY, popupWidth, popupHeight,
                this::closeSegmentConfiguration));
        addPopupComponent(new LabelWidget(popupX + 10, popupY + 9, popupWidth - 20, 14,
                Component.translatable("screen.oritech_space_age.segment_configuration").withStyle(ChatFormatting.BOLD)));

        segmentNameField = addRenderableWidget(new EditBox(font, leftPos + popupX + 56, topPos + popupY + 27,
                popupWidth - 67, 18, Component.translatable("screen.oritech_space_age.segment_name")));
        segmentNameField.setMaxLength(RocketFlightPlanRules.MAX_SEGMENT_NAME_LENGTH);
        segmentNameField.setValue(configuration.name().isBlank() ? SpaceSimulation.SegmentRef.defaultName(ref, rocket) : configuration.name());
        // Popup buttons rebuild the screen. Always read the latest draft here so an older captured configuration
        // cannot overwrite a name which was typed since the popup was opened.
        segmentNameField.setResponder(name -> updateSegmentConfiguration(
                currentPlan().configurationFor(ref).withName(name), false));
        addPopupComponent(new LabelWidget(popupX + 10, popupY + 31, 42, 12,
                Component.translatable("screen.oritech_space_age.name")));

        var presetY = popupY + 51;
        addPopupComponent(SpaceAgeButtons.darkPanel(popupX + 10, presetY, 64, 18,
                Component.translatable("screen.oritech_space_age.segment_preset.core"), ignored -> setSegmentNamePreset("Core")));
        addPopupComponent(SpaceAgeButtons.darkPanel(popupX + 78, presetY, 76, 18,
                Component.translatable("screen.oritech_space_age.segment_preset.booster"), ignored -> setSegmentNamePreset("Booster")));
        addPopupComponent(SpaceAgeButtons.darkPanel(popupX + 158, presetY, 70, 18,
                Component.translatable("screen.oritech_space_age.segment_preset.payload"), ignored -> setSegmentNamePreset("Payload")));

        addPopupComponent(SpaceAgeButtons.panel(popupX + 10, popupY + 75, 106, 20,
                checkboxLabel("screen.oritech_space_age.booster", configuration.booster()),
                ignored -> {
                    var current = currentPlan().configurationFor(ref);
                    updateSegmentConfiguration(current.withBooster(!current.booster()), true);
                }));
        addPopupComponent(SpaceAgeButtons.panel(popupX + 122, popupY + 75, popupWidth - 132, 20,
                Component.translatable(segmentStagesExpanded
                        ? "screen.oritech_space_age.engine_stages.collapse"
                        : "screen.oritech_space_age.engine_stages.expand"), ignored -> {
                    segmentStagesExpanded = !segmentStagesExpanded;
                    rebuildComponents();
                }));

        if (segmentStagesExpanded) {
            addPopupComponent(new LabelWidget(popupX + 10, popupY + 103, popupWidth - 20, 12,
                    Component.translatable("screen.oritech_space_age.engine_stages")));
            var hasEngines = segment.engineCount() > 0;
            for (int stage = 1; stage <= stageCount; stage++) {
                var currentStage = stage;
                var stageX = popupX + 10 + ((stage - 1) % 5) * 61;
                var stageY = popupY + 117 + ((stage - 1) / 5) * 23;
                var stageButton = SpaceAgeButtons.darkPanel(stageX, stageY, 56, 18,
                        checkboxLabel("screen.oritech_space_age.stage_short", configuration.usesEnginesDuring(stage), stage),
                        ignored -> toggleEngineStage(ref, currentStage));
                stageButton.setActive(hasEngines);
                if (!hasEngines)
                    stageButton.withTooltip(Component.translatable("screen.oritech_space_age.segment_no_engines"));
                addPopupComponent(stageButton);
            }
        }

        addPopupComponent(SpaceAgeButtons.panel(popupX + popupWidth - 110, popupY + popupHeight - 24, 100, 18,
                Component.translatable("gui.done"), ignored -> closeSegmentConfiguration()));
    }

    private void addPopupComponent(UIComponent component) {

        component.withZIndex(9_001);
        addComponent(component);
    }

    private Component checkboxLabel(String key, boolean checked, Object... arguments) {

        return Component.literal(checked ? "☑ " : "☐ ").append(Component.translatable(key, arguments));
    }

    private void setSegmentNamePreset(String name) {

        if (segmentNameField != null) segmentNameField.setValue(name);
    }

    private void toggleEngineStage(SpaceSimulation.SegmentRef segment, int stage) {

        var configuration = currentPlan().configurationFor(segment);
        var stages = new ArrayList<>(configuration.engineStages());
        if (!stages.remove(Integer.valueOf(stage))) stages.add(stage);
        stages.sort(Integer::compareTo);
        updateSegmentConfiguration(configuration.withEngineStages(stages), true);
    }

    private void updateSegmentConfiguration(SpaceSimulation.SegmentConfiguration configuration, boolean rebuild) {

        var plan = currentPlan();
        var configurations = new ArrayList<>(plan.segmentConfigurations());
        configurations.removeIf(existing -> existing.segment().equals(configuration.segment()));
        configurations.add(configuration);
        configurations.sort(Comparator.comparingLong(item -> item.segment().anchor().asLong()));

        var rocket = menu.getRocket();
        var updatedPlan = plan.withSegmentConfigurations(configurations);

        if (rocket != null)
            updatedPlan = RocketFlightPlanRules.trimEngineStageGaps(updatedPlan, NavigationComputerRules.allSegments(rocket));

        menu.setDraftFlightPlan(updatedPlan);
        if (rebuild) rebuildComponents();
    }

    private void closeSegmentConfiguration() {

        selectedSegment = null;
        segmentStagesExpanded = false;
        rebuildComponents();
    }

    private SpaceSimulation.FlightPlan currentPlan() {

        var draft = menu.getDraftFlightPlan();
        return draft == null ? SpaceSimulation.FlightPlan.empty() : draft;
    }

    private void openModelPicker(ActiveRocketData rocket, int right) {

        var pickerWidth = 142;
        var pickerX = right - pickerWidth;
        var pickerY = 31;
        var rowHeight = 22;
        var choices = SpacecraftModel.values();
        modelPicker = new OverlayWidget(panelWidth, panelHeight).withBackgroundColor(0)
                .withDismissHandler(this::closeModelPicker);
        modelPicker.addChild(new SurfaceWidget(pickerX, pickerY, pickerWidth, rowHeight * choices.length + 8, OritechSurface.PANEL_DARK));

        // Auto previews the hardware's recommendation even while a manual override is selected.
        var solar = rocket.powerHardware().solar() > 0;
        for (var choice : choices) {
            var model = choice.resolve(solar);
            var label = Component.translatable("screen.oritech_space_age.spacecraft_model." + model.getSerializedName());
            if (choice == SpacecraftModel.AUTO)
                label = Component.translatable("screen.oritech_space_age.spacecraft_model.auto", label);
            if (choice == rocket.modelChoice()) label.withStyle(ChatFormatting.BOLD);

            var y = pickerY + 4 + choice.ordinal() * rowHeight;

            modelPicker.addChild(SpaceAgeButtons.panel(pickerX + 4, y, pickerWidth - 8, 20, label, ignored -> {
                if (choice != rocket.modelChoice()) {
                    rocket.setModelChoice(choice);
                    ClientPacketDistributor.sendToServer(new RocketNetworking.SelectSpacecraftModel(menu.blockPos, rocket.getRocketId(), choice));
                }
                closeModelPicker();
            }));
            modelPicker.addChild(modelIcon(pickerX + 17, y + 10, 19, () -> model));
        }

        addComponent(modelPicker);
    }

    private void closeModelPicker() {

        removeComponent(modelPicker);
        modelPicker = null;
    }

    private void launch() {

        RocketAssemblerClientController.submitFlightPlanIfDirty(menu);
        ClientPacketDistributor.sendToServer(new RocketNetworking.LaunchRocketPayload(menu.blockPos, currentPlan()));
    }

    private void addMessagePanel(Component message) {

        var contentHeight = panelHeight - 51;
        addComponent(new SurfaceWidget(12, 39, panelWidth - 24, contentHeight, OritechSurface.PANEL_INSET));
        var label = new LabelWidget(32, 39 + contentHeight / 2 - 15, panelWidth - 64, 30, message);
        label.withAlignment(LabelWidget.Alignment.CENTER).withBrightColor().withWrap(true);
        addComponent(label);
    }

    private void addStatLines(int x, int y, int width, int spacing, List<Component> lines) {

        for (int i = 0; i < lines.size(); i++) {
            addComponent(new LabelWidget(x, y + i * spacing, width, lines.get(i)));
        }
    }

    private List<Component> getSegmentStats(UUID segmentId, ActiveRocketData rocket) {

        var staticSegment = rocket.getStaticSegments().get(segmentId);
        var dynamicSegment = rocket.getDynamicSegments().get(segmentId);
        if (staticSegment == null || dynamicSegment == null) return List.of();

        var segmentRocket = new ActiveRocketData(Map.of(segmentId, staticSegment), Map.of(segmentId, dynamicSegment));
        var performance = RocketPerformanceCalculator.calculate(segmentRocket);
        var configuration = currentPlan().configurationFor(SpaceSimulation.SegmentRef.of(staticSegment));
        var engineStages = configuration.engineStages().isEmpty()
                ? Component.translatable("screen.oritech_space_age.segment_engine_stages.none").getString()
                : configuration.engineStages().stream().sorted()
                .map(stage -> "S" + stage).collect(Collectors.joining(", "));

        return List.of(
                Component.translatable("screen.oritech_space_age.segment_stats",
                        segmentName(SpaceSimulation.SegmentRef.of(staticSegment), rocket)).withStyle(ChatFormatting.BOLD),
                Component.translatable("screen.oritech_space_age.segment_role",
                        Component.translatable(configuration.booster()
                                ? "screen.oritech_space_age.segment_role.booster"
                                : "screen.oritech_space_age.segment_role.attached")),
                Component.translatable("screen.oritech_space_age.segment_engine_stages", engineStages),
                stat("blocks", staticSegment.blocks().stream().filter(b -> !b.state().isAir()).count()),
                stat("dry_mass", format(performance.dryMassKilograms())),
                stat("fuel_mass", format(performance.fuelMassKilograms())),
                Component.translatable("screen.oritech_space_age.resource_pool", "RF", format(dynamicSegment.availableRF), format(dynamicSegment.rfCapacity)),
                Component.translatable("screen.oritech_space_age.resource_pool", "Fuel", format(dynamicSegment.availableFuelBurnTimeTicks), format(dynamicSegment.fuelCapacity)),
                stat("exotic", format(dynamicSegment.strangeMatter)),
                stat("engines", staticSegment.engineCount()),
                stat("burn_time", format(performance.availableBurnSeconds()))
        );
    }

    private String segmentName(SpaceSimulation.SegmentRef ref, ActiveRocketData rocket) {

        var customName = currentPlan().configurationFor(ref).name();
        if (!customName.isBlank()) return customName;
        return SpaceSimulation.SegmentRef.defaultName(ref, rocket);
    }

    @Override
    protected void rebuildComponents() {

        // Segment controls rebuild the popup because their stage count can change. Keep the preview camera separate
        // from that short-lived widget tree so editing a segment does not snap the rocket back to its default view.
        if (rocketPreview != null) previewViewState = rocketPreview.getViewState();
        rocketPreview = null;
        super.rebuildComponents();
    }

    @Override
    protected void containerTick() {

        super.containerTick();
        components.forEach(UIComponent::tick);
        if (previewRevision != menu.getPreviewRevision()
                || flightPlannerRevision != menu.getFlightPlannerRevision()) {
            if (menu.getFlightPlannerSnapshot() == null) requestedFlightPlanner = false;
            rebuildComponents();
        }

        if (pendingSegment != null) {
            selectedSegment = pendingSegment;
            pendingSegment = null;
            segmentStagesExpanded = false;
            rebuildComponents();
        }
    }

    @Override
    public boolean mouseClicked(MouseButtonEvent event, boolean doubleClick) {

        if (modelPicker != null) return super.mouseClicked(event, doubleClick);
        for (var field : new EditBox[]{rocketNameField, segmentNameField}) {
            if (field != null && field.isMouseOver(event.x(), event.y())) {
                setFocused(field);
                return field.mouseClicked(event, doubleClick);
            }
        }

        setFocused(null);
        return super.mouseClicked(event, doubleClick);
    }

    @Override
    public boolean keyPressed(KeyEvent event) {

        if (modelPicker != null && event.isEscape()) {
            closeModelPicker();
            return true;
        }
        if (selectedSegment != null && event.isEscape()) {
            closeSegmentConfiguration();
            return true;
        }

        if (event.isEscape()) {
            setFocused(null);
            return super.keyPressed(event);
        }

        if ((segmentNameField != null && segmentNameField.isFocused())
                || (rocketNameField != null && rocketNameField.isFocused())) {
            // Container screens normally interpret E as the inventory shortcut before charTyped reaches a field.
            getFocused().keyPressed(event);
            return true;
        }

        return super.keyPressed(event);
    }

    @Override
    public void onClose() {

        RocketAssemblerClientController.submitFlightPlanIfDirty(menu);
        super.onClose();
    }

    @Override
    public boolean shouldCreateTitle() {

        return false;
    }

    @Override
    public BlockState getTitleState() {

        return (menu instanceof LaunchRampMenu ? SpaceAgeBlocks.LAUNCH_RAMP : SpaceAgeBlocks.ROCKET_ASSEMBLER).get().defaultBlockState();
    }

    /**
     * Blocks the preview while the compact editor is open without requiring a separate screen class.
     */
    private static final class SegmentPopupPanel extends UIComponent {

        private final int popupX;
        private final int popupY;
        private final int popupWidth;
        private final int popupHeight;
        private final Runnable dismiss;

        private SegmentPopupPanel(int screenWidth, int screenHeight, int popupX, int popupY,
                                  int popupWidth, int popupHeight, Runnable dismiss) {

            super(0, 0, screenWidth, screenHeight);
            this.popupX = popupX;
            this.popupY = popupY;
            this.popupWidth = popupWidth;
            this.popupHeight = popupHeight;
            this.dismiss = dismiss;
            this.zIndex = 9_000;
        }

        @Override
        protected void renderContent(GuiGraphicsExtractor graphics, int mouseX, int mouseY, float delta) {

            graphics.fill(0, 0, width, height, 0x66000000);
            OritechSurface.PANEL_DARK.render(graphics, popupX, popupY, popupWidth, popupHeight);
        }

        @Override
        public boolean handleClick(double mouseX, double mouseY, int button) {

            var inside = mouseX >= popupX && mouseX < popupX + popupWidth
                    && mouseY >= popupY && mouseY < popupY + popupHeight;
            if (!inside && button == 0) dismiss.run();
            return true;
        }
    }

    private final class RocketPreviewWidget extends BlockPreviewWidget {

        private final ActiveRocketData rocket;
        private final Map<BlockPos, UUID> segmentsByPosition = new HashMap<>();
        private final Map<UUID, Set<BlockPos>> positionsBySegment = new HashMap<>();
        private UUID clickedSegment;
        private boolean draggedSinceClick;

        private RocketPreviewWidget(int x, int y, int width, int height, ActiveRocketData rocket) {

            super(x, y, width, height);
            this.rocket = rocket;
            var addedPositions = new HashSet<BlockPos>();
            for (var entry : rocket.getStaticSegments().entrySet()) {
                var segmentId = entry.getKey();
                var segmentPositions = positionsBySegment.computeIfAbsent(segmentId, ignored -> new HashSet<>());
                for (var block : entry.getValue().blocks()) {
                    var reserved = rocket.getDynamicSegments().get(segmentId).reserved.get(block.relativePos());
                    if (!block.state().isAir() || reserved != null)
                        addPreviewBlock(block.relativePos(), reserved == null ? block.state() : reserved, segmentId, segmentPositions, addedPositions);
                }
                for (var couplings : entry.getValue().originalCouplings().values()) {
                    for (StaticRocketSegment.CouplingData coupling : couplings) {
                        addPreviewBlock(coupling.relativePos(), coupling.state(),
                                segmentId, segmentPositions, addedPositions);
                    }
                }
            }
        }

        private void addPreviewBlock(BlockPos position, BlockState state, UUID segmentId,
                                     Set<BlockPos> segmentPositions, Set<BlockPos> addedPositions) {

            var immutablePosition = position.immutable();
            segmentPositions.add(immutablePosition);
            segmentsByPosition.putIfAbsent(immutablePosition, segmentId);
            if (!addedPositions.add(immutablePosition)) return;
            var worldPos = rocket.getLaunchPosition().offset(position);
            var entity = BlockPreviewEntities.create(worldPos, state, minecraft.level);
            addBlock(state, entity, immutablePosition);
        }

        @Override
        protected void renderContent(GuiGraphicsExtractor graphics, int mouseX, int mouseY, float delta) {

            super.renderContent(graphics, mouseX, mouseY, delta);
            var hovered = getHoveredBlock();
            var hoveredSegment = hovered == null ? null : segmentsByPosition.get(asBlockPos(hovered.offset()));
            if (hoveredSegment != null) {
                var segmentLines = getSegmentStats(hoveredSegment, rocket);
                var hoveredPos = asBlockPos(hovered.offset());
                var tooltip = RocketPartTooltips.mounted(hovered.state(), minecraft.level, rocket.getLaunchPosition().offset(hoveredPos));
                var position = hovered.state().getBlock() instanceof BlockPairController block
                        ? block.origin(asBlockPos(hovered.offset()), hovered.state()) : asBlockPos(hovered.offset());
                var ref = new RocketServiceSettings.HardwareRef(SpaceSimulation.SegmentRef.of(rocket.getOriginalSegments().get(hoveredSegment)), position);
                var resources = rocket.getDynamicSegments().get(hoveredSegment);
                var cube = resources.payloads.get(hoveredPos);
                if (cube != null) {
                    if (!cube.name().isBlank()) tooltip.set(0, Component.literal(cube.name()).withStyle(ChatFormatting.BOLD));
                    tooltip.add(Component.translatable("tooltip.oritech_space_age.part.payload", cube.blockCount()).withStyle(ChatFormatting.GRAY));
                }
                var controller = resources.crafters.get(position);
                if (controller != null) {
                    if (!controller.name.isBlank())
                        tooltip.add(Component.literal(controller.name + " (" + position.toShortString() + ")"));
                    var industrial = hovered.state().getBlock() instanceof VacuumCrafterBlock.Industrial;
                    tooltip.add(Component.translatable(industrial ? "tooltip.oritech_space_age.industrial_cells" : "screen.oritech_space_age.pair.faces"));
                    var pair = RocketLayout.pair(rocket, ref);
                    var match = PhysicalCrafting.match(rocket, pair, SpaceAgeClientRecipes.vacuum());
                    tooltip.add(match.valid()
                            ? Component.translatable("screen.oritech_space_age.pair.result", match.recipe().resultState().getBlock().getName())
                            : Component.translatable("status.oritech_space_age." + match.issue()));
                    for (var job : controller.jobs)
                        tooltip.add(Component.translatable("screen.oritech_space_age.pair.job",
                                job.elapsed() * 100 / job.duration(),
                                job.source().controller().position().toShortString()));
                }
                if (resources.reserved.containsKey(position))
                    tooltip.add(Component.translatable(MissionState.STATUS_CARGO_WORKING));
                renderTooltipPanel(graphics, mouseX - x, mouseY - y, segmentLines, tooltip);
            }
        }

        @Override
        protected int getOverlayCoords(BlockEntry entry) {

            var hovered = getHoveredBlock();
            if (hovered == null) return OverlayTexture.NO_OVERLAY;
            var segmentId = segmentsByPosition.get(asBlockPos(hovered.offset()));
            if (segmentId == null) return OverlayTexture.NO_OVERLAY;
            if (hovered.state().getBlock() instanceof BlockPairController
                    && BlockPairController.cells(asBlockPos(hovered.offset()), hovered.state()).contains(asBlockPos(entry.offset())))
                return OverlayTexture.pack(BLOCK_HIGHLIGHT, false);
            if (samePart(entry, hovered)) return OverlayTexture.pack(BLOCK_HIGHLIGHT, false);
            if (positionsBySegment.getOrDefault(segmentId, Set.of()).contains(asBlockPos(entry.offset()))) {
                return OverlayTexture.pack(SEGMENT_HIGHLIGHT, false);
            }
            return OverlayTexture.NO_OVERLAY;
        }

        /**
         * The model of an oversized part sits on one cell, but every cell of it can be hovered.
         */
        private boolean samePart(BlockEntry entry, BlockEntry hovered) {

            if (entry.offset().equals(hovered.offset())) return true;
            return hovered.state().getBlock() instanceof AssemblyBlock assembly && entry.state().is(assembly)
                    && assembly.origin(asBlockPos(entry.offset()), entry.state()).equals(assembly.origin(asBlockPos(hovered.offset()), hovered.state()));
        }

        @Override
        protected void appendRenderEntries(List<BlockPreviewRenderState.Entry> entries) {

            for (int index = 0; index < entries.size(); index++) {
                var entry = entries.get(index);
                var id = segmentsByPosition.get(asBlockPos(entry.offset()));
                if (id != null && rocket.getDynamicSegments().get(id).reserved.containsKey(asBlockPos(entry.offset())))
                    entries.set(index, new BlockPreviewRenderState.Entry(entry.state(), entry.entity(), entry.offset(), .8f, OverlayTexture.pack(BLOCK_HIGHLIGHT, false)));
            }
            var hovered = getHoveredBlock();
            if (hovered == null || !(hovered.state().getBlock() instanceof BlockPairController))
                return;
            for (var cell : BlockPairController.cells(asBlockPos(hovered.offset()), hovered.state()))
                if (entries.stream().noneMatch(e -> e.offset().equals(cell)))
                    entries.add(new BlockPreviewRenderState.Entry(
                            Blocks.LIGHT_BLUE_STAINED_GLASS.defaultBlockState(), null, cell, .9f, OverlayTexture.NO_OVERLAY));
        }

        @Override
        public boolean handleClick(double mouseX, double mouseY, int button) {

            if (!super.handleClick(mouseX, mouseY, button)) return false;
            var clicked = findBlockAt(mouseX, mouseY);
            clickedSegment = clicked == null ? null : segmentsByPosition.get(asBlockPos(clicked.offset()));
            draggedSinceClick = false;
            return true;
        }

        @Override
        public boolean handleDrag(double mouseX, double mouseY, double deltaX, double deltaY, int button) {

            if (Math.abs(deltaX) + Math.abs(deltaY) > 0.5) draggedSinceClick = true;
            return super.handleDrag(mouseX, mouseY, deltaX, deltaY, button);
        }

        @Override
        public boolean handleMouseRelease(double mouseX, double mouseY, int button) {

            var handled = super.handleMouseRelease(mouseX, mouseY, button);
            if (button == 0 && clickedSegment != null && !draggedSinceClick) {
                // Rebuilding here would mutate the screen's component list while it dispatches mouse release.
                pendingSegment = clickedSegment;
            }
            clickedSegment = null;
            return handled;
        }

        private void renderTooltipPanel(GuiGraphicsExtractor graphics, int blockX, int blockY,
                                        List<Component> segment, List<Component> block) {

            var tooltip = new ArrayList<>(segment);
            tooltip.addAll(block);
            if (tooltip.isEmpty()) return;
            var font = Minecraft.getInstance().font;
            var maxWidth = tooltip.stream().mapToInt(font::width).max().orElse(0);
            var panelWidth = maxWidth + 12;
            var panelHeight = tooltip.size() * font.lineHeight + 10 + TOOLTIP_SEPARATOR;
            var tooltipX = Math.max(5, Math.min(width - panelWidth - 5, blockX + 12));
            // Panels taller than the preview grow over the header instead of losing their last lines.
            var tooltipY = Math.min(height - panelHeight - 5, Math.max(5, blockY - panelHeight - 8));
            graphics.nextStratum();
            graphics.fill(tooltipX, tooltipY, tooltipX + panelWidth, tooltipY + panelHeight, 0xE0101418);
            graphics.fill(tooltipX, tooltipY, tooltipX + panelWidth, tooltipY + 1, 0xFF9DB4C7);
            graphics.fill(tooltipX, tooltipY + panelHeight - 1, tooltipX + panelWidth, tooltipY + panelHeight, 0xFF9DB4C7);
            graphics.fill(tooltipX, tooltipY, tooltipX + 1, tooltipY + panelHeight, 0xFF9DB4C7);
            graphics.fill(tooltipX + panelWidth - 1, tooltipY, tooltipX + panelWidth, tooltipY + panelHeight, 0xFF9DB4C7);
            for (int index = 0; index < tooltip.size(); index++) {
                graphics.text(font, tooltip.get(index), tooltipX + 6,
                        tooltipY + 5 + index * font.lineHeight + (index >= segment.size() ? TOOLTIP_SEPARATOR : 0), 0xFFF2F6FA, false);
            }
            var separatorY = tooltipY + 5 + segment.size() * font.lineHeight + TOOLTIP_SEPARATOR / 2 - 1;
            graphics.fill(tooltipX + 6, separatorY, tooltipX + panelWidth - 6, separatorY + 1, 0xFF9DB4C7);
        }

        private BlockPos asBlockPos(Vec3i position) {

            return new BlockPos(position.getX(), position.getY(), position.getZ());
        }
    }
}
