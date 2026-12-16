package rearth.oritech.spaceage.entity;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.item.context.UseOnContext;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.gamerules.GameRules;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.Vec3;
import rearth.oritech.spaceage.entity.AlienDeityBehavior.State;
import rearth.oritech.spaceage.entity.AlienDeityEntity.Mood;
import rearth.oritech.spaceage.init.SpaceAgeEntityTypes;
import rearth.oritech.spaceage.init.SpaceAgeItems;

public final class AlienDeityGameTests {

    private AlienDeityGameTests() {
    }

    public static void spawnEgg(GameTestHelper test) {

        var world = test.getLevel();
        var pos = test.absolutePos(new BlockPos(4, 2, 4));
        var player = test.makeMockPlayer(GameType.SURVIVAL);
        var egg = SpaceAgeItems.ALIEN_DEITY_SPAWN_EGG.get().getDefaultInstance();
        player.setItemInHand(InteractionHand.MAIN_HAND, egg);
        var hit = new BlockHitResult(Vec3.atBottomCenterOf(pos), Direction.UP, pos.below(), false);
        world.setBlockAndUpdate(pos.below(), Blocks.STONE.defaultBlockState());
        try {
            egg.useOn(new UseOnContext(player, InteractionHand.MAIN_HAND, hit));
            var spawned = world.getEntitiesOfClass(AlienDeityEntity.class, new AABB(pos));
            spawned.forEach(AlienDeityEntity::discard);
            test.assertTrue(spawned.size() == 1 && egg.isEmpty(), "One egg spawns one deity in survival");
            test.succeed();
        } finally {
            world.removeBlock(pos.below(), false);
        }
    }

    public static void combat(GameTestHelper test) {

        var world = test.getLevel();
        var deity = test.spawn(SpaceAgeEntityTypes.ALIEN_DEITY.get(), 4, 2, 1);
        var attacker = test.spawn(EntityType.COW, 4, 2, 8);
        var rules = world.getGameRules();
        var grief = rules.get(GameRules.MOB_GRIEFING);
        var stone = BlockPos.containing(deity.eye()).south(2);
        var barrier = stone.south();
        var ground = attacker.blockPosition().below();
        try {
            investigate(test, deity, attacker);
            dodgeSlam(test, deity, attacker, ground);
            interruptBeam(test, deity, attacker, stone, barrier);
            restrain(test, deity, ground);
            test.succeed();
        } finally {
            rules.set(GameRules.MOB_GRIEFING, grief, world.getServer());
            world.removeBlock(ground, false);
            world.removeBlock(stone, false);
            world.removeBlock(barrier, false);
            attacker.discard();
            deity.discard();
            attacker.discard();
        }
    }

    private static void investigate(GameTestHelper test, AlienDeityEntity deity, LivingEntity attacker) {

        var world = test.getLevel();
        var brain = deity.behavior;
        brain.approach(attacker);
        for (int i = 0; i < 8; i++) brain.tick(world);
        test.assertTrue(brain.state == State.WATCH, "A visible cow seven blocks ahead can be studied");
        for (int i = 0; i < 60; i++) brain.tick(world);
        test.assertTrue(brain.state == State.PROD || brain.state == State.CONSUME, "Investigation chooses one interaction");
        test.assertTrue(deity.mood() == Mood.INVESTIGATING || deity.mood() == Mood.CONSUMING, "Study updates the palette");

        brain.enter(State.CONSUME);
        var held = attacker.position();
        attacker.setPos(held.add(1, 0, 0));
        for (int i = 0; i < 120; i++) brain.tick(world);
        test.assertTrue(attacker.isAlive() && attacker.position().equals(held) && deity.consumptionProgress() == .75f,
                "Consumption holds the subject in place and lasts eight seconds");

        var damage = world.damageSources().mobAttack(attacker);
        deity.getParts()[0].hurtServer(world, damage, 1);
        brain.tick(world);
        test.assertTrue(deity.subjectId() == -1 && deity.consumptionProgress() == 0, "Combat releases the subject");
        test.assertTrue(brain.recoil.z < -.5, "First damage tick pushes the torso away from the attacker");
        test.assertTrue(brain.state == State.HUNT, "Body hit provokes pursuit");
    }

    private static void dodgeSlam(GameTestHelper test, AlienDeityEntity deity, LivingEntity attacker, BlockPos ground) {

        var world = test.getLevel();
        var brain = deity.behavior;
        world.setBlockAndUpdate(ground, Blocks.STONE.defaultBlockState());
        var aimPoint = attacker.getBoundingBox().getCenter();
        test.assertTrue(brain.combat.prepareSlam(aimPoint), "Foot can reach the subject");
        brain.combat.slam(world, 14, aimPoint);
        var locked = brain.combat.landing;

        attacker.setPos(attacker.position().add(6, 0, 0));
        var moved = attacker.getBoundingBox().getCenter();
        brain.combat.slam(world, 15, moved);
        brain.combat.slam(world, 44, moved);
        test.assertTrue(brain.combat.landing.equals(locked) && attacker.isAlive(), "Moving during the warning dodges the slam");
        test.assertTrue(brain.combat.weight(24) > 0 && brain.combat.weight(44) < 0, "Weight shifts into impact");
    }

    private static void interruptBeam(GameTestHelper test, AlienDeityEntity deity, LivingEntity attacker, BlockPos stone, BlockPos barrier) {

        var world = test.getLevel();
        var rules = world.getGameRules();
        var brain = deity.behavior;
        var damage = world.damageSources().mobAttack(attacker);
        brain.enter(State.BEAM);
        brain.tick(world);
        test.assertTrue(deity.beam().lengthSqr() > 0 && !deity.firing(), "Visible targeting beam");
        test.assertTrue(deity.mood() == Mood.CHARGING, "Charge selects the beam animation");
        deity.getParts()[AlienDeityEntity.EYE_PART].hurtServer(world, damage, 2);
        test.assertTrue(brain.state == State.STUN && deity.beam().lengthSqr() == 0, "Eye interrupts charge");

        world.setBlockAndUpdate(stone, Blocks.STONE.defaultBlockState());
        world.setBlockAndUpdate(barrier, Blocks.OBSIDIAN.defaultBlockState());
        for (var enabled : new boolean[]{false, true}) {
            rules.set(GameRules.MOB_GRIEFING, enabled, world.getServer());
            brain.enter(State.BEAM);
            var aim = deity.eye().add(0, 0, 6);
            brain.combat.beam(world, 50, aim);
            // The new aim is off-axis. The shot must still hit the original line.
            brain.combat.beam(world, 70, aim.add(5, 0, 0));
            test.assertTrue(!deity.firing(), "Still targeting at 3.5 seconds");
            brain.combat.beam(world, 71, aim.add(5, 0, 0));
            test.assertTrue(!brain.combat.beam(world, 119, aim) && brain.combat.beam(world, 120, aim), "Beam lasts 50 ticks");
            test.assertTrue(deity.firing() && world.getBlockState(stone).isAir() == enabled,
                    "Locked shot respects mobGriefing " + enabled + " at " + stone);
            test.assertTrue(world.getBlockState(barrier).is(Blocks.OBSIDIAN), "Beam stops at excess hardness");
            deity.getParts()[AlienDeityEntity.EYE_PART].hurtServer(world, damage, 3);
            test.assertTrue(brain.state == State.STUN && !deity.firing(), "Eye interrupts active beam");
        }

        attacker.discard();
        for (int i = 0; i < 79; i++) brain.tick(world);
        test.assertTrue(brain.state == State.STUN && brain.crouch < -5, "Stays down for four seconds");
        brain.tick(world);
        test.assertTrue(brain.state == State.WANDER, "Losing attacker ends combat after stun");
    }

    private static void restrain(GameTestHelper test, AlienDeityEntity deity, BlockPos ground) {

        var world = test.getLevel();
        var brain = deity.behavior;
        var grips = deity.restraint;
        grips.claim(ground, true);
        grips.claim(ground.east(4), false);
        test.assertTrue(grips.pull().equals(Vec3.ZERO), "One grip and a reservation cannot pull");

        deity.tickCount += AlienDeityRestraint.RETALIATION_TICKS - 1;
        grips.claim(ground, true);
        grips.claim(ground.east(4), true);
        brain.tick(world);
        test.assertTrue(!brain.fighting() && grips.retaliationTarget() == null, "Arms have three minutes to capture");
        var center = ground.east(2).getCenter().subtract(deity.position()).horizontal();
        test.assertTrue(grips.pull().normalize().dot(center.normalize()) > .999 && grips.pull().length() <= .015001,
                "Two grips apply a slow pull toward their midpoint");

        deity.tickCount++;
        test.assertTrue(ground.equals(grips.retaliationTarget()), "Renewing a grip keeps its original attachment time");
        for (int i = 0; i < 25; i++) brain.tick(world);
        test.assertTrue(brain.state == State.BEAM, "A prolonged partial restraint provokes a beam");
        grips.release(ground);
        brain.tick(world);
        test.assertTrue(!brain.fighting() && deity.beam().lengthSqr() == 0, "Breaking the old grip cancels targeting");
        grips.release(ground.east(4));

        for (int i = 0; i < 4; i++) grips.claim(ground.east(i), true);
        test.assertTrue(grips.retaliationTarget() == null, "Reattachment starts a new timer");
        var before = deity.position();
        deity.travel(Vec3.ZERO);
        test.assertTrue(deity.getZ() > before.z && deity.getY() == before.y, "Fully held deity is drawn horizontally inward");
        brain.tick(world);

        var initial = deity.strain();
        for (int i = 0; i < 300; i++) brain.tick(world);
        var halfway = deity.strain();
        for (int i = 0; i < 300; i++) brain.tick(world);
        test.assertTrue(brain.state == State.HELD && initial > halfway && halfway > deity.strain()
                && deity.strain() < .15f && deity.mood() != Mood.ANGRY, "Four grips stay attached as anger fades");
        deity.tickCount += AlienDeityRestraint.RETALIATION_TICKS;
        brain.tick(world);
        test.assertTrue(brain.state == State.HELD, "Four arms prevent retaliation even after the timer expires");
    }
}
