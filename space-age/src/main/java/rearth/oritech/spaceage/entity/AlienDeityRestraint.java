package rearth.oritech.spaceage.entity;

import net.minecraft.core.BlockPos;
import net.minecraft.core.particles.BlockParticleOption;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.util.Mth;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.Vec3;
import rearth.oritech.spaceage.init.SpaceAgeSounds;
import rearth.oritech.spaceage.simulation.SpaceBalance;

import java.util.HashMap;
import java.util.Map;

// Arms renew their claims while powered. Reservations during approach do not count as grips.
public final class AlienDeityRestraint {

    public static final int RANGE = 32;
    public static final int REQUIRED_GRIPS = 4;
    static final int RETALIATION_TICKS = 3 * 60 * 20;
    private static final double PULL_SPEED = .015;
    // Chains that carry their full load rest at this tension. Only an overload pulls them past it.
    private static final float LOADED_TENSION = .65f;

    // Crown, brow, temple, cheek, jaw and chin on each side of the mantle.
    private static final int[] PLATE_ANGLES = {17, 50, 83, 112, 139, 166};
    private static final double[] PLATE_TOPS = {67.5, 66.5, 64.5, 65.5, 64.5, 64.5};
    private final Map<Integer, Grip> grips = new HashMap<>();
    private final Map<BlockPos, Drain> drains = new HashMap<>();
    private final AlienDeityEntity deity;
    private BlockPos brokenArm;
    private int recoveredAt;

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

    public boolean held() {

        return count() >= REQUIRED_GRIPS;
    }

    void tick() {

        // Allow one missed renewal across block and entity tick ordering.
        grips.values().removeIf(g -> deity.tickCount - g.tick > 2);
        drains.values().removeIf(d -> deity.tickCount - d.tick > 2);
        updateTension();
    }

    /**
     * Siphons renew their load every tick while draining. Speed 1 is an unmodified siphon.
     */
    public void drain(BlockPos siphon, float speed) {

        drains.put(siphon, new Drain(deity.tickCount, speed));
        if (!held()) deity.behavior.siphonedBy(siphon);
    }

    public int requiredArms() {

        return Math.max(REQUIRED_GRIPS, Mth.ceil(load()));
    }

    // Combined siphon load, in arms.
    private float load() {

        var speed = 0f;
        for (var drain : drains.values()) speed += drain.speed;
        return speed * SpaceBalance.ARMS_PER_SIPHON;
    }

    private void updateTension() {

        var tension = deity.tension();
        var arms = count();
        var rise = held() ? load() / arms / SpaceBalance.CHAIN_SNAP_TICKS : 0;
        if (arms >= requiredArms() || !held()) {
            var rest = held() ? LOADED_TENSION * load() / arms : 0;
            deity.tension(tension < rest ? Math.min(rest, tension + rise) : Math.max(rest, tension - 1f / SpaceBalance.CHAIN_RELAX_TICKS));
            return;
        }

        tension += rise;
        deity.tension(Math.min(1, tension));
        if (tension >= 1) snap();
    }

    private void snap() {

        if (!(deity.level() instanceof ServerLevel world)) return;

        var links = new BlockParticleOption(ParticleTypes.BLOCK, Blocks.IRON_CHAIN.defaultBlockState());
        grips.forEach((slot, grip) -> {
            if (!grip.attached()) return;
            brokenArm = grip.arm;
            var base = grip.arm.above().getCenter();
            for (int i = 0; i <= 8; i++) {
                var link = base.lerp(point(slot, 1), i / 8d);
                world.sendParticles(links, link.x, link.y, link.z, 6, .2, .2, .2, .1);
            }
        });

        // The freed deity turns on one of the arms before they can grip again.
        grips.clear();
        drains.clear();
        deity.tension(0);
        recoveredAt = deity.tickCount + SpaceBalance.CHAIN_RECOVERY_TICKS;
        deity.behavior.provoke();
        deity.playSound(SoundEvents.CHAIN_BREAK, 4, .6f);
        deity.playSound(SpaceAgeSounds.DEITY_CALL.value());
    }

    private boolean recovering() {

        return deity.tickCount < recoveredAt;
    }

    BlockPos retaliationTarget() {

        if (recovering()) return brokenArm;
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

        if (recovering()) return -1;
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

    private record Drain(int tick, float speed) {
    }

    private record Grip(BlockPos arm, int tick, int attachedSince) {

        boolean attached() {

            return attachedSince >= 0;
        }
    }
}
