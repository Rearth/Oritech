package rearth.oritech.spaceage.client.hologram;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.network.chat.Component;
import rearth.oritech.spaceage.client.starmap.SpacecraftIcon;
import rearth.oritech.api.screen.UIComponent;
import rearth.oritech.api.screen.widgets.BlockWidget;
import rearth.oritech.spaceage.client.starmap.StarMapLineRenderer;
import rearth.oritech.spaceage.client.starmap.StarMapLineRenderer.Line;
import rearth.oritech.spaceage.simulation.SpaceSimulation.OrbitBand;
import rearth.oritech.spaceage.simulation.flight.RocketFlightPlanRules;
import rearth.oritech.spaceage.simulation.survey.SurveyRules;
import rearth.oritech.spaceage.block.hologram.HoloSettings;
import rearth.oritech.spaceage.block.hologram.HoloSnapshot;
import rearth.oritech.spaceage.block.hologram.HoloSnapshot.Point;
import rearth.oritech.spaceage.block.hologram.HoloView;
import rearth.oritech.spaceage.block.hologram.HoloView.Frame;
import rearth.oritech.spaceage.client.hologram.HoloObjectGroups.Contact;
import rearth.oritech.spaceage.simulation.SpaceObjects.ObjectType;

import java.util.List;
import java.util.Map;
import java.util.HashMap;
import java.util.ArrayList;
import java.util.UUID;
import java.util.Locale;
import java.util.function.Consumer;
import java.util.function.Supplier;

/**
 * Top-down inspection preview. Panning/zooming picks a fixed projection area.
 */
final class HoloPreview extends UIComponent {

    private final Supplier<HoloSnapshot> snapshot;
    private final Supplier<HoloSettings> settings;
    private final Consumer<Frame> pick;
    private final HoloObjectGroups groups = new HoloObjectGroups();
    private final Map<UUID, BlockWidget> models = new HashMap<>();
    private Frame frame;
    private boolean dragging;
    private Component hovered;

    HoloPreview(int x, int y, int width, int height, Supplier<HoloSnapshot> snapshot,
                Supplier<HoloSettings> settings, Consumer<Frame> pick) {

        super(x, y, width, height);
        this.snapshot = snapshot;
        this.settings = settings;
        this.pick = pick;
    }

    private Point project(double px, double py) {

        var scale = Math.min(width, height) / frame.coverage();
        return new Point(x + width / 2d + (px - frame.x()) * scale, y + height / 2d + (py - frame.y()) * scale);
    }

    @Override
    protected void renderContent(GuiGraphicsExtractor graphics, int mouseX, int mouseY, float delta) {

        var data = snapshot.get();
        var s = settings.get();
        var configured = new HoloSnapshot(s, data.surface(), data.objects(), data.craft(), data.categories(), data.tick(), data.speed(), data.facing(), data.status());
        frame = HoloView.frame(configured, frame);
        graphics.fill(x, y, x + width, y + height, 0xFF0B1824);
        graphics.enableScissor(x, y, x + width, y + height);
        for (int gx = x; gx < x + width; gx += 20) graphics.fill(gx, y, gx + 1, y + height, 0x203A97AC);
        for (int gy = y; gy < y + height; gy += 20) graphics.fill(x, gy, x + width, gy + 1, 0x203A97AC);
        hovered = null;
        var contacts = new HashMap<UUID, Contact>();
        if (s.shows(HoloSettings.BODIES)) {
            for (var object : data.objects()) {
                if (object.type() == ObjectType.SURVEY_REGION || object.type() == ObjectType.CRAFT || object.type() == ObjectType.WAYPOINT)
                    continue;
                var pos = project(object.x(), object.y());
                if (inside(pos))
                    contacts.put(object.id(), new Contact(object.id(), object.type(), HoloRenderer.block(object), pos, 0));
            }
        }
        for (var craft : data.craft()) {
            var selected = HoloView.selected(s, craft);
            if (!selected && !s.shows(HoloSettings.OTHER_CRAFT)) continue;
            var mapped = craft.destroyed() ? HoloView.surfacePosition(new Point(craft.x(), craft.y()), frame, configured)
                    : new HoloPath(craft, configured, frame).position(craft.flightTime(), craft.x(), craft.y());
            var pos = project(mapped.x(), mapped.y());
            contacts.put(craft.id(), new Contact(craft.id(), ObjectType.CRAFT,
                    craft.destroyed() ? null : SpacecraftIcon.block(craft.model()), pos, selected && s.mode().equals("craft") ? 1 : 0));
        }
        var planeSize = Math.max(.1, Math.min(data.surface().width(), data.surface().depth()) - .5);
        var groupRadius = Math.min(8, HoloObjectGroups.RADIUS * s.markerSize() * Math.min(width, height) / planeSize);
        var hidden = groups.hidden(contacts.values().stream().filter(contact -> inside(contact.point())).toList(), groupRadius);
        var lines = new ArrayList<Line>();
        for (var craft : data.craft()) {
            if (!HoloView.showsTrajectory(s, craft)) continue;
            var route = new HoloPath(craft, configured, frame);
            for (var leg : craft.journey()) {
                var points = route.journey(leg);
                for (int i = 1; i < points.size(); i++)
                    line(lines, points.get(i - 1).x(), points.get(i - 1).y(), points.get(i).x(), points.get(i).y(), 0xAA739CAD);
            }
            var points = route.active();
            for (int i = 1; i < points.size(); i++)
                line(lines, points.get(i - 1).x(), points.get(i - 1).y(), points.get(i).x(), points.get(i).y(), craft.destroyed() ? 0x997F6565 : 0xFF5CC9EF);
        }
        for (var object : data.objects()) {
            if (!s.shows(HoloSettings.ORBITS) || object.type() == ObjectType.SURVEY_REGION || object.type() == ObjectType.ASTEROID)
                continue;
            for (var orbit : RocketFlightPlanRules.availableOrbits(object.type())) {
                if (orbit == OrbitBand.SURFACE) continue;
                var radius = SurveyRules.orbitRadius(object, orbit);
                if (radius * Math.min(width, height) / frame.coverage() < 3) continue;
                for (int i = 0; i < 48; i++) {
                    var a = i * Math.PI / 24;
                    var b = (i + 1) * Math.PI / 24;
                    line(lines, object.x() + Math.cos(a) * radius, object.y() + Math.sin(a) * radius,
                            object.x() + Math.cos(b) * radius, object.y() + Math.sin(b) * radius, 0x885A8D9E);
                }
            }
        }
        StarMapLineRenderer.submitConnected(graphics, lines, x, y, width, height);
        for (var object : data.objects()) {
            if (hidden.contains(object.id())) continue;
            if (object.type() == ObjectType.SURVEY_REGION) {
                var pos = project(object.x(), object.y());
                if (s.shows(HoloSettings.SURVEYS) && inside(pos))
                    graphics.fill((int) pos.x() - 2, (int) pos.y() - 2, (int) pos.x() + 2, (int) pos.y() + 2, 0x55758D9B);
                continue;
            }
            var contact = contacts.get(object.id());
            if (contact == null) continue;
            var pos = contact.point();
            var size = (float) Math.clamp(HoloView.modelDiameter(object, frame, configured)
                    * Math.min(width, height) / Math.max(1, Math.min(data.surface().width(), data.surface().depth())), 8, 48);
            var widget = models.computeIfAbsent(object.id(), ignored -> {
                var result = new BlockWidget(0, 0, 64, contact.appearance()).withScale(object.type() == ObjectType.ASTEROID ? 1 : .5f);
                if (object.type() != ObjectType.EARTH && object.type() != ObjectType.SUN) result.withCachedRendering();
                return result;
            });
            graphics.pose().pushMatrix();
            graphics.pose().translate((float) pos.x() - size / 2, (float) pos.y() - size / 2);
            graphics.pose().scale(size / 64, size / 64);
            widget.render(graphics, 0, 0, delta);
            graphics.pose().popMatrix();
            if (Math.hypot(mouseX - pos.x(), mouseY - pos.y()) < 8)
                hovered = object.name().isBlank() ? Component.translatable("screen.oritech_space_age.object." + object.type().name().toLowerCase(Locale.ROOT)) : Component.literal(object.name());
        }
        for (var craft : data.craft()) {
            var contact = contacts.get(craft.id());
            if (contact == null || hidden.contains(craft.id())) continue;
            var pos = contact.point();
            if (craft.destroyed()) {
                for (int offset = -3; offset <= 3; offset++) {
                    graphics.fill((int) pos.x() + offset, (int) pos.y() + offset, (int) pos.x() + offset + 1, (int) pos.y() + offset + 1, 0xFFDF7973);
                    graphics.fill((int) pos.x() + offset, (int) pos.y() - offset, (int) pos.x() + offset + 1, (int) pos.y() - offset + 1, 0xFFDF7973);
                }
            } else {
                SpacecraftIcon.draw(graphics, pos.x(), pos.y(), new SpacecraftIcon.Pose(craft.model(), craft.headingAngle()), 1);
            }
            if (Math.hypot(mouseX - pos.x(), mouseY - pos.y()) < 8) hovered = Component.literal(craft.name());
        }
        graphics.disableScissor();
        graphics.text(Minecraft.getInstance().font, HoloControllerScreen.text("extent", Math.round(frame.coverage())), x + 5, y + height - 12, 0xFF9FD9E9, false);
    }

    private boolean inside(Point pos) {

        return pos.x() >= x && pos.x() <= x + width && pos.y() >= y && pos.y() <= y + height;
    }

    private void line(List<Line> lines, double ax, double ay, double bx, double by, int color) {

        var a = project(ax, ay);
        var b = project(bx, by);
        lines.add(new Line(a.x(), a.y(), b.x(), b.y(), color, .8f, true));
    }

    @Override
    public boolean handleClick(double mouseX, double mouseY, int button) {

        dragging = button == 0 && isMouseOver(mouseX, mouseY);
        return dragging;
    }

    @Override
    public boolean handleDrag(double mouseX, double mouseY, double dx, double dy, int button) {

        if (!dragging || frame == null) return false;
        var scale = Math.min(width, height) / frame.coverage();
        frame = new Frame(frame.x() - dx / scale, frame.y() - dy / scale, frame.coverage());
        pick.accept(frame);
        return true;
    }

    @Override
    public boolean handleMouseRelease(double mouseX, double mouseY, int button) {

        dragging = false;
        return true;
    }

    @Override
    public boolean handleMouseScroll(double mouseX, double mouseY, double amount) {

        if (!isMouseOver(mouseX, mouseY) || frame == null) return false;
        var scale = Math.min(width, height) / frame.coverage();
        var px = frame.x() + (mouseX - x - width / 2d) / scale;
        var py = frame.y() + (mouseY - y - height / 2d) / scale;
        var coverage = Math.clamp(frame.coverage() * Math.pow(1.2, -amount), 100, 100_000_000);
        var ratio = coverage / frame.coverage();
        frame = new Frame(px + (frame.x() - px) * ratio, py + (frame.y() - py) * ratio, coverage);
        pick.accept(frame);
        return true;
    }

    @Override
    public boolean hasTooltip() {

        return hovered != null;
    }

    @Override
    public List<Component> getTooltip() {

        return hovered == null ? List.of() : List.of(hovered);
    }
}
