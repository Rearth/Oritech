package rearth.oritech.spaceage.client.hologram;

import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import org.junit.jupiter.api.Test;
import rearth.oritech.spaceage.block.hologram.HoloSnapshot.Point;
import rearth.oritech.spaceage.client.hologram.HoloObjectGroups.Contact;
import rearth.oritech.spaceage.simulation.SpaceObjects.ObjectType;

import java.util.List;
import java.util.Set;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class HoloObjectGroupsTest {

    @Test
    void tightMixedClumpsKeepThreeDifferentKindsWhenPossible() {

        var groups = new HoloObjectGroups();
        var first = contact(1, ObjectType.ASTEROID, Blocks.STONE.defaultBlockState(), .01, 0);
        var second = contact(2, ObjectType.ASTEROID, Blocks.GRANITE.defaultBlockState(), .05, 0);
        var third = contact(3, ObjectType.ASTEROID, Blocks.STONE.defaultBlockState(), .08, 0);
        var craft = contact(4, ObjectType.CRAFT, null, .04, 0);
        var resource = contact(5, ObjectType.RESOURCE_BODY, Blocks.GOLD_BLOCK.defaultBlockState(), .06, 0);
        var nearby = contact(6, ObjectType.CRAFT, null, .24, 0);

        assertEquals(Set.of(second.id(), third.id()), groups.hidden(List.of(nearby, resource, second, first, craft, third), .16));
    }

    @Test
    void focusAndPinStayVisibleAndSpareSlotsFavorDifferentModels() {

        var groups = new HoloObjectGroups();
        var first = contact(1, ObjectType.CRAFT, Blocks.IRON_BLOCK.defaultBlockState(), 0, 0);
        var second = contact(2, ObjectType.CRAFT, Blocks.IRON_BLOCK.defaultBlockState(), .02, 0);
        var focused = contact(3, ObjectType.CRAFT, Blocks.IRON_BLOCK.defaultBlockState(), .04, 1);
        var alternate = contact(4, ObjectType.CRAFT, Blocks.COPPER_BLOCK.defaultBlockState(), .06, 0);
        var pinned = contact(5, ObjectType.CRAFT, Blocks.IRON_BLOCK.defaultBlockState(), .08, 2);

        assertEquals(Set.of(first.id(), second.id()), groups.hidden(List.of(first, second, focused, alternate, pinned), .16));
    }

    @Test
    void zoomingSeparatesCrowdsAndLooseChainsStayVisible() {

        var groups = new HoloObjectGroups();
        var contacts = List.of(contact(1, 0), contact(2, .03), contact(3, .06), contact(4, .09), contact(5, .12));
        assertEquals(Set.of(contacts.get(3).id(), contacts.get(4).id()), groups.hidden(contacts, .16));
        assertTrue(groups.hidden(List.of(contact(1, 0), contact(2, .1), contact(3, .2), contact(4, .3), contact(5, .4)), .16).isEmpty());
        assertTrue(groups.hidden(contacts.subList(0, 3), .16).isEmpty());
    }

    private static Contact contact(int id, double x) {

        return contact(id, ObjectType.ASTEROID, Blocks.STONE.defaultBlockState(), x, 0);
    }

    private static Contact contact(int id, ObjectType type, BlockState appearance, double x, int priority) {

        return new Contact(new UUID(0, id), type, appearance, new Point(x, 0), priority);
    }
}
