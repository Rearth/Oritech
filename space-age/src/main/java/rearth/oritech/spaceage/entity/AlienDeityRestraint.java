package rearth.oritech.spaceage.entity;

import net.minecraft.core.BlockPos;
import net.minecraft.world.phys.Vec3;

import java.util.HashMap;
import java.util.Map;

// Arms renew their claims while powered. Reservations during approach do not count as grips.
public final class AlienDeityRestraint {

    public static final int RANGE = 32;
    static final int REQUIRED_GRIPS = 4;
    static final int RETALIATION_TICKS = 3 * 60 * 20;
    private static final double PULL_SPEED = .015;

    // Crown, brow, temple, cheek, jaw and chin on each side of the mantle.
    private static final int[] PLATE_ANGLES = {17, 50, 83, 112, 139, 166};
    private static final double[] PLATE_TOPS = {67.5, 66.5, 64.5, 65.5, 64.5, 64.5};
    private final Map<Integer, Grip> grips = new HashMap<>();
    private final AlienDeityEntity deity;

    AlienDeityRestraint(AlienDeityEntity deity) {

        this.deity = deity;
    }

    static Vec3 anchor(int slot) {

        var plate = slot % PLATE_ANGLES.length;
        var angle = Math.toRadians(PLATE_ANGLES[plate]) * (slot < PLATE_ANGLES.length ? -1 : 1);
        // Seat the last link two pixels inside the outer scale so plate motion cannot expose a gap.
        return new Vec3(0, (PLATE_TOPS[plate] - 2) / 16, 0).zRot((float) -angle);
    }

    public int count() {

        return (int) grips.values().stream().filter(Grip::attached).count();
    }

    boolean held() {

        return count() >= REQUIRED_GRIPS;
    }

    void tick() {

        // Allow one missed renewal across block and entity tick ordering.
        grips.values().removeIf(g -> deity.tickCount - g.tick > 2);
    }

    BlockPos retaliationTarget() {

        Grip oldest = null;
        for (var grip : grips.values()) {
            if (!grip.attached() || deity.tickCount - grip.attachedSince < RETALIATION_TICKS) continue;
            if (oldest == null || grip.attachedSince < oldest.attachedSince) oldest = grip;
        }
        return oldest == null ? null : oldest.arm;
    }

    Vec3 pull() {

        var attached = 0;
        var sum = Vec3.ZERO;
        for (var grip : grips.values()) {
            if (!grip.attached()) continue;
            sum = sum.add(grip.arm.getCenter());
            attached++;
        }
        if (attached < 2) return Vec3.ZERO;

        // Ease in over the last block to avoid oscillating across the midpoint.
        var delta = sum.scale(1d / attached).subtract(deity.position()).horizontal();
        return delta.scale(PULL_SPEED / Math.max(1, delta.length()));
    }

    public void release(BlockPos arm) {

        grips.values().removeIf(g -> g.arm.equals(arm));
    }

    public int claim(BlockPos arm, boolean attach) {

        var slot = findSlot(arm);
        if (slot < 0) return -1;

        var previous = grips.get(slot);
        var since = -1;
        if (attach && previous != null && previous.attached()) {
            since = previous.attachedSince;
        } else if (attach) {
            since = deity.tickCount;
            deity.behavior.provoke();
        }

        grips.put(slot, new Grip(arm, deity.tickCount, since));
        return slot;
    }

    private int findSlot(BlockPos arm) {

        var base = arm.above().getCenter();
        double nearest = RANGE;
        var slot = -1;
        for (int i = 0; i < PLATE_ANGLES.length * 2; i++) {
            var grip = grips.get(i);
            if (grip != null && !grip.arm.equals(arm)) continue;

            var distance = point(i, 1).distanceTo(base);
            if (grip != null) {
                // Keep the original anchor. One block of slack until fully held.
                if (distance <= RANGE + 1 || held()) return i;
                grips.remove(i);
                return -1;
            }

            if (distance <= nearest) {
                nearest = distance;
                slot = i;
            }
        }
        return slot;
    }

    public Vec3 point(int slot, float partial) {

        return deity.surface(anchor(slot), partial);
    }

    private record Grip(BlockPos arm, int tick, int attachedSince) {

        boolean attached() {

            return attachedSince >= 0;
        }
    }
}
