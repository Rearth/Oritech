package rearth.oritech.spaceage.block.robot_arm;

import com.mojang.authlib.GameProfile;
import io.netty.buffer.Unpooled;
import io.netty.channel.ChannelFutureListener;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.GlobalPos;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.network.Connection;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.protocol.Packet;
import net.minecraft.network.protocol.PacketFlow;
import net.minecraft.server.level.ClientInformation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.network.CommonListenerCookie;
import net.minecraft.server.network.ServerGamePacketListenerImpl;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.properties.AttachFace;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.phys.shapes.BooleanOp;
import net.minecraft.world.phys.shapes.Shapes;
import net.neoforged.neoforge.network.connection.ConnectionType;
import net.neoforged.neoforge.transfer.item.ItemResource;
import rearth.oritech.api.networking.NetworkManager;
import rearth.oritech.block.base.block.MultiblockMachine;
import rearth.oritech.block.blocks.pipes.GenericPipeBlock;
import rearth.oritech.block.blocks.processing.MachineCoreBlock;
import rearth.oritech.init.BlockContent;
import rearth.oritech.init.ItemContent;
import rearth.oritech.spaceage.block.robot_arm.RobotProgram.Action;
import rearth.oritech.spaceage.block.robot_arm.RobotProgram.Kind;
import rearth.oritech.spaceage.block.robot_arm.RobotProgram.Match;
import rearth.oritech.spaceage.init.SpaceAgeBlocks;
import rearth.oritech.spaceage.init.SpaceAgeEntityTypes;
import rearth.oritech.spaceage.init.SpaceAgeComponents;
import rearth.oritech.spaceage.init.SpaceAgeItems;
import rearth.oritech.util.CollisionShapes;
import rearth.oritech.util.Geometry;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

/**
 * Exercises real placement, harvesting, interaction, and an in-flight save/reload.
 */
public final class RobotGameTests {

    private RobotGameTests() {
    }

    public static void restraint(GameTestHelper test) {

        var level = test.getLevel();
        var deity = test.spawn(SpaceAgeEntityTypes.ALIEN_DEITY.get(), 5, 30, 5);
        test.assertTrue(deity.isPersistenceRequired() && deity.friendliness() == 50, "Persistent and neutral at spawn");
        var placed = new ArrayList<BlockPos>();
        var player = recordingPlayer(level);
        try {
            var card = new ItemStack(SpaceAgeItems.ACTION_CARD.get());
            player.setItemInHand(InteractionHand.MAIN_HAND, card);
            ActionCardItem.target(player, InteractionHand.MAIN_HAND, deity);
            var program = card.get(SpaceAgeComponents.ROBOT_PROGRAM.get());
            test.assertTrue(program.actions().getFirst().deity().orElseThrow().equals(deity.getUUID()), "Card targets this individual");
            var distant = deity.blockPosition().above(12).east(32);
            test.assertTrue(deity.restraint.claim(distant, true) >= 0, "A chain reaches a deity 32 blocks away");
            deity.restraint.release(distant);
            test.assertTrue(deity.restraint.claim(distant.east(6), true) < 0, "A chain cannot reach beyond the armor");
            var arms = new RobotArmBlockEntity[4];
            for (int i = 0; i < arms.length; i++) {
                var pos = test.absolutePos(new BlockPos(2 + 6 * (i % 2), 33, 2 + 6 * (i / 2)));
                var state = SpaceAgeBlocks.ROBOT_ARM.get().defaultBlockState();
                placed.add(pos);
                level.setBlock(pos, state, 3);
                var arm = (RobotArmBlockEntity) level.getBlockEntity(pos);
                arms[i] = arm;
                for (var offset : arm.getCorePositions()) {
                    var core = pos.offset(Geometry.rotatePosition(offset, arm.getFacingForMultiblock()));
                    placed.add(core);
                    level.setBlock(core, BlockContent.MACHINE_CORE_1.get().defaultBlockState(), 3);
                }
                test.assertTrue(arm.initMultiblock(state), "Arm assembles");
                arm.energyStorage.set(100_000);
                if (i == 0) {
                    arm.inventory.set(0, ItemResource.of(card), 1);
                    test.assertTrue(arm.loadCard() && arm.restart(), "Load restraint program");
                } else {
                    var hit = new BlockHitResult(pos.getCenter(), Direction.UP, pos, false);
                    player.gameMode.useItemOn(player, level, card, InteractionHand.MAIN_HAND, hit);
                    test.assertTrue(arm.running && arm.program.equals(program), "Click starts containment immediately");
                    test.assertTrue(program.equals(card.get(SpaceAgeComponents.ROBOT_PROGRAM.get())), "Card remains reusable");
                }
                arm.repeat = true;
                tick(arm, 1);
                test.assertTrue(deity.restraint.count() == i, "Approach reserves without holding");
                tick(arm, 30);
                test.assertTrue(deity.restraint.count() == i + 1, "Each arm secures a distinct grip");
            }
            var arm = arms[0];
            var power = arm.energyStorage.getAmountAsInt();
            var grip = arm.visual;
            tick(arm, 12);
            test.assertTrue(arm.visual == grip && grip.slot() >= 0, "A steady grip needs no new motion samples");
            test.assertTrue(arm.energyStorage.getAmountAsInt() < power, "Holding consumes energy");
            arm.energyStorage.set(0);
            tick(arm, 1);
            test.assertTrue(deity.restraint.count() == 3 && !arm.visual.active() && arm.visual.slot() == -1,
                    "Unpowered arm releases and clears its chain immediately");
            arm.energyStorage.set(100_000);
            tick(arm, 32);
            test.assertTrue(deity.restraint.count() == 4, "Repeat reacquires");
            // Same direct destruction path as the deity's beam.
            for (int i = 0; i < 2; i++) {
                var cores = List.copyOf(arms[i].getConnectedCores());
                var hit = i == 0 ? arms[i].getBlockPos() : cores.getFirst();
                test.assertTrue(level.destroyBlock(hit, false, deity), "Beam removes the struck block");
                for (var core : cores) {
                    if (!core.equals(hit))
                        test.assertTrue(!level.getBlockState(core).getValue(MachineCoreBlock.USED), "Surviving cores become visible");
                }
            }
            test.assertTrue(!level.getBlockState(arms[1].getBlockPos()).getValue(MultiblockMachine.ASSEMBLED), "Core hit disassembles arm");
            test.succeed();
        } finally {
            deity.discard();
            for (var pos : placed) level.removeBlock(pos, false);
            player.getTextFilter().leave();
        }
    }

    public static void playback(GameTestHelper test) {

        var level = test.getLevel();
        var pos = test.absolutePos(new BlockPos(2, 3, 2));
        var unassembled = SpaceAgeBlocks.ROBOT_ARM.get().defaultBlockState();
        level.setBlock(pos, unassembled, 3);
        var arm = (RobotArmBlockEntity) level.getBlockEntity(pos);
        for (var offset : arm.getCorePositions()) {
            var corePos = pos.offset(Geometry.rotatePosition(offset, arm.getFacingForMultiblock()));
            level.setBlock(corePos, BlockContent.MACHINE_CORE_1.get().defaultBlockState(), 3);
        }
        test.assertTrue(arm.initMultiblock(unassembled), "Robot arm assembles with connected cores");
        var state = level.getBlockState(pos);
        var outline = CollisionShapes.getOutlineShape(state);
        test.assertTrue(outline != null && outline.bounds().maxX > 1, "Addon collision asset supplies the full machine outline");
        var shape = state.getShape(level, pos);
        test.assertTrue(!shape.isEmpty() && Shapes.joinIsNotEmpty(shape, Shapes.block(), BooleanOp.NOT_SAME),
                "Controller targeting uses its authored collision section");
        test.assertTrue(!Shapes.joinIsNotEmpty(shape, state.getCollisionShape(level, pos), BooleanOp.NOT_SAME),
                "Targeting and physical collision use the same authored shape");
        test.assertTrue(CollisionShapes.getOutlineShape(state.setValue(MultiblockMachine.ASSEMBLED, false)) == null,
                "Packaged blocks retain their single-block outline");
        var range = RobotArmBlockEntity.RANGE;
        test.assertTrue(arm.inRange(pos.above().east(range)), "Work area reaches its calculated horizontal radius");
        test.assertTrue(arm.inRange(pos.above().below(range)), "Work area is centred one block above the controller");
        test.assertTrue(!arm.inRange(pos.above().east(range + 1)), "Work area excludes positions beyond maximum reach");
        var target = pos.offset(3, 0, 0);
        var lever = pos.offset(3, 0, 1);
        level.setBlock(target.below(), Blocks.STONE.defaultBlockState(), 3);
        level.setBlock(lever.below(), Blocks.STONE.defaultBlockState(), 3);
        level.setBlock(lever, Blocks.LEVER.defaultBlockState().setValue(BlockStateProperties.ATTACH_FACE, AttachFace.FLOOR), 3);
        arm.program = new RobotProgram(Optional.of(GlobalPos.of(level.dimension(), pos)), List.of(
                action(Kind.PLACE, target, new ItemStack(Items.DIRT)),
                action(Kind.DESTROY, target, ItemStack.EMPTY),
                action(Kind.INTERACT, lever, ItemStack.EMPTY)));
        arm.inventory.set(1, ItemResource.of(Items.DIRT), 1);
        arm.running = true;
        tick(arm, 1);
        test.assertTrue(arm.status.equals("no_energy") && arm.inventory.getItem(1).is(Items.DIRT),
                "Unpowered arm leaves the requested item in storage");
        arm.energyStorage.set(100_000);
        tick(arm, 1);
        var pickup = arm.visual;
        tick(arm, 3);
        test.assertTrue(arm.visual == pickup && pickup.active(), "Movement between samples reuses the pickup visual");
        tick(arm, 1);
        test.assertTrue(arm.visual.elapsed() == 5 && arm.visual.held() == pickup.held(), "Motion correction reuses unchanged cargo");
        tick(arm, 23);
        test.assertTrue(arm.visual.phase() == RobotArmBlockEntity.Phase.WORK && arm.inventory.getItem(1).isEmpty(), "Placement reserves exactly one item");
        var saved = arm.saveWithFullMetadata(level.registryAccess());
        var restored = (RobotArmBlockEntity) BlockEntity.loadStatic(pos, state, saved, level.registryAccess());
        test.assertTrue(restored != null, "Robot state loads");
        restored.setLevel(level);
        level.setBlockEntity(restored);
        arm = restored;
        tick(arm, 2);
        test.assertTrue(level.getBlockState(target).is(Blocks.DIRT), "Reloaded arm completes placement");
        test.assertTrue(!arm.visual.returnToWarp(), "Placement stays at the target before harvesting");
        arm.running = false;
        var before = arm.energyStorage.getAmountAsLong();
        tick(arm, 10);
        test.assertTrue(before == arm.energyStorage.getAmountAsLong(), "Paused arm spends no energy");
        arm.running = true;
        tick(arm, 2);
        test.assertTrue(arm.visual.start().equals(target), "Next action starts at the preceding target");
        tick(arm, 140);
        test.assertTrue(!arm.running && level.getBlockState(target).isAir(), "Playbook finishes and harvests target");
        test.assertTrue(arm.inventory.getStacks().stream().filter(stack -> stack.is(Items.DIRT)).mapToInt(ItemStack::getCount).sum() == 1,
                "Harvest returns exactly one item");
        test.assertTrue(level.getBlockState(lever).getValue(BlockStateProperties.POWERED), "Generic interaction toggles lever");

        var buffer = new RegistryFriendlyByteBuf(Unpooled.buffer(), level.registryAccess(), ConnectionType.NEOFORGE);
        var codec = NetworkManager.getAutoCodec(RobotArmBlockEntity.Visual.class);
        codec.encode(buffer, arm.visual);
        test.assertTrue(((RobotArmBlockEntity.Visual) codec.decode(buffer)).target().equals(arm.visual.target()), "Visual data has a valid network codec");
        buffer.release();

        arm.program = arm.program.withActions(List.of(action(Kind.INTERACT, lever, ItemStack.EMPTY).withMatch(Match.BLOCK)));
        arm.restart();
        tick(arm, 1);
        test.assertTrue(arm.status.equals("wrong_block") && level.getBlockState(lever).getValue(BlockStateProperties.POWERED),
                "Block match waits while the target is a different block");
        var unpowered = level.getBlockState(lever).setValue(BlockStateProperties.POWERED, false);
        var exact = new Action(Kind.INTERACT, lever, unpowered, Direction.UP, new Vec3(.5, .5, .5), ItemStack.EMPTY, 0, 0, false, Match.STATE);
        arm.program = arm.program.withActions(List.of(exact));
        arm.restart();
        tick(arm, 1);
        test.assertTrue(arm.status.equals("wrong_block"), "State match waits while the lever has a different powered state");
        arm.program = arm.program.withActions(List.of(exact.withMatch(Match.BLOCK)));
        arm.restart();
        tick(arm, 65);
        test.assertTrue(!arm.running && !level.getBlockState(lever).getValue(BlockStateProperties.POWERED),
                "Block match accepts the same block with different properties");

        level.setBlock(pos.west(), Blocks.REDSTONE_BLOCK.defaultBlockState(), 3);
        arm.cycleRedstoneMode();
        arm.cycleRedstoneMode();
        tick(arm, 1);
        test.assertTrue(!arm.running, "Switching to pulse mode while powered does not manufacture an edge");
        level.setBlock(pos.west(), Blocks.AIR.defaultBlockState(), 3);
        tick(arm, 1);
        arm.repeat = true;
        level.setBlock(pos.west(), Blocks.REDSTONE_BLOCK.defaultBlockState(), 3);
        tick(arm, 130);
        test.assertTrue(!arm.running && level.getBlockState(lever).getValue(BlockStateProperties.POWERED),
                "Cycle-on-pulse runs once even with repeat enabled and a sustained signal");
        var coreInput = pos.above(2);
        level.setBlock(coreInput, Blocks.REDSTONE_BLOCK.defaultBlockState(), 3);
        level.setBlock(pos.west(), Blocks.AIR.defaultBlockState(), 3);
        test.assertTrue(!level.hasNeighborSignal(pos) && level.hasNeighborSignal(pos.above()), "Only the core receives the signal");
        tick(arm, 130);
        test.assertTrue(!arm.running && level.getBlockState(lever).getValue(BlockStateProperties.POWERED),
                "Moving power from the controller to a core does not trigger a second cycle");
        level.setBlock(coreInput, Blocks.AIR.defaultBlockState(), 3);
        tick(arm, 1);
        level.setBlock(coreInput, Blocks.REDSTONE_BLOCK.defaultBlockState(), 3);
        tick(arm, 130);
        test.assertTrue(!arm.running && !level.getBlockState(lever).getValue(BlockStateProperties.POWERED),
                "A fresh signal at a connected core triggers exactly one cycle");
        level.setBlock(coreInput, Blocks.AIR.defaultBlockState(), 3);
        tick(arm, 1);

        arm.repeat = false;
        arm.cycleRedstoneMode();
        arm.program = arm.program.withActions(List.of(action(Kind.DESTROY, target, ItemStack.EMPTY)));
        level.setBlock(target, Blocks.DIRT.defaultBlockState(), 3);
        for (int slot = 1; slot < arm.getInventorySize(); slot++)
            arm.inventory.set(slot, ItemResource.of(Items.COBBLESTONE), 64);
        arm.restart();
        tick(arm, 85);
        test.assertTrue(arm.status.equals("inventory_full") && level.getBlockState(target).isAir() && arm.visual.held().is(Items.DIRT),
                "Harvest remains in the gripper when storage is full");
        var waitingPower = arm.energyStorage.getAmountAsLong();
        tick(arm, 2);
        test.assertTrue(arm.energyStorage.getAmountAsLong() < waitingPower && arm.status.equals("inventory_full"),
                "Holding a blocked deposit still uses power between attempts");
        arm.inventory.set(1, ItemResource.EMPTY, 0);
        tick(arm, 1);
        test.assertTrue(arm.inventory.getItem(1).is(Items.DIRT) && !arm.running, "Freeing storage deposits the pending harvest once");

        arm.inventory.set(2, ItemResource.EMPTY, 0);
        level.setBlock(target, Blocks.STONE.defaultBlockState(), 3);
        arm.restart();
        tick(arm, 33);
        test.assertTrue(arm.visual.phase() == RobotArmBlockEntity.Phase.WORK && arm.visual.duration() == 24,
                "Stone hardness lengthens only the harvesting phase");
        tick(arm, 23);
        test.assertTrue(level.getBlockState(target).is(Blocks.STONE), "Harder block survives until harvesting completes");
        tick(arm, 29);
        test.assertTrue(level.getBlockState(target).isAir() && !arm.running, "Hardness-scaled harvest completes and deposits");
        test.assertTrue(arm.inventory.getStacks().stream().anyMatch(stack -> stack.is(Items.COBBLESTONE)), "Plain harvesting uses normal stone loot");

        arm.silkTouch = true;
        arm.inventory.set(3, ItemResource.EMPTY, 0);
        level.setBlock(target, Blocks.STONE.defaultBlockState(), 3);
        arm.restart();
        tick(arm, 85);
        test.assertTrue(level.getBlockState(target).isAir() && arm.inventory.getStacks().stream().anyMatch(stack -> stack.is(Items.STONE)),
                "Silk touch addon harvests stone as stone: " + arm.status);
        arm.silkTouch = false;

        arm.program = arm.program.withActions(List.of(action(Kind.PLACE, target, new ItemStack(Items.DIRT))));
        level.setBlock(target, Blocks.STONE.defaultBlockState(), 3);
        arm.restart();
        tick(arm, 1);
        test.assertTrue(arm.status.equals("occupied") && arm.inventory.getItem(1).getCount() == 1,
                "Blocked placement waits without consuming its item");
        level.setBlock(target, Blocks.AIR.defaultBlockState(), 3);
        tick(arm, 4);
        test.assertTrue(arm.status.equals("occupied"), "Blocked placements wait between checks");
        tick(arm, 1);
        test.assertTrue(arm.visual.active() && arm.inventory.getItem(1).isEmpty(), "A cleared target is retried after five ticks");
        level.setBlock(target, Blocks.STONE.defaultBlockState(), 3);
        arm.restart();
        tick(arm, 1);
        arm.skipBlocked = true;
        tick(arm, 1);
        test.assertTrue(!arm.running && arm.inventory.getItem(1).getCount() == 1, "Skip finishes an impossible action without consuming items");
        test.succeed();
    }

    public static void toolsAndDoors(GameTestHelper test) {

        var level = test.getLevel();
        var pos = test.absolutePos(new BlockPos(2, 3, 2));
        var target = pos.offset(3, 0, 0);
        var state = SpaceAgeBlocks.ROBOT_ARM.get().defaultBlockState().setValue(MultiblockMachine.ASSEMBLED, true);
        level.setBlock(pos, state, 3);
        var arm = (RobotArmBlockEntity) level.getBlockEntity(pos);
        arm.energyStorage.set(100_000);

        level.setBlock(target.below(), Blocks.STONE.defaultBlockState(), 3);
        level.setBlock(target, BlockContent.INDUSTRIAL_DOOR.get().defaultBlockState(), 3);
        level.setBlock(target.above(), BlockContent.INDUSTRIAL_DOOR_HINGE.get().defaultBlockState(), 3);
        arm.program = new RobotProgram(Optional.of(GlobalPos.of(level.dimension(), pos)), List.of(
                action(Kind.DESTROY, target.above(), ItemStack.EMPTY)));
        arm.restart();
        tick(arm, 150);
        test.assertTrue(level.getBlockState(target).isAir() && level.getBlockState(target.above()).isAir(),
                "Player breaking removes both industrial door sections when targeting the hinge");
        test.assertTrue(arm.inventory.getStacks().stream().filter(stack -> stack.is(BlockContent.INDUSTRIAL_DOOR.get().asItem()))
                .mapToInt(ItemStack::getCount).sum() == 1, "Door cleanup returns exactly one door");
        arm.inventory.set(1, ItemResource.EMPTY, 0);

        var pipe = BlockContent.ITEM_PIPE.get().defaultBlockState();
        level.setBlock(target.east(), pipe.setValue(GenericPipeBlock.WEST, 1), 3);
        level.setBlock(target, pipe.setValue(GenericPipeBlock.EAST, 1), 3);
        arm.inventory.set(1, ItemResource.of(ItemContent.WRENCH.get()), 1);
        var wrenchAction = new Action(Kind.INTERACT, target, level.getBlockState(target), Direction.EAST,
                new Vec3(1, .5, .5), new ItemStack(ItemContent.WRENCH.get()), 90, 0, false, Match.IGNORE);
        arm.program = arm.program.withActions(List.of(wrenchAction));
        arm.restart();
        tick(arm, 28);
        test.assertTrue(arm.visual.held().is(ItemContent.WRENCH.get()), "The real inventory wrench is available for rendering");
        tick(arm, 30);
        test.assertTrue(level.getBlockState(target).getValue(GenericPipeBlock.EAST) == 0
                        && level.getBlockState(target.east()).getValue(GenericPipeBlock.WEST) == 0,
                "Recorded wrench hit disconnects the selected pipe side");
        arm.restart();
        tick(arm, 58);
        test.assertTrue(level.getBlockState(target).getValue(GenericPipeBlock.EAST) == 1
                        && level.getBlockState(target.east()).getValue(GenericPipeBlock.WEST) == 1,
                "The same block-only wrench action reconnects the pipe after its cooldown: " + arm.status + " " + level.getBlockState(target) + " / " + level.getBlockState(target.east()));

        var sneakingWrench = new Action(Kind.INTERACT, target, level.getBlockState(target), Direction.EAST,
                new Vec3(1, .5, .5), new ItemStack(ItemContent.WRENCH.get()), 90, 0, true, Match.IGNORE);
        arm.program = arm.program.withActions(List.of(sneakingWrench));
        arm.restart();
        tick(arm, 58);
        test.assertTrue(level.getBlockState(target).isAir() && arm.inventory.getItem(1).is(ItemContent.WRENCH.get()),
                "Sneaking item use is replayed, so Shift-wrench dismantles instead of toggling a pipe side");

        level.setBlock(target.east(), Blocks.AIR.defaultBlockState(), 3);
        level.setBlock(target, Blocks.OAK_LOG.defaultBlockState(), 3);
        var player = recordingPlayer(level);
        var card = new ItemStack(SpaceAgeItems.ACTION_CARD.get());
        player.setItemInHand(InteractionHand.OFF_HAND, card);
        player.setItemInHand(InteractionHand.MAIN_HAND, new ItemStack(Items.IRON_AXE));
        ActionCardItem.bind(player, card, arm);
        var hit = new BlockHitResult(target.getCenter(), Direction.UP, target, false);
        player.setShiftKeyDown(true);
        player.gameMode.useItemOn(player, level, player.getMainHandItem(), InteractionHand.MAIN_HAND, hit);
        test.runAfterDelay(1, () -> {
            try {
                var recorded = card.get(SpaceAgeComponents.ROBOT_PROGRAM.get());
                test.assertTrue(recorded.actions().size() == 1 && recorded.actions().getFirst().kind() == Kind.INTERACT
                                && recorded.actions().getFirst().item().is(Items.IRON_AXE) && recorded.actions().getFirst().sneaking(),
                        "Shift-axe stripping records an item interaction and its sneaking state");
                var axe = new ItemStack(Items.IRON_AXE);
                axe.setDamageValue(17);
                level.setBlock(pos, state, 3);
                arm.inventory.set(1, ItemResource.of(axe), 1);
                level.setBlock(target, Blocks.BIRCH_LOG.defaultBlockState(), 3);
                arm.program = recorded;
                arm.restart();
                tick(arm, 28);
                test.assertTrue(arm.visual.held().getDamageValue() == 17, "Rendering uses the actual tool rather than the recorded snapshot");
                tick(arm, 30);
                test.assertTrue(level.getBlockState(target).is(Blocks.STRIPPED_BIRCH_LOG)
                                && arm.inventory.getItem(1).getDamageValue() == 18,
                        "Recorded axe use transforms the new block and returns the damaged tool");
                arm.inventory.set(1, ItemResource.EMPTY, 0);
                level.setBlock(target, Blocks.OAK_LOG.defaultBlockState(), 3);
                arm.restart();
                tick(arm, 1);
                test.assertTrue(arm.status.equals("missing_item") && level.getBlockState(target).is(Blocks.OAK_LOG),
                        "A recorded tool interaction requires the tool in inventory");
                arm.inventory.set(1, ItemResource.of(axe), 1);
                tick(arm, 1);
                test.assertTrue(arm.visual.active() && arm.visual.held().is(Items.IRON_AXE), "Restocking wakes a blocked pickup immediately");
                test.assertTrue(card.get(SpaceAgeComponents.ROBOT_PROGRAM.get()).actions().size() == 1,
                        "Robot replay does not record itself");
                test.succeed();
            } finally {
                player.getTextFilter().leave();
            }
        });
    }

    public static void bonemeal(GameTestHelper test) {

        var level = test.getLevel();
        var pos = test.absolutePos(new BlockPos(2, 3, 2));
        var target = pos.east(3);
        var state = SpaceAgeBlocks.ROBOT_ARM.get().defaultBlockState().setValue(MultiblockMachine.ASSEMBLED, true);
        level.setBlock(pos, state, 3);
        var arm = (RobotArmBlockEntity) level.getBlockEntity(pos);
        arm.energyStorage.set(100_000);
        level.setBlock(target.below(), Blocks.FARMLAND.defaultBlockState(), 3);
        level.setBlock(target, Blocks.WHEAT.defaultBlockState(), 3);
        var player = recordingPlayer(level);
        var card = new ItemStack(SpaceAgeItems.ACTION_CARD.get());
        player.setItemInHand(InteractionHand.OFF_HAND, card);
        player.setItemInHand(InteractionHand.MAIN_HAND, new ItemStack(Items.BONE_MEAL));
        ActionCardItem.bind(player, card, arm);
        var hit = new BlockHitResult(target.getCenter(), Direction.UP, target, false);
        var result = player.gameMode.useItemOn(player, level, player.getMainHandItem(), InteractionHand.MAIN_HAND, hit);
        test.assertTrue(result.consumesAction(), "Recording bonemeal grows immature wheat");
        var menu = player.containerMenu;
        player.gameMode.useItemOn(player, level, card, InteractionHand.OFF_HAND, hit);
        card.use(level, player, InteractionHand.OFF_HAND);
        test.assertTrue(player.containerMenu == menu, "Offhand recording card must not open its GUI after main-hand use");
        level.setBlock(target, Blocks.WHEAT.defaultBlockState().setValue(BlockStateProperties.AGE_7, 7), 3);
        player.setItemInHand(InteractionHand.MAIN_HAND, new ItemStack(Items.BONE_MEAL));
        var noOp = player.gameMode.useItemOn(player, level, player.getMainHandItem(), InteractionHand.MAIN_HAND, hit);
        test.assertTrue(!noOp.consumesAction(), "Bonemeal on mature wheat is a no-op click");
        test.runAfterDelay(1, () -> {
            try {
                var recorded = card.get(SpaceAgeComponents.ROBOT_PROGRAM.get());
                test.assertTrue(recorded.actions().size() == 2 && recorded.actions().stream().allMatch(action ->
                                action.kind() == Kind.INTERACT && action.item().is(Items.BONE_MEAL)),
                        "Both effective and no-op bonemeal clicks record as item use");
                level.setBlock(pos, state, 3);
                level.setBlock(target, Blocks.WHEAT.defaultBlockState(), 3);
                arm.inventory.set(1, ItemResource.of(Items.BONE_MEAL), 2);
                arm.program = recorded.withActions(List.of(recorded.actions().getFirst()));
                arm.restart();
                tick(arm, 58);
                test.assertTrue(level.getBlockState(target).getValue(BlockStateProperties.AGE_7) > 0,
                        "Robot bonemeal replay grows fresh wheat: " + arm.status);
                test.assertTrue(!arm.running && arm.inventory.getItem(1).getCount() == 1,
                        "Successful bonemeal consumes one item and finishes playback");
                level.setBlock(target, Blocks.WHEAT.defaultBlockState().setValue(BlockStateProperties.AGE_7, 7), 3);
                var lever = target.east();
                level.setBlock(lever.below(), Blocks.STONE.defaultBlockState(), 3);
                level.setBlock(lever, Blocks.LEVER.defaultBlockState().setValue(BlockStateProperties.ATTACH_FACE, AttachFace.FLOOR), 3);
                var fertilize = recorded.actions().getLast();
                arm.program = recorded.withActions(List.of(fertilize, fertilize, action(Kind.INTERACT, lever, ItemStack.EMPTY)));
                arm.restart();
                tick(arm, 174);
                test.assertTrue(!arm.running && arm.inventory.getItem(1).getCount() == 1,
                        "No-op clicks advance without consuming bonemeal, even with Wait blocked enabled");
                test.assertTrue(level.getBlockState(lever).getValue(BlockStateProperties.POWERED),
                        "Playback reaches the following lever click and executes it once");
                test.succeed();
            } finally {
                player.getTextFilter().leave();
            }
        });
    }

    private static ServerPlayer recordingPlayer(ServerLevel level) {

        // Exercise real-player recording without connecting an unnegotiated modded client.
        var profile = new GameProfile(UUID.randomUUID(), "robot-recording-test");
        var player = new ServerPlayer(level.getServer(), level, profile, ClientInformation.createDefault());
        new ServerGamePacketListenerImpl(level.getServer(), new Connection(PacketFlow.SERVERBOUND), player,
                CommonListenerCookie.createInitial(profile, false)) {
            @Override
            public void send(Packet<?> packet) {
            }

            @Override
            public void send(Packet<?> packet, ChannelFutureListener listener) {
            }
        };
        return player;
    }

    private static Action action(Kind kind, BlockPos pos, ItemStack item) {

        return new Action(kind, pos, Blocks.DIRT.defaultBlockState(), Direction.UP, new Vec3(.5, .5, .5), item,
                0, 0, false, Match.IGNORE);
    }

    private static void tick(RobotArmBlockEntity arm, int count) {

        for (int i = 0; i < count; i++)
            arm.serverTick((ServerLevel) arm.getLevel(), arm.getBlockPos(), arm.getBlockState(), arm);
    }
}
