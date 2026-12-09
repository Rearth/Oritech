package rearth.oritech.spaceage.block.hologram;

import com.mojang.serialization.JsonOps;
import net.minecraft.core.BlockPos;
import org.junit.jupiter.api.Test;
import rearth.oritech.spaceage.block.hologram.HoloSettings.Trajectories;
import rearth.oritech.spaceage.block.hologram.HoloSnapshot.Craft;
import rearth.oritech.spaceage.block.hologram.HoloSnapshot.Point;
import rearth.oritech.spaceage.block.hologram.HoloView.Frame;
import rearth.oritech.spaceage.simulation.FleetCategories;
import rearth.oritech.spaceage.simulation.mission.MissionJourney;
import rearth.oritech.spaceage.simulation.mission.MissionJourney.Leg;

import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class HoloViewTest {

    private static HoloSettings settings(String mode, String framing) {

        var json = HoloSettings.CODEC.encodeStart(JsonOps.INSTANCE, HoloSettings.DEFAULT).getOrThrow().getAsJsonObject();
        json.addProperty("mode", mode);
        json.addProperty("framing", framing);
        return HoloSettings.CODEC.parse(JsonOps.INSTANCE, json).getOrThrow();
    }

    private static HoloSnapshot snapshot(HoloSettings settings, List<Craft> craft) {

        return new HoloSnapshot(settings, new HoloSurface(BlockPos.ZERO, 8, 4), List.of(), craft,
                FleetCategories.Saved.EMPTY, 0, 1, 0, "ready");
    }

    @Test
    void irregularPadsUseAnExactSolidRectangleWithoutFillingHoles() {

        var panels = new HashSet<BlockPos>();
        for (int x = 0; x < 6; x++) {
            for (int z = 0; z < 4; z++) panels.add(new BlockPos(x, 5, z));
        }
        panels.remove(new BlockPos(5, 5, 3));
        panels.add(new BlockPos(-1, 5, 0));
        var surface = HoloSurface.largestRectangle(panels);
        assertEquals(20, surface.width() * surface.depth());
        for (int x = 0; x < surface.width(); x++) {
            for (int z = 0; z < surface.depth(); z++) assertTrue(panels.contains(surface.origin().offset(x, 0, z)));
        }
        assertEquals(HoloSurface.EMPTY, HoloSurface.largestRectangle(Set.of()));
    }

    @Test
    void categoryFilteringAutoFitLimitsAndEmptyTrackingAreStable() {

        var one = new Craft(UUID.randomUUID(), "Tug", "uncategorized", 1_000, 2_000, 0, 0, UUID.randomUUID(), true, "ready", List.of());
        var other = new Craft(UUID.randomUUID(), "Relay", "other", 100_000_000, 0, 0, 0, UUID.randomUUID(), true, "ready", List.of());
        var s = settings("category", "fit");
        assertTrue(HoloView.selected(s, one));
        assertFalse(HoloView.selected(s, other));
        var frame = HoloView.frame(snapshot(s, List.of(one, other)), null);
        assertEquals(1_000, frame.x());
        assertEquals(2_000, frame.y());
        assertEquals(s.minimum(), frame.coverage());
        assertEquals(frame, HoloView.frame(snapshot(s, List.of()), frame));
        var shrunk = new Frame(0, 0, 1_000_000).towards(new Frame(0, 0, 20_000), .1, 1.2);
        var expanded = new Frame(0, 0, 20_000).towards(new Frame(0, 0, 1_000_000), .1, 1.2);
        assertTrue(expanded.coverage() - 20_000 > 1_000_000 - shrunk.coverage());
    }

    @Test
    void journeyFramingIncludesPastAndFutureLegsBeyondTheActivePath() {

        var craft = new Craft(UUID.randomUUID(), "Tug", "uncategorized", 0, 0, 0, 0, UUID.randomUUID(), true, "ready", List.of(),
                List.of(new Leg(UUID.randomUUID(),
                        List.of(new MissionJourney.Point(-1_000_000, 0),
                                new MissionJourney.Point(1_000_000, 0)))));
        var snapshot = snapshot(settings("category", "journey"), List.of(craft));
        assertEquals(0, HoloView.frame(snapshot, null).x());
        assertTrue(HoloView.frame(snapshot, null).coverage() > 2_000_000);
        assertEquals(snapshot, HoloSnapshot.CODEC.parse(JsonOps.INSTANCE,
                HoloSnapshot.CODEC.encodeStart(JsonOps.INSTANCE, snapshot).getOrThrow()).getOrThrow());
    }

    @Test
    void framingOptionsAndNormalizationMatchTheView() {

        assertEquals(List.of("fixed"), settings("area", "follow").framingOptions());
        assertEquals("fixed", settings("area", "follow").normalized().framing());
        assertEquals(List.of("fixed", "fit", "journey"), settings("category", "fit").framingOptions());
        assertEquals("fixed", settings("category", "follow").normalized().framing());
        assertEquals(List.of("fixed", "follow", "journey"), settings("craft", "follow").framingOptions());
        assertEquals("follow", settings("craft", "local").normalized().framing());
    }

    @Test
    void trajectoryLoadingAndVisibilityRespectTheSelectedView() {

        var s = settings("craft", "follow");
        var chosen = new Craft(s.craft(), "Tug", "uncategorized", 0, 0, 0, 0, UUID.randomUUID(), true, "ready", List.of());
        var other = new Craft(UUID.randomUUID(), "Relay", "other", 0, 0, 0, 0, UUID.randomUUID(), true, "ready", List.of());
        var json = HoloSettings.CODEC.encodeStart(JsonOps.INSTANCE, s).getOrThrow().getAsJsonObject();
        assertEquals(List.of(Trajectories.ON, Trajectories.OFF, Trajectories.SELECTED_CRAFT, Trajectories.HIDE_INACTIVE), s.trajectoryOptions());
        assertTrue(HoloView.showsTrajectory(s, chosen));
        assertTrue(HoloView.showsTrajectory(s, other));

        json.addProperty("layers", s.layersWithTrajectories(Trajectories.ON) & ~HoloSettings.OTHER_CRAFT);
        var withoutOtherCraft = HoloSettings.CODEC.parse(JsonOps.INSTANCE, json).getOrThrow().normalized();
        assertFalse(HoloView.showsTrajectory(withoutOtherCraft, other));

        json.addProperty("layers", s.layersWithTrajectories(Trajectories.OFF));
        var off = HoloSettings.CODEC.parse(JsonOps.INSTANCE, json).getOrThrow().normalized();
        assertFalse(HoloView.showsTrajectory(off, chosen));
        assertFalse(HoloView.showsTrajectory(off, other));

        json.addProperty("layers", s.layersWithTrajectories(Trajectories.SELECTED_CRAFT));
        var selected = HoloSettings.CODEC.parse(JsonOps.INSTANCE, json).getOrThrow().normalized();
        assertEquals(Trajectories.SELECTED_CRAFT, selected.trajectories());
        assertTrue(HoloView.showsTrajectory(selected, chosen));
        assertFalse(HoloView.showsTrajectory(selected, other));

        json.addProperty("mode", "category");
        var category = HoloSettings.CODEC.parse(JsonOps.INSTANCE, json).getOrThrow().normalized();
        assertEquals(List.of(Trajectories.ON, Trajectories.OFF, Trajectories.HIDE_INACTIVE), category.trajectoryOptions());
        assertEquals(s.layers(), category.layers());
        assertTrue(HoloView.showsTrajectory(category, chosen));
        assertFalse(HoloView.showsTrajectory(category, other));

        var movingChosen = new Craft(chosen.id(), chosen.name(), chosen.category(), 0, 0, 0, -10, chosen.target(), true, "ready", List.of());
        var movingOther = new Craft(other.id(), other.name(), other.category(), 0, 0, 10, 0, other.target(), true, "ready", List.of());
        json.addProperty("layers", s.layersWithTrajectories(Trajectories.HIDE_INACTIVE));
        category = HoloSettings.CODEC.parse(JsonOps.INSTANCE, json).getOrThrow().normalized();
        assertEquals(Trajectories.HIDE_INACTIVE, category.trajectories());
        assertFalse(HoloView.showsTrajectory(category, chosen));
        assertTrue(HoloView.showsTrajectory(category, movingChosen));
        assertFalse(HoloView.showsTrajectory(category, movingOther));

        json.addProperty("mode", "area");
        var area = HoloSettings.CODEC.parse(JsonOps.INSTANCE, json).getOrThrow().normalized();
        assertTrue(area.trajectoryOptions().contains(Trajectories.HIDE_INACTIVE));
        assertFalse(HoloView.showsTrajectory(area, other));
        assertTrue(HoloView.showsTrajectory(area, movingOther));

        json.addProperty("mode", "craft");
        var focused = HoloSettings.CODEC.parse(JsonOps.INSTANCE, json).getOrThrow().normalized();
        assertFalse(HoloView.showsTrajectory(focused, chosen));
        assertTrue(HoloView.showsTrajectory(focused, movingChosen));
        assertTrue(HoloView.showsTrajectory(focused, movingOther));

        json.addProperty("layers", focused.layers() & ~HoloSettings.OTHER_CRAFT);
        var focusedOnly = HoloSettings.CODEC.parse(JsonOps.INSTANCE, json).getOrThrow().normalized();
        assertTrue(HoloView.showsTrajectory(focusedOnly, movingChosen));
        assertFalse(HoloView.showsTrajectory(focusedOnly, movingOther));
    }

    @Test
    void clippingKeepsCrossingPathsAndRejectsOutsideSegments() {

        var surface = new HoloSurface(BlockPos.ZERO, 8, 4);
        var clipped = HoloView.clip(new Point(-100, 2), new Point(100, 2), surface);
        assertEquals(2, clipped.size());
        assertEquals(.08, clipped.getFirst().x(), 1e-6);
        assertEquals(7.92, clipped.getLast().x(), 1e-6);
        assertTrue(HoloView.clip(new Point(-3, -2), new Point(10, -2), surface).isEmpty());
        assertFalse(HoloView.inside(new Point(-1, 2), surface));
    }

}
