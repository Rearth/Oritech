package rearth.oritech.spaceage.entity;

import net.minecraft.util.Mth;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.Vec3;
import rearth.oritech.spaceage.entity.AlienDeityFooting.Contact;

// One server-side step. Keep contacts in world space while the body turns above them.
final class AlienDeityFoot {

    static final int SWING_TICKS = 16;
    private static final double STEP_DISTANCE = 2;
    float curl;
    Vec3 support;
    BlockHitResult stepSurface;
    private Contact start;
    private Contact target;
    private Vec3 anchor;
    private Vec3 previousHome;
    private int duration = SWING_TICKS;
    private int swing = duration;
    private int retry;

    boolean lifting() {

        return swing == 1;
    }

    Vec3 destination() {

        return target == null ? null : target.point();
    }

    Vec3 advance(Vec3 home, boolean canStep, AlienDeityFooting search) {

        return advance(home, canStep, search, SWING_TICKS);
    }

    Vec3 advance(Vec3 home, boolean canStep, AlienDeityFooting search, int ticks) {

        stepSurface = null;
        if (retry > 0) retry--;

        // Spawn or teleport. Don't swing across the entire displacement.
        if (target == null || previousHome.distanceToSqr(home) > 16 * 16) {
            anchor = home;
            target = search.find(home, false);
            if (target == null) target = search.hanging(home);
            swing = duration;
            retry = SWING_TICKS;
        } else if (canStep && swing >= duration) {
            tryStep(home, search, ticks);
        }
        previousHome = home;

        if (swing >= duration) {
            curl = target.wall();
            support = target.face() == null ? null : target.point();
            return target.point();
        }

        return swing(search);
    }

    private void tryStep(Vec3 home, AlienDeityFooting search, int ticks) {

        // Recheck stationary feet less often. Full terrain searches are expensive.
        var moved = home.subtract(anchor).horizontalDistanceSqr() > STEP_DISTANCE * STEP_DISTANCE;
        var blocked = retry == 0 && (!search.supported(target) || search.obstructed(target));
        var emergency = blocked || (retry == 0 && search.stretched(target));
        if (retry == 0) retry = 5;
        if (!moved && !emergency) return;

        // Aim ahead by one swing to avoid shuffling on long strides.
        var lead = home.subtract(previousHome).horizontal().scale(ticks);
        if (lead.length() > 1.5) lead = lead.normalize().scale(1.5);
        anchor = home.add(lead);
        retry = SWING_TICKS * 2;

        var recovery = !moved && !blocked;
        var next = search.find(anchor, recovery);
        if (next == null) {
            if (recovery) return;
            next = search.hanging(anchor);
        }

        var threshold = blocked ? .1 : emergency ? .65 : STEP_DISTANCE;
        if (next.face() == target.face() && target.point().distanceTo(next.point()) <= threshold) return;

        start = target;
        target = next;
        duration = ticks;
        swing = 0;
    }

    private Vec3 swing(AlienDeityFooting search) {

        var t = ++swing / (double) duration;
        if (swing == 1) stepSurface = search.surface(start);
        if (swing == duration) stepSurface = search.surface(target);

        // Follow the contact chord for body height, excluding the lifted foot arc.
        var progress = t * t * (3 - 2 * t);
        curl = (float) Mth.lerp(progress, start.wall(), target.wall());
        var base = start.point().lerp(target.point(), progress);
        support = target.face() == null ? null : base;

        var point = start.swingTo(target, progress);
        if (start.wall() != 0 || target.wall() != 0 || swing == duration) return point;
        return search.clearStep(point, Math.max(start.point().y, target.point().y) + 2);
    }
}
