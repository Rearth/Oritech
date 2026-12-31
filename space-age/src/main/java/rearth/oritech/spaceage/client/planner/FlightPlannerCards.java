package rearth.oritech.spaceage.client.planner;

import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.network.chat.Component;
import rearth.oritech.api.screen.OritechSurface;
import rearth.oritech.api.screen.UIComponent;
import rearth.oritech.api.screen.widgets.LabelWidget;
import rearth.oritech.api.screen.widgets.ScrollWidget;
import rearth.oritech.api.screen.widgets.SurfaceWidget;
import rearth.oritech.spaceage.client.SpaceAgeButtons;
import rearth.oritech.spaceage.client.SpaceAgeClientRecipes;
import rearth.oritech.spaceage.client.starmap.StarMapLineRenderer;
import rearth.oritech.spaceage.simulation.SpaceSimulation;
import rearth.oritech.spaceage.simulation.flight.RocketFlightPlanRules;
import rearth.oritech.spaceage.simulation.rocket.ActiveRocketData;
import rearth.oritech.spaceage.recipe.RocketPayloadRecipe;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.UUID;

/**
 * Lays out branch rows, action cards and their connectors; edits remain owned by the screen.
 */
final class FlightPlannerCards {

    // Space reserved by each card, including its gap to the next card.
    private static final int NORMAL_CARD_WIDTH = 142;
    private static final int GENERATED_CARD_WIDTH = 98;
    private static final int BRANCH_CARD_WIDTH = 126;
    private static final int CARD_HEIGHT = 84;
    // Reads current labels and connects buttons to the screen's editing operations.
    private final RocketFlightPlannerScreen screen;

    FlightPlannerCards(RocketFlightPlannerScreen screen) {

        this.screen = screen;
    }

    private static int cardWidth(SpaceSimulation.FlightPlanAction action) {

        return action != null && action.isGenerated() ? GENERATED_CARD_WIDTH : NORMAL_CARD_WIDTH;
    }

    private static UIComponent blockedBorder(int x, int y, int width, int height, List<Component> reason) {

        return cardBorder(x, y, width, height, reason, 0xFFFF6565).withZIndex(3);
    }

    private static UIComponent cardBorder(int x, int y, int width, int height, List<Component> reason, int color) {

        return new UIComponent(x, y, width, height) {

            @Override
            protected void renderContent(GuiGraphicsExtractor graphics, int mouseX, int mouseY, float delta) {

                graphics.fill(x, y, x + width, y + 2, color);
                graphics.fill(x, y + height - 2, x + width, y + height, color);
                graphics.fill(x, y, x + 2, y + height, color);
                graphics.fill(x + width - 2, y, x + width, y + height, color);
            }
        }.withTooltip(reason).withZIndex(2);
    }

    // Drops straight down from the parent card, then bends smoothly into the branch card's left edge.
    static UIComponent branchConnector(int startX, int startY, int endX, int endY) {

        var lines = new ArrayList<StarMapLineRenderer.Line>();

        var dx = endX - startX;
        var bend = Math.min(endY - startY, dx * 1.6);
        var bendY = endY - bend;
        var color = 0xFFD58A32;
        lines.add(new StarMapLineRenderer.Line(startX, startY, startX, bendY, color, 2, true));

        var previousX = (double) startX;
        var previousY = bendY;
        for (var step = 1; step <= 12; step++) {
            var t = step / 12d;
            var u = 1 - t;
            // Cubic with a vertical start tangent and a horizontal end tangent.
            var x = u * u * u * startX + 3 * u * u * t * startX + 3 * u * t * t * (startX + dx * 0.3) + t * t * t * endX;
            var y = u * u * u * bendY + 3 * u * u * t * (endY - bend * 0.3) + 3 * u * t * t * endY + t * t * t * endY;
            lines.add(new StarMapLineRenderer.Line(previousX, previousY, x, y, color, 2, true));
            previousX = x;
            previousY = y;
        }

        var left = Math.min(startX, endX) - 2;
        var top = startY;
        return new UIComponent(left, top, Math.abs(dx) + 4, Math.max(1, endY - startY + 2)) {

            @Override
            protected void renderContent(GuiGraphicsExtractor graphics, int mouseX, int mouseY, float delta) {

                StarMapLineRenderer.submitConnected(graphics, lines, left, top, Math.abs(dx) + 4, Math.max(1, endY - startY + 2));
            }
        }.withZIndex(-1);
    }

    static UIComponent addonConnector(int lineX, int startY, int endY) {

        return new UIComponent(lineX - 1, startY, 2, Math.max(1, endY - startY)) {

            @Override
            protected void renderContent(GuiGraphicsExtractor graphics, int mouseX, int mouseY, float delta) {

                graphics.fill(lineX - 1, startY, lineX + 1, endY, 0xFFD58A32);
            }
        };
    }

    ScrollWidget build(ActiveRocketData rocket, int editorX, int editorY, int editorWidth, int editorHeight,
                       float scrollX, float scrollY) {

        var scroll = new ScrollWidget(editorX, editorY, editorWidth, editorHeight)
                .withVerticalScroll(true).withHorizontalScroll(true)
                .withScrollSpeed(24).withDragScrolling(true).withRenderCulling(4);

        var contentWidth = 8;

        var actionOwners = new HashMap<UUID, SpaceSimulation.FlightPlanBranch>();
        var displayXByAction = new HashMap<UUID, Integer>();
        screen.draftPlan().branches().forEach(branch -> branch.actions()
                .forEach(action -> actionOwners.put(action.id(), branch)));

        var rowByBranch = new HashMap<UUID, Integer>();
        var xByBranch = new HashMap<UUID, Integer>();
        var rowHeight = 132;
        var branchStartY = 5;

        // One row per branch. Its cards are placed from left to right.
        for (int row = 0; row < screen.draftPlan().branches().size(); row++) {
            var branch = screen.draftPlan().branches().get(row);
            rowByBranch.put(branch.id(), row);
            var rowY = branchStartY + row * rowHeight;
            var branchX = 5;

            // Branches start below the card which separated them.
            if (!branch.isRoot()) {
                var parent = actionOwners.get(branch.parentSeparationAction());
                var parentRow = parent == null ? Math.max(0, row - 1) : rowByBranch.getOrDefault(parent.id(), row - 1);
                int parentX = displayXByAction.getOrDefault(branch.parentSeparationAction(),
                        xByBranch.getOrDefault(parent == null ? null : parent.id(), 5) + BRANCH_CARD_WIDTH + 8);

                var parentAction = screen.findAction(branch.parentSeparationAction());
                var connectorX = parentX + cardWidth(parentAction) / 2;
                branchX = connectorX + 18;

                var guideY = branchStartY + parentRow * rowHeight
                        + (parentAction != null && parentAction.isGenerated() ? 68 : CARD_HEIGHT);
                scroll.addChild(FlightPlannerCards.branchConnector(connectorX, guideY, branchX + 1, rowY + 34));
            }
            xByBranch.put(branch.id(), branchX);

            Component branchName = branch.isRoot()
                    ? Component.translatable("screen.oritech_space_age.branch.root")
                    : Component.translatable("screen.oritech_space_age.branch.number", row + 1);

            var selectedBranch = branch.id().equals(screen.activeBranchId());
            var branchButton = SpaceAgeButtons.panel(branchX, rowY + 5, BRANCH_CARD_WIDTH, 58, Component.empty(),
                    ignored -> screen.selectBranch(branch.id()));
            branchButton.withDisabledSurface(OritechSurface.PANEL_PRESSED).withDisabledTextColor(LabelWidget.BRIGHT_TEXT).withTextShadow(true);
            branchButton.setActive(!selectedBranch);
            scroll.addChild(branchButton);

            var branchPath = screen.calculatedFlight().paths().stream()
                    .filter(path -> path.branchId().equals(branch.id())).findFirst().orElse(null);
            if (branchPath != null && branchPath.terminalState().isFailure()) {
                var reason = FlightPlannerLabels.blockedTooltip(branchPath, branchPath.terminalState());
                branchButton.withTooltip(reason);
                scroll.addChild(cardBorder(branchX, rowY + 5, BRANCH_CARD_WIDTH, 58, reason,
                        0xFF000000 | FlightPlannerLabels.terminalStyle(branchPath.terminalState()).getColor()));
            }

            screen.registerPowerTooltip(branchButton);

            var branchColor = selectedBranch ? LabelWidget.BRIGHT_TEXT : LabelWidget.DARK_TEXT;
            scroll.addChild(new LabelWidget(branchX + 7, rowY + 13, BRANCH_CARD_WIDTH - 14, branchName)
                    .withColor(branchColor).withShadow(selectedBranch));
            scroll.addChild(new LabelWidget(branchX + 7, rowY + 29, BRANCH_CARD_WIDTH - 14, 27,
                    branchSegments(branch, rocket)).withColor(branchColor).withWrap(true));

            var cursorX = branchX + BRANCH_CARD_WIDTH + 8;
            if (branch.isRoot()) {
                var completedIndex = 0;
                for (var action : screen.completedActions()) {
                    addCompletedCard(scroll, action, ++completedIndex, rocket, cursorX, rowY);
                    cursorX += NORMAL_CARD_WIDTH;
                }
            }

            for (int index = 0; index < branch.actions().size(); index++) {
                var action = branch.actions().get(index);
                displayXByAction.put(action.id(), cursorX);
                if (action.isGenerated()) {
                    addGeneratedCard(scroll, action, rocket, cursorX, rowY);
                    cursorX += GENERATED_CARD_WIDTH;
                } else {
                    addEditableCard(scroll, branch, action, index, rocket, cursorX, rowY);

                    if ((action.type() == SpaceSimulation.ActionType.NAVIGATE_TO
                            || action.type().stationKeeping())
                            && (!action.addons().isEmpty() || !screen.isReadOnly())) {
                        addNavigationAddonCard(scroll, branch, action, rocket, cursorX, rowY);
                    }

                    cursorX += NORMAL_CARD_WIDTH;
                }
            }

            // Show what the payload does, if the branch ends with an explosion.
            var explosion = screen.calculatedFlight().explosions().stream()
                    .filter(prediction -> prediction.branchId().equals(branch.id())).findFirst().orElse(null);
            var payload = explosion == null ? null : explosion.payload(SpaceAgeClientRecipes.payloads()).orElse(null);

            if (!screen.isReadOnly()) {
                var addActionX = cursorX + 2;
                var addButton = SpaceAgeButtons.orangePanel(addActionX, rowY + (payload == null ? 27 : 65),
                        payload == null ? 64 : 176, payload == null ? 32 : 18,
                        Component.translatable("screen.oritech_space_age.action.add"),
                        ignored -> screen.openAddActionMenu(branch.id(), addActionX, rowY + 61));
                addButton.setActive(screen.canAddStep(branch.id()));
                addButton.withTooltip(FlightPlannerLabels.endsCraft(branch, screen.calculatedFlight())
                        ? Component.translatable("screen.oritech_space_age.action.branch_ends") : screen.capacityText());
                scroll.addChild(addButton);
            }

            if (payload != null)
                addExplosionEffect(scroll, cursorX + 2, rowY + 4, payload.value(), explosion.earthAltitude());

            contentWidth = Math.max(contentWidth, cursorX + (payload == null ? 74 : 182));
        }

        scroll.setContentDimensions(contentWidth,
                Math.max(editorHeight - 8, branchStartY + screen.draftPlan().branches().size() * rowHeight));
        scroll.setScrollPosition(scrollX, scrollY);
        return scroll;
    }

    private Component branchSegments(SpaceSimulation.FlightPlanBranch branch, ActiveRocketData rocket) {

        Set<SpaceSimulation.SegmentRef> segments = screen.calculatedFlight().paths().stream()
                .filter(path -> path.branchId().equals(branch.id())).findFirst()
                .map(path -> path.samples().isEmpty() ? path.segments() : path.samples().getFirst().connectedSegments())
                .orElse(Set.of());

        if (segments.isEmpty()) return Component.translatable("screen.oritech_space_age.branch.no_segments");
        var names = segments.stream().map(segment -> screen.segmentName(segment, rocket)).sorted().toList();
        return Component.translatable("screen.oritech_space_age.branch.segments", String.join(", ", names));
    }

    private void addExplosionEffect(ScrollWidget scroll, int x, int y, RocketPayloadRecipe recipe, double altitude) {

        var tooltip = List.<Component>of(Component.translatable("screen.oritech_space_age.payload.effect_help", (int) Math.round(altitude),
                        (int) recipe.maxAltitude()),
                Component.translatable("jei.oritech_space_age.payload_instructions"));

        scroll.addChild(new SurfaceWidget(x, y, 176, 54, OritechSurface.PANEL_DARK).withTooltip(tooltip));
        scroll.addChild(new LabelWidget(x + 7, y + 6, 162,
                Component.translatable("screen.oritech_space_age.payload.effect_title")).withColor(0xFFE7AC58));
        scroll.addChild(new LabelWidget(x + 7, y + 21, 162, 20,
                Component.translatable("jei.oritech_space_age.payload_result",
                        Component.translatable("jei.oritech_space_age.payload_effect." + recipe.effect().getSerializedName()), recipe.durationTicks() / 20))
                .withColor(0xFF8CE1D7).withWrap(true));
    }

    private void addCompletedCard(ScrollWidget scroll, SpaceSimulation.FlightPlanAction action, int number,
                                  ActiveRocketData rocket, int x, int y) {

        scroll.addChild(new SurfaceWidget(x, y, NORMAL_CARD_WIDTH - 8, CARD_HEIGHT, OritechSurface.PANEL_DARK)
                .withTooltip(Component.translatable("screen.oritech_space_age.mission.completed_read_only")));
        scroll.addChild(new LabelWidget(x + 6, y + 7, NORMAL_CARD_WIDTH - 20, 22,
                Component.literal(number + ". ").append(FlightPlannerLabels.actionName(action.type()))).withColor(0xFF999999).withWrap(true));
        scroll.addChild(new LabelWidget(x + 6, y + 32, NORMAL_CARD_WIDTH - 20, 24,
                screen.actionParameter(action, rocket)).withColor(0xFF999999).withWrap(true));
        scroll.addChild(new LabelWidget(x + 6, y + 65, NORMAL_CARD_WIDTH - 20,
                Component.translatable("screen.oritech_space_age.mission.completed")).withColor(0xFF999999));
    }

    private void addGeneratedCard(ScrollWidget scroll, SpaceSimulation.FlightPlanAction action,
                                  ActiveRocketData rocket, int cursorX, int rowY) {

        var panel = new SurfaceWidget(cursorX, rowY + 13, GENERATED_CARD_WIDTH - 8, 54, OritechSurface.PANEL_DARK);

        var event = screen.calculatedFlight().boosterEvents().stream().filter(item -> item.id().equals(action.id())).findFirst().orElse(null);
        if (event != null)
            panel.withTooltip(Component.translatable("screen.oritech_space_age.mission.automatic_separation",
                    String.format(Locale.ROOT, "%.1f", event.timeSeconds())));
        scroll.addChild(panel);

        var label = new LabelWidget(cursorX + 5, rowY + 21, GENERATED_CARD_WIDTH - 18, 34,
                Component.translatable("screen.oritech_space_age.action.disconnect_booster",
                        screen.segmentName(action.segments().getFirst(), rocket)));
        label.withAlignment(LabelWidget.Alignment.CENTER).withWrap(true).withBrightColor();
        scroll.addChild(label);
    }

    private void addEditableCard(ScrollWidget scroll, SpaceSimulation.FlightPlanBranch branch,
                                 SpaceSimulation.FlightPlanAction action, int index,
                                 ActiveRocketData rocket, int cursorX, int rowY) {

        var card = SpaceAgeButtons.darkPanel(cursorX, rowY, NORMAL_CARD_WIDTH - 8, CARD_HEIGHT,
                Component.empty(), ignored -> {
                    if (!screen.isReadOnly()) screen.openActionEditor(action.id());
                });
        card.withTooltip(FlightPlannerLabels.actionTooltip(action.type()));

        screen.calculatedFlight().arrivalPredictions().stream().filter(a -> a.actionId().equals(action.id())).findFirst()
                .ifPresent(a -> FlightPlannerLabels.parachuteTooltip(a.parachutes()).forEach(card::addTooltipLine));

        if (action.type().stationKeeping()) {
            FlightPlannerLabels.stationKeepingDetails(FlightPlannerLabels.stationKeepingEstimate(screen.calculatedFlight(), action.id()))
                    .forEach(card::addTooltipLine);
            if (action.type() == SpaceSimulation.ActionType.MAINTAIN_POSITION) {
                card.addTooltipLine(FlightPlannerLabels.stationKeepingMode(action));
                card.addTooltipLine(FlightPlannerLabels.stationKeepingContinuation(action,
                        branch.actions().stream().skip(index + 1L).anyMatch(next -> !next.isGenerated())));
            }
        }

        if (action.type() == SpaceSimulation.ActionType.DECOUPLE
                && !action.targetId().equals(SpaceSimulation.FlightPlanAction.NO_TARGET)) {
            var asteroidPath = screen.calculatedFlight().asteroidPaths().stream()
                    .filter(path -> path.asteroidId().equals(action.targetId())).findFirst().orElse(null);
            if (asteroidPath != null) card.withTooltip(FlightPlannerLabels.releasedAsteroidTooltip(asteroidPath));
        }

        var scanEstimate = FlightPlannerLabels.scanEstimate(screen.calculatedFlight(), action.id());
        if (action.type() == SpaceSimulation.ActionType.SCAN) {
            FlightPlannerLabels.scanEnergyTooltip(scanEstimate).forEach(card::addTooltipLine);
        }

        if (screen.isReadOnly())
            card.addTooltipLine(Component.translatable("screen.oritech_space_age.mission.accepted_read_only"));

        // Problems of the whole branch are shown on each of its cards.
        var issues = screen.computerIssues().stream().filter(issue -> issue.branchId().equals(branch.id())
                && (issue.actionId().equals(action.id()) || issue.actionId().equals(SpaceSimulation.FlightPlanAction.NO_TARGET))).toList();
        issues.forEach(issue -> issue.lines().forEach(card::addTooltipLine));

        scroll.addChild(card);

        if (!issues.isEmpty()) {
            var tooltip = new ArrayList<Component>();
            issues.forEach(issue -> tooltip.addAll(issue.lines()));
            tooltip.addAll(screen.navigationContext(action.id()));
            scroll.addChild(blockedBorder(cursorX, rowY, NORMAL_CARD_WIDTH - 8, CARD_HEIGHT, tooltip));
        }

        if (screen.isCurrentAction(action.id())) {
            scroll.addChild(cardBorder(cursorX, rowY, NORMAL_CARD_WIDTH - 8, CARD_HEIGHT,
                    currentActionTooltip(card.getTooltip(), screen.currentActionLabel()), 0xFF5AD6EB));
            var progress = new LabelWidget(cursorX + (screen.isReadOnly() ? 6 : 83), rowY + 65,
                    screen.isReadOnly() ? 115 : 29, screen.currentActionLabel()).withColor(0xFF5AD6EB);
            screen.registerCurrentActionLabel(progress);
            scroll.addChild(progress);
        }

        // Mark the card where the flight fails.
        var blockedPath = screen.calculatedFlight().paths().stream()
                .filter(path -> path.branchId().equals(branch.id()) && path.terminalState().isFailure())
                .filter(path -> path.actionMoments().stream().anyMatch(moment -> moment.actionId().equals(action.id())
                        && (!moment.completed() || path.actionMoments().getLast().equals(moment))))
                .findFirst().orElse(null);
        if (blockedPath != null) {
            var reason = screen.navigationProblem(action.id(), blockedPath.terminalState());
            reason.forEach(card::addTooltipLine);
            scroll.addChild(cardBorder(cursorX, rowY, NORMAL_CARD_WIDTH - 8, CARD_HEIGHT, action.type() == SpaceSimulation.ActionType.SCAN
                    ? card.getTooltip() : reason, 0xFF000000 | FlightPlannerLabels.terminalStyle(blockedPath.terminalState()).getColor()));
        }

        var textColor = LabelWidget.BRIGHT_TEXT;
        scroll.addChild(new LabelWidget(cursorX + 6, rowY + 7, NORMAL_CARD_WIDTH - 20,
                Component.literal((index + 1 + (branch.isRoot() ? screen.completedActions().size() : 0)) + ". ").append(FlightPlannerLabels.actionName(action.type())))
                .withColor(textColor).withShadow(true));

        Component parameter = action.type() == SpaceSimulation.ActionType.MAINTAIN_POSITION
                ? FlightPlannerLabels.stationKeepingMode(action) : screen.actionParameter(action, rocket);
        if (action.type() == SpaceSimulation.ActionType.DECOUPLE && action.segments().size() == 2
                && action.targetId().equals(SpaceSimulation.FlightPlanAction.NO_TARGET)) {
            parameter = Component.translatable("screen.oritech_space_age.action.decouple_connection",
                    screen.segmentName(action.segments().get(0), rocket),
                    screen.segmentName(action.segments().get(1), rocket));
        }

        scroll.addChild(new LabelWidget(cursorX + 6, rowY + 23, NORMAL_CARD_WIDTH - 20, 20,
                parameter).withColor(textColor).withWrap(true));

        if (action.type() == SpaceSimulation.ActionType.NAVIGATE_TO) {
            var details = Component.empty().append(screen.actionOrbit(action)).append(" · ")
                    .append(FlightPlannerLabels.actionVelocity(action));
            scroll.addChild(new LabelWidget(cursorX + 6, rowY + 45, NORMAL_CARD_WIDTH - 20, 18, details)
                    .withBrightColor().withWrap(true));
        } else if (action.type() == SpaceSimulation.ActionType.SCAN) {
            scroll.addChild(new LabelWidget(cursorX + 6, rowY + 45, NORMAL_CARD_WIDTH - 20, 18,
                    FlightPlannerLabels.scanEnergyLabel(scanEstimate)).withBrightColor().withWrap(true)
                    .withTooltip(FlightPlannerLabels.scanEnergyTooltip(scanEstimate)));
        } else if (action.type().stationKeeping()) {
            scroll.addChild(new LabelWidget(cursorX + 6, rowY + 45, NORMAL_CARD_WIDTH - 20, 18,
                    stationKeepingEstimate(action)).withBrightColor().withWrap(true));
        } else if (action.type() == SpaceSimulation.ActionType.DECOUPLE && action.segments().size() == 2
                && action.targetId().equals(SpaceSimulation.FlightPlanAction.NO_TARGET)) {
            scroll.addChild(new LabelWidget(cursorX + 6, rowY + 45, NORMAL_CARD_WIDTH - 20, 18,
                    Component.translatable("screen.oritech_space_age.action.decouple_branches",
                            screen.segmentName(action.segments().get(0), rocket),
                            screen.segmentName(action.segments().get(1), rocket)))
                    .withBrightColor().withWrap(true));
        }

        if (screen.isReadOnly()) return;

        var editable = branch.actions().stream().filter(item -> !item.isGenerated()).toList();
        var editableIndex = editable.indexOf(action);

        var earlier = SpaceAgeButtons.panel(cursorX + 5, rowY + 65, 35, 14, Component.literal("←"),
                ignored -> screen.moveAction(branch.id(), index, -1, rocket));
        earlier.setActive(editableIndex > 0);
        earlier.setZIndex(1);
        scroll.addChild(earlier.withTooltip(Component.translatable("screen.oritech_space_age.action.move_earlier")));

        var later = SpaceAgeButtons.panel(cursorX + 43, rowY + 65, 35, 14, Component.literal("→"),
                ignored -> screen.moveAction(branch.id(), index, 1, rocket));
        later.setActive(editableIndex >= 0 && editableIndex < editable.size() - 1);
        later.setZIndex(1);
        scroll.addChild(later.withTooltip(Component.translatable("screen.oritech_space_age.action.move_later")));

        var remove = SpaceAgeButtons.panel(cursorX + 113, rowY + 65, 16, 14, Component.literal("×"),
                ignored -> screen.removeAction(branch.id(), index, rocket));
        remove.setZIndex(1);
        scroll.addChild(remove.withTooltip(Component.translatable("screen.oritech_space_age.action.remove")));
    }

    private Component stationKeepingEstimate(SpaceSimulation.FlightPlanAction action) {

        return FlightPlannerLabels.stationKeepingDuration(
                FlightPlannerLabels.stationKeepingEstimate(screen.calculatedFlight(), action.id()));
    }

    private void addNavigationAddonCard(ScrollWidget scroll, SpaceSimulation.FlightPlanBranch branch,
                                        SpaceSimulation.FlightPlanAction action, ActiveRocketData rocket,
                                        int cursorX, int rowY) {

        scroll.addChild(addonConnector(cursorX + 66, rowY + CARD_HEIGHT, rowY + 89));

        if (action.addons().isEmpty()) {
            var button = SpaceAgeButtons.orangePanel(cursorX + 18, rowY + 89, 96, 20,
                    Component.translatable("screen.oritech_space_age.action.add_abort"),
                    ignored -> screen.addNavigationAddon(branch.id(), action.id(), rocket));
            var available = screen.canAddNavigationAddon(branch, action);
            button.setActive(available);
            button.withTooltip(Component.translatable(available
                    ? "screen.oritech_space_age.action.add_abort_tooltip"
                    : "screen.oritech_space_age.validation.computer_required"));
            scroll.addChild(button);
            return;
        }

        var addon = action.addons().getFirst();

        if (screen.isReadOnly()) {
            scroll.addChild(new SurfaceWidget(cursorX + 5, rowY + 89, 125, 20, OritechSurface.PANEL_DARK)
                    .withTooltip(FlightPlannerLabels.addonTooltip(addon.type())));
            scroll.addChild(new LabelWidget(cursorX + 10, rowY + 95, 115,
                    FlightPlannerLabels.addonSummary(addon)).withColor(0xFFBBBBBB));
            return;
        }

        var tooltip = new ArrayList<>(FlightPlannerLabels.addonTooltip(addon.type()));
        var moment = screen.calculatedFlight().navigationAborts().stream()
                .filter(item -> item.addonId().equals(addon.id())).findFirst().orElse(null);
        if (moment != null) tooltip.add(Component.translatable(
                "screen.oritech_space_age.action.condition_reached",
                FlightPlannerLabels.formatAddonValue(addon.type(), moment.actualValue())));

        scroll.addChild(SpaceAgeButtons.darkPanel(cursorX + 5, rowY + 89, 106, 20,
                        FlightPlannerLabels.addonSummary(addon), ignored -> screen.openAddonEditor(action.id()))
                .withTooltip(tooltip));

        scroll.addChild(SpaceAgeButtons.darkPanel(cursorX + 114, rowY + 89, 16, 20,
                        Component.literal("×"), ignored -> screen.removeNavigationAddon(branch.id(), action.id(), rocket))
                .withTooltip(Component.translatable("screen.oritech_space_age.action.remove_condition")));
    }

    private List<Component> currentActionTooltip(List<Component> tooltip, Component progress) {

        var result = new ArrayList<>(tooltip);
        result.add(Component.translatable("screen.oritech_space_age.mission.executing", progress));
        return result;
    }

}
