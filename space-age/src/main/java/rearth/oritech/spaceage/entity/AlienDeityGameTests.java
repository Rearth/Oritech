package rearth.oritech.spaceage.entity;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.util.ProblemReporter;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.EntitySpawnReason;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.entity.projectile.arrow.Arrow;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.context.UseOnContext;
import net.minecraft.world.item.crafting.CraftingInput;
import net.minecraft.world.item.crafting.RecipeType;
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
import net.minecraft.world.phys.EntityHitResult;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.event.entity.ProjectileImpactEvent;
import rearth.oritech.api.networking.SyncType;
import rearth.oritech.block.blocks.interaction.CornCropBlock;
import rearth.oritech.config.OritechConfig;
import rearth.oritech.init.BlockContent;
import rearth.oritech.init.ComponentContent;
import rearth.oritech.init.FluidContent;
import rearth.oritech.block.base.block.MultiblockMachine;
import rearth.oritech.init.ItemContent;
import rearth.oritech.spaceage.block.deity_siphon.DeitySiphonBlockEntity;
import rearth.oritech.spaceage.entity.AlienDeityBehavior.State;
import rearth.oritech.spaceage.entity.AlienDeityEntity.Mood;
import rearth.oritech.spaceage.init.SpaceAgeBlocks;
import rearth.oritech.spaceage.init.SpaceAgeEntityTypes;
import rearth.oritech.spaceage.init.SpaceAgeItems;
import rearth.oritech.spaceage.simulation.SpaceBalance;
import rearth.oritech.util.Geometry;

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

    public static void siphon(GameTestHelper test) {

        var world = test.getLevel();
        var deity = test.spawn(SpaceAgeEntityTypes.ALIEN_DEITY.get(), 4, 25, 4);
        var ground = deity.blockPosition();
        var pos = ground.north(6);
        try {
            world.setBlockAndUpdate(pos, SpaceAgeBlocks.DEITY_SIPHON.get().defaultBlockState().setValue(MultiblockMachine.ASSEMBLED, true));
            var siphon = (DeitySiphonBlockEntity) world.getBlockEntity(pos);
            siphonCraftingAndHarvest(test, siphon);

            tickSiphon(deity, siphon, 3, 30);
            deity.behavior.tick(world);
            siphon.preNetworkUpdate(SyncType.GUI_TICK);
            test.assertTrue(siphon.arms == 3 && siphon.tank.getAmount() > 0 && deity.behavior.fighting(),
                    "A partial restraint allows draining but provokes retaliation");

            tickSiphon(deity, siphon, 4, 100);
            deity.behavior.tick(world);
            test.assertTrue(!deity.behavior.fighting(), "Completing the restraint stops retaliation");
            var drained = siphon.tank.getAmount();
            test.assertTrue(drained > 100 && deity.restraint.held() && deity.tension() > 0 && deity.tension() < .05f,
                    "Four arms carry one siphon: " + drained + " mB, tension " + deity.tension());

            // Skip most of the slow build-up. A fully loaded chain rests well below snapping.
            deity.tension(.64f);
            tickSiphon(deity, siphon, 4, 200);
            test.assertTrue(deity.tension() == .65f, "Loaded chains settle: " + deity.tension());

            // Doubling the load needs eight arms.
            for (int i = 0; i < 100; i++) {
                deity.restraint.drain(pos.north(), 1);
                tickSiphon(deity, siphon, 8, 1);
            }
            siphon.preNetworkUpdate(SyncType.GUI_TICK);
            test.assertTrue(siphon.requiredArms == 8 && siphon.arms == 8 && siphon.tension == deity.tension() && deity.tension() < .7f,
                    "The open screen shows the shared load and tension of both siphons");

            deity.tension(.98f);
            for (int i = 0; i < 100 && deity.tension() > 0; i++) {
                deity.restraint.drain(pos.north(), 1);
                tickSiphon(deity, siphon, 4, 1);
            }
            test.assertTrue(deity.restraint.count() == 0 && deity.restraint.claim(ground, true) < 0, "Overloaded chains snap");
            test.assertTrue(deity.restraint.retaliationTarget() != null, "The freed deity turns on an arm");
            deity.tickCount += SpaceBalance.CHAIN_RECOVERY_TICKS;
            test.assertTrue(deity.restraint.claim(ground, true) >= 0, "Arms can grip again after the recovery");

            siphon.toggleMode();
            drained = siphon.tank.getAmount();
            for (int i = 0; i <= SpaceBalance.SIPHON_SOUL_TICKS; i++) siphon.serverTick(world, pos, siphon.getBlockState(), siphon);
            siphon.preNetworkUpdate(SyncType.GUI_TICK);
            test.assertTrue(siphon.deityId == -1 && siphon.arms == 0 && siphon.requiredArms == 0 && siphon.tension == 0,
                    "Soul mode clears the target and chain readings");
            test.assertTrue(siphon.tank.getAmount() == drained - SpaceBalance.SIPHON_MATTER_PER_SOUL, "Releasing a soul uses stored matter");

            var addon = new BlockPos(Geometry.offsetToWorldPosition(siphon.getFacingForAddon(), siphon.getAddonSlots().getFirst(), pos));
            world.setBlockAndUpdate(addon, SpaceAgeBlocks.ASTRAL_PROCESSING_ADDON.get().defaultBlockState());
            siphon.initAddons();
            test.assertTrue(siphon.workRate() == 4, "Double speed and a second chamber make four siphons: " + siphon.workRate());
            world.removeBlock(addon, false);

            siphon.toggleMode();
            tickSiphon(deity, siphon, 4, 1);
            test.assertTrue(siphon.deityId == deity.getId(), "Returning to drain mode reacquires the held deity");
            siphonRetaliation(test, siphon);
            test.succeed();
        } finally {
            deity.discard();
            world.removeBlock(pos, false);
        }
    }

    private static void siphonCraftingAndHarvest(GameTestHelper test, DeitySiphonBlockEntity siphon) {

        var world = test.getLevel();
        var grid = CraftingInput.of(3, 3, List.of(
                SpaceAgeBlocks.ASTRAL_FIBRE.toStack(), ItemContent.HEISENBERG_COMPENSATOR.toStack(), SpaceAgeBlocks.ASTRAL_FIBRE.toStack(),
                ItemContent.MOTOR.toStack(), BlockContent.PORTABLE_TANK.toStack(), ItemContent.MOTOR.toStack(),
                ItemContent.DURATIUM_INGOT.toStack(), BlockContent.MACHINE_FRAME.toStack(), ItemContent.DURATIUM_INGOT.toStack()));
        var recipe = world.recipeAccess().getRecipeFor(RecipeType.CRAFTING, grid, world).orElseThrow();
        var result = recipe.value().assemble(grid);
        test.assertTrue(result.is(SpaceAgeBlocks.DEITY_SIPHON.asItem()) && result.getCount() == 1, "The recipe crafts one siphon");

        var state = siphon.getBlockState();
        var pickaxe = new ItemStack(Items.IRON_PICKAXE);
        test.assertTrue(state.requiresCorrectToolForDrops() && pickaxe.isCorrectToolForDrops(state)
                && !new ItemStack(Items.STONE_PICKAXE).isCorrectToolForDrops(state)
                && !new ItemStack(Items.IRON_AXE).isCorrectToolForDrops(state), "Harvesting requires an iron-tier pickaxe");
        var drops = Block.getDrops(state, world, siphon.getBlockPos(), siphon, null, pickaxe);
        test.assertTrue(drops.size() == 1 && drops.getFirst().is(result.getItem()) && drops.getFirst().getCount() == 1,
                "Mining the assembled controller returns one siphon");
    }

    private static void siphonRetaliation(GameTestHelper test, DeitySiphonBlockEntity siphon) {

        var world = test.getLevel();
        var rules = world.getGameRules();
        var grief = rules.get(GameRules.MOB_GRIEFING);
        var pos = siphon.getBlockPos();
        var free = test.spawn(SpaceAgeEntityTypes.ALIEN_DEITY.get(), 4, 25, 4);
        try {
            rules.set(GameRules.MOB_GRIEFING, true, world.getServer());
            siphonTracking(test, siphon, free);

            var before = siphon.tank.getAmount();
            tickSiphon(free, siphon, 0, 1);
            free.behavior.tick(world);
            test.assertTrue(siphon.tank.getAmount() > before && free.mood() == Mood.ANGRY, "Draining a free deity angers it");

            for (int i = 0; i < 30; i++) free.behavior.tick(world);
            test.assertTrue(free.mood() == Mood.CHARGING && pos.getCenter().equals(free.behavior.combat.lock),
                    "The beam locks onto the offending siphon");
            for (int i = 0; i < AlienDeityCombat.CHARGE; i++) free.behavior.tick(world);
            test.assertTrue(world.getBlockState(pos).isAir(), "The beam destroys the siphon");
        } finally {
            rules.set(GameRules.MOB_GRIEFING, grief, world.getServer());
            free.discard();
        }
    }

    private static void siphonTracking(GameTestHelper test, DeitySiphonBlockEntity siphon, AlienDeityEntity free) {

        var world = test.getLevel();
        var pos = siphon.getBlockPos();
        var original = siphon.deityId;
        var before = siphon.tank.getAmount();
        siphon.energyStorage.energy = 0;
        free.setPos(pos.north(5).getBottomCenter());
        for (int i = 0; i < 10 && siphon.deityId == original; i++) siphon.serverTick(world, pos, siphon.getBlockState(), siphon);
        siphon.preNetworkUpdate(SyncType.GUI_TICK);
        test.assertTrue(siphon.deityId == free.getId() && siphon.arms == 0 && siphon.tank.getAmount() == before,
                "An unpowered siphon finds the nearer deity within ten ticks without draining it");

        free.setPos(pos.north(9).getBottomCenter());
        siphon.serverTick(world, pos, siphon.getBlockState(), siphon);
        test.assertTrue(siphon.deityId == free.getId(), "A valid target is retained between searches");
        free.setPos(pos.above(AlienDeityRestraint.RANGE + 2).getBottomCenter());
        siphon.serverTick(world, pos, siphon.getBlockState(), siphon);
        test.assertTrue(siphon.deityId == original, "A target leaving range is replaced immediately");

        free.setPos(pos.north(5).getBottomCenter());
        var fluid = siphon.tank.getResource(0);
        siphon.tank.set(0, fluid, siphon.tank.getCapacity());
        siphon.energyStorage.energy = siphon.energyStorage.capacity;
        for (int i = 0; i < 10; i++) siphon.serverTick(world, pos, siphon.getBlockState(), siphon);
        free.behavior.tick(world);
        test.assertTrue(siphon.deityId == free.getId() && !free.behavior.fighting() && siphon.energyStorage.energy == siphon.energyStorage.capacity,
                "A full siphon tracks without drawing power or provoking the deity");
        siphon.tank.set(0, fluid, before);
    }

    public static void astralShield(GameTestHelper test) {

        var world = test.getLevel();
        var player = test.makeMockPlayer(GameType.SURVIVAL);
        var attacker = EntityType.ZOMBIE.create(world, EntitySpawnReason.COMMAND);
        var arrow = new Arrow(world, attacker, new ItemStack(Items.ARROW), null);
        player.setItemSlot(EquipmentSlot.HEAD, new ItemStack(SpaceAgeItems.ASTRAL_HELMET.get()));
        player.setItemSlot(EquipmentSlot.CHEST, new ItemStack(SpaceAgeItems.ASTRAL_CHESTPLATE.get()));
        player.setItemSlot(EquipmentSlot.LEGS, new ItemStack(SpaceAgeItems.ASTRAL_LEGGINGS.get()));
        var shot = world.damageSources().arrow(arrow, attacker);
        player.hurtServer(world, shot, 10);
        test.assertTrue(player.getHealth() < player.getMaxHealth(), "An incomplete set gives no shield");

        player.setHealth(player.getMaxHealth());
        player.invulnerableTime = 0;
        player.setItemSlot(EquipmentSlot.FEET, new ItemStack(SpaceAgeItems.ASTRAL_BOOTS.get()));
        player.hurtServer(world, shot, 10);
        player.hurtServer(world, world.damageSources().mobProjectile(attacker, attacker), 10);
        test.assertTrue(player.getHealth() == player.getMaxHealth(), "The full set blocks arrows and the deity's beam");

        // The arrow flies towards the player and has to turn around.
        arrow.setPos(player.getEyePosition().add(3, 0, 0));
        arrow.setDeltaMovement(-1, 0, 0);
        var impact = new ProjectileImpactEvent(arrow, new EntityHitResult(player));
        NeoForge.EVENT_BUS.post(impact);
        test.assertTrue(impact.isCanceled() && arrow.getDeltaMovement().x > 0, "The shield throws projectiles back");

        player.hurtServer(world, world.damageSources().mobAttack(attacker), 10);
        test.assertTrue(player.getHealth() < player.getMaxHealth(), "Melee attacks pass through the shield");
        test.succeed();
    }

    private static void tickSiphon(AlienDeityEntity deity, DeitySiphonBlockEntity siphon, int arms, int ticks) {

        var world = (ServerLevel) deity.level();
        for (int i = 0; i < ticks; i++) {
            siphon.energyStorage.energy = siphon.energyStorage.capacity;
            deity.tickCount++;
            for (int arm = 0; arm < arms; arm++) deity.restraint.claim(deity.blockPosition().east(arm), true);
            deity.restraint.tick();
            siphon.serverTick(world, siphon.getBlockPos(), siphon.getBlockState(), siphon);
        }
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
