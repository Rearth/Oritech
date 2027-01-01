package rearth.oritech.spaceage.entity;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.util.ProblemReporter;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.context.UseOnContext;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.block.AmethystClusterBlock;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.gamerules.GameRules;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.level.storage.TagValueInput;
import net.minecraft.world.level.storage.TagValueOutput;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.Vec3;
import rearth.oritech.block.blocks.interaction.CornCropBlock;
import rearth.oritech.config.OritechConfig;
import rearth.oritech.init.BlockContent;
import rearth.oritech.init.ComponentContent;
import rearth.oritech.init.FluidContent;
import rearth.oritech.init.ItemContent;
import rearth.oritech.spaceage.entity.AlienDeityBehavior.State;
import rearth.oritech.spaceage.entity.AlienDeityEntity.Mood;
import rearth.oritech.spaceage.init.SpaceAgeBlocks;
import rearth.oritech.spaceage.init.SpaceAgeEntityTypes;
import rearth.oritech.spaceage.init.SpaceAgeItems;

import java.util.List;

public final class AlienDeityGameTests {

    private AlienDeityGameTests() {
    }

    public static void wandering(GameTestHelper test) {

        var world = test.getLevel();
        var centre = test.absolutePos(new BlockPos(-128, 0, 0));
        for (var x = -3; x <= 3; x++) {
            for (var z = -3; z <= 3; z++) world.getChunk((centre.getX() >> 4) + x, (centre.getZ() >> 4) + z);
        }
        var ground = world.getHeightmapPos(Heightmap.Types.MOTION_BLOCKING, centre);
        var deity = test.spawn(SpaceAgeEntityTypes.ALIEN_DEITY.get(), 4, 2, 4);
        var start = Vec3.atBottomCenterOf(ground);
        deity.setPos(start);
        try {
            for (var i = 0; i < 1100; i++) {
                deity.tickCount++;
                deity.tick();
            }
            var first = deity.position().subtract(start).horizontal();
            test.assertTrue(first.length() > 12, "Wandering makes sustained progress on open ground: " + first);
            // Interrupt navigation as an investigation would, then resume the same course.
            deity.behavior.enter(State.WANDER);
            var midway = deity.position();
            for (var i = 0; i < 1100; i++) {
                deity.tickCount++;
                deity.tick();
            }
            var second = deity.position().subtract(midway).horizontal();
            test.assertTrue(first.normalize().dot(second) > 12, "The next leg continues in the original direction: " + second);
            test.succeed();
        } finally {
            deity.discard();
        }
    }

    public static void feeding(GameTestHelper test) {

        var world = test.getLevel();
        var deity = test.spawn(SpaceAgeEntityTypes.ALIEN_DEITY.get(), 4, 25, 4);
        var player = test.makeMockPlayer(GameType.SURVIVAL);
        var ingots = new ItemStack(ItemContent.PROMETHEUM_INGOT.get(), 2);
        player.setItemInHand(InteractionHand.OFF_HAND, ingots);
        try {
            deity.setHealth(120);
            var brain = deity.behavior;
            player.setPos(deity.position().add(0, 0, 12));
            test.assertTrue(brain.followPrometheum(List.of(player)) && brain.state == State.TEMPTED
                    && brain.gaze.equals(player.getEyePosition()), "Offhand ingots draw the deity's gaze");
            player.setPos(deity.position().add(0, 0, 4));
            brain.enter(State.BEAM);
            deity.getParts()[5].interact(player, InteractionHand.OFF_HAND, Vec3.ZERO);
            var duration = brain.restTicks;
            test.assertTrue(duration >= 1200 && duration <= 2400 && deity.getHealth() == 220
                    && deity.friendliness() == 70, "Feeding restores health and trust for a one to two minute rest");
            deity.getParts()[0].interact(player, InteractionHand.OFF_HAND, Vec3.ZERO);
            test.assertTrue(ingots.getCount() == 1, "Resting deity refuses a second ingot");
            for (var i = 0; i < 100; i++) brain.tick(world);
            test.assertTrue(brain.crouch < -8 && deity.mood() == Mood.RESTING && !deity.firing(), "Body settles during rest");
            var data = TagValueOutput.createWithContext(ProblemReporter.DISCARDING, world.registryAccess());
            deity.addAdditionalSaveData(data);
            brain.restTicks = 0;
            deity.readAdditionalSaveData(TagValueInput.create(ProblemReporter.DISCARDING, world.registryAccess(), data.buildResult()));
            test.assertTrue(brain.restTicks == duration - 100, "Remaining rest time survives reload");
            for (var i = 0; i < 4; i++) deity.restraint.claim(deity.blockPosition().east(i), true);
            brain.tick(world);
            test.assertTrue(brain.state == State.RESTING && deity.restraint.held(), "Four grips do not interrupt rest");
            deity.hurtServer(world, world.damageSources().playerAttack(player), 2);
            test.assertTrue(brain.restTicks == 0, "Damage wakes the deity");
            deity.getParts()[0].interact(player, InteractionHand.OFF_HAND, Vec3.ZERO);
            var remaining = brain.restTicks;
            for (var i = 0; i <= remaining; i++) brain.tick(world);
            test.assertTrue(remaining >= 1200 && brain.state == State.HELD, "Natural waking preserves four grips");
            test.succeed();
        } finally {
            deity.discard();
        }
    }

    public static void terrain(GameTestHelper test) {

        var world = test.getLevel();
        var deity = test.spawn(SpaceAgeEntityTypes.ALIEN_DEITY.get(), 4, 45, 4);
        var target = deity.blockPosition().south(5).below();
        var brain = deity.behavior;
        var rules = world.getGameRules();
        var grief = rules.get(GameRules.MOB_GRIEFING);
        try {
            world.setBlockAndUpdate(target, Blocks.COAL_BLOCK.defaultBlockState());
            deity.tickCount = 100;
            rules.set(GameRules.MOB_GRIEFING, false, world.getServer());
            test.assertTrue(!brain.terrain.findTarget(world), "Mob griefing protects transformations");
            rules.set(GameRules.MOB_GRIEFING, true, world.getServer());
            deity.tickCount = 200;
            for (var i = 0; i < 4; i++) deity.restraint.claim(deity.blockPosition().east(i), true);
            brain.tick(world);
            test.assertTrue(brain.state == State.TRANSFORM, "A restrained deity studies a visible recipe input");
            world.setBlockAndUpdate(target, Blocks.DIRT.defaultBlockState());
            brain.tick(world);
            test.assertTrue(brain.state == State.HELD && world.getBlockState(target).is(Blocks.DIRT), "Changed inputs interrupt investigation");
            world.setBlockAndUpdate(target, Blocks.COAL_BLOCK.defaultBlockState());
            deity.tickCount = 300;
            for (var i = 0; i < 100; i++) brain.tick(world);
            test.assertTrue(world.getBlockState(target).is(Blocks.DIAMOND_ORE), "Investigation completes the coal recipe");
            for (var face : Direction.values()) {
                var pos = target.relative(face);
                var hit = new BlockHitResult(target.getCenter(), face, target, false);
                test.assertTrue(brain.terrain.grow(world, hit), "Gem attaches on " + face);
                var state = world.getBlockState(pos);
                var pickaxe = new ItemStack(Items.WOODEN_PICKAXE);
                var drops = Block.getDrops(state, world, pos, null, null, pickaxe);
                test.assertTrue(state.getValue(AmethystClusterBlock.FACING) == face && pickaxe.isCorrectToolForDrops(state)
                        && drops.size() == 1 && drops.getFirst().is(SpaceAgeBlocks.STELLAR_GEMS.asItem()), "Gem harvest and orientation");
                world.removeBlock(pos, false);
            }
            transformCorn(test, deity, target.above());
            test.succeed();
        } finally {
            rules.set(GameRules.MOB_GRIEFING, grief, world.getServer());
            for (var section = 3; section >= 0; section--) world.removeBlock(target.above(section), false);
            deity.discard();
        }
    }

    private static void transformCorn(GameTestHelper test, AlienDeityEntity deity, BlockPos root) {

        var world = test.getLevel();
        var terrain = deity.behavior.terrain;
        var astral = BlockContent.CORN_ASTRAL.get();
        for (var variant : ItemContent.CORN) {
            var corn = variant.block().get();
            if (corn == astral) continue;
            var soil = corn == BlockContent.CORN_TALL.get() ? Blocks.GRASS_BLOCK : Blocks.FARMLAND;
            world.setBlockAndUpdate(root.below(), soil.defaultBlockState());
            for (var age = 0; age <= corn.getMaxAge(); age++) {
                corn.placeStalk(world, root, corn.getStateForAge(age).setValue(CornCropBlock.ROTATION, 2));
                deity.tickCount += 200;
                test.assertTrue(terrain.findTarget(world), "Find " + corn + " at age " + age);
                for (var tick = 0; tick < 200 && terrain.investigate(world, true, tick); tick++) {
                }
                for (var section = 0; section < astral.matureHeight(); section++) {
                    var pos = root.above(section);
                    var state = world.getBlockState(pos);
                    test.assertTrue(state.is(astral) && astral.isMaxAge(state) && state.getValue(CornCropBlock.ROTATION) == 2
                            && state.canSurvive(world, pos), "Ripe Astral Corn from " + corn + " at age " + age);
                }
                deity.tickCount += 200;
                test.assertTrue(!terrain.findTarget(world), "Ignore Astral Corn");
                for (var section = 2; section >= 0; section--)
                    world.setBlock(root.above(section), Blocks.AIR.defaultBlockState(), Block.UPDATE_CLIENTS | Block.UPDATE_KNOWN_SHAPE);
            }
        }
        world.setBlockAndUpdate(root, BlockContent.CORN_RED.get().defaultBlockState());
        world.setBlockAndUpdate(root.above(2), Blocks.DIRT.defaultBlockState());
        deity.tickCount += 200;
        test.assertTrue(!terrain.findTarget(world), "Skip corn without room for a mature stalk");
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

    public static void drops(GameTestHelper test) {

        var world = test.getLevel();
        var deity = test.spawn(SpaceAgeEntityTypes.ALIEN_DEITY.get(), 4, 25, 4);
        var area = deity.getBoundingBox().inflate(3);
        try {
            // Players can only hit the parts, so the killing blow has to work through one of them.
            deity.getParts()[0].hurtServer(world, world.damageSources().generic(), 10_000);
            var drops = world.getEntitiesOfClass(ItemEntity.class, area);
            test.assertTrue(deity.isDeadOrDying() && drops.size() == 1, "A killed deity drops one item, found " + drops.size());

            var tank = drops.getFirst().getItem();
            var content = tank.get(ComponentContent.STORED_FLUID);
            test.assertTrue(tank.is(BlockContent.PORTABLE_TANK.asItem()) && tank.getMaxStackSize() == 1
                    && content != null && content.is(FluidContent.STILL_STRANGE_MATTER.get())
                    && content.getAmount() == OritechConfig.portableTankCapacityBuckets.get() * 1000,
                    "The drop is a full tank of strange matter");
            test.succeed();
        } finally {
            world.getEntitiesOfClass(ItemEntity.class, area).forEach(ItemEntity::discard);
            deity.discard();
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
            test.assertTrue(world.getBlockState(barrier).isAir() == enabled, "Beam penetrates obsidian when griefing is enabled");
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
        test.assertTrue(grips.held() && !brain.fighting() && !deity.firing() && deity.beam().equals(Vec3.ZERO),
                "Four arms prevent retaliation even after the timer expires");
    }
}
