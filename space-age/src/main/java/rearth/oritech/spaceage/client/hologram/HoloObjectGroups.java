package rearth.oritech.spaceage.client.hologram;

import net.minecraft.world.level.block.state.BlockState;
import rearth.oritech.spaceage.block.hologram.HoloSnapshot.Point;
import rearth.oritech.spaceage.simulation.SpaceObjects.ObjectType;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;

/**
 * Limit overlapping hologram markers in projected space.
 */
final class HoloObjectGroups {

    static final double RADIUS = .16;
    private static final int LIMIT = 3;
    private static final Comparator<Contact> POSITION = Comparator.comparingDouble((Contact contact) -> contact.point().x())
            .thenComparingDouble(contact -> contact.point().y()).thenComparing(Contact::id);
    private static final Comparator<Contact> PREFERENCE = Comparator.comparingInt(Contact::priority).reversed().thenComparing(Contact::id);
    private Set<UUID> previousHidden = Set.of();

    private static Set<UUID> representatives(List<Contact> nearby) {

        nearby.sort(PREFERENCE);
        var kept = new HashSet<UUID>();
        var kinds = new HashSet<ObjectType>();
        var appearances = new HashSet<BlockState>();
        for (var contact : nearby) {
            if (contact.priority() == 0) break;
            kept.add(contact.id());
            kinds.add(contact.type());
            appearances.add(contact.appearance());
            if (kept.size() == LIMIT) return kept;
        }
        for (var contact : nearby) {
            if (!kinds.add(contact.type())) continue;
            kept.add(contact.id());
            appearances.add(contact.appearance());
            if (kept.size() == LIMIT) return kept;
        }
        for (var contact : nearby) {
            if (!appearances.add(contact.appearance())) continue;
            kept.add(contact.id());
            if (kept.size() == LIMIT) return kept;
        }
        for (var contact : nearby) {
            kept.add(contact.id());
            if (kept.size() == LIMIT) break;
        }
        return kept;
    }

    Set<UUID> hidden(List<Contact> contacts, double radius) {

        if (contacts.size() <= LIMIT) {
            previousHidden = Set.of();
            return previousHidden;
        }
        var ordered = contacts.stream().sorted(POSITION).toList();
        var grouped = new HashSet<UUID>();
        var hidden = new HashSet<UUID>();
        var nearby = new ArrayList<Contact>();
        // Give hidden markers a little extra room when separating to avoid flicker at the boundary.
        var releaseRadius = radius * 1.2;
        for (int i = 0; i < ordered.size(); i++) {
            var anchor = ordered.get(i);
            if (grouped.contains(anchor.id())) continue;
            nearby.clear();
            nearby.add(anchor);
            for (int j = i + 1; j < ordered.size(); j++) {
                var other = ordered.get(j);
                var dx = other.point().x() - anchor.point().x();
                if (dx > releaseRadius) break;
                var dy = other.point().y() - anchor.point().y();
                var distance = previousHidden.contains(anchor.id()) || previousHidden.contains(other.id()) ? releaseRadius : radius;
                if (dx * dx + dy * dy <= distance * distance && !grouped.contains(other.id())) nearby.add(other);
            }
            if (nearby.size() <= LIMIT) continue;
            var kept = representatives(nearby);
            for (var contact : nearby) {
                grouped.add(contact.id());
                if (!kept.contains(contact.id())) hidden.add(contact.id());
            }
        }
        previousHidden = hidden;
        return hidden;
    }

    record Contact(UUID id, ObjectType type, BlockState appearance, Point point, int priority) {
    }
}
