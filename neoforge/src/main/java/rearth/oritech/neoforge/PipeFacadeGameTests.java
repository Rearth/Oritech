package rearth.oritech.neoforge;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.piston.PistonBaseBlock;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.Vec3;
import net.neoforged.fml.ModList;
import net.neoforged.neoforge.common.CommonHooks;
import net.neoforged.neoforge.common.util.TriState;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;
import rearth.oritech.Oritech;
import rearth.oritech.block.blocks.pipes.FramedPipe;
import rearth.oritech.block.blocks.pipes.PipeFacade;
import rearth.oritech.block.entity.pipes.ItemPipeInterfaceEntity;
import rearth.oritech.block.entity.pipes.PipeFacadeBlockEntity;
import rearth.oritech.init.BlockContent;

import java.util.List;

@GameTestHolder(Oritech.MOD_ID)
@PrefixGameTestTemplate(false)
public final class PipeFacadeGameTests {
    private PipeFacadeGameTests() {}

    @GameTest(template = "empty_test")
    public static void facadeSurvivesPipeConnectionChanges(GameTestHelper helper) {
        var pipe = new BlockPos(2, 1, 2);
        var barrel = pipe.east();
        var level = helper.getLevel();
        var absolutePipe = helper.absolutePos(pipe);
        var player = helper.makeMockPlayer(GameType.SURVIVAL);
        var logs = new ItemStack(Items.OAK_LOG, 3);

        helper.setBlock(pipe, BlockContent.FRAMED_ITEM_PIPE);
        player.setItemInHand(InteractionHand.MAIN_HAND, logs);
        helper.useBlock(pipe, player);
        helper.assertValueEqual(logs.getCount(), 2, "Applying the facade consumes one block");
        var facade = getFacade(level.getBlockEntity(absolutePipe));
        helper.assertTrue(facade != null && facade.material().is(Blocks.OAK_LOG), "The framed pipe has an oak facade");
        helper.assertValueEqual(facade.material().getValue(BlockStateProperties.AXIS), Direction.Axis.Z,
                "The facade uses the clicked face to orient the log");

        helper.useBlock(pipe, player);
        helper.assertValueEqual(logs.getCount(), 2, "Cycling the facade preserves the held block");
        var rotated = getFacade(level.getBlockEntity(absolutePipe));
        helper.assertTrue(rotated != null && rotated.material() != facade.material(), "The facade orientation cycles");

        helper.setBlock(barrel, Blocks.BARREL);
        helper.assertBlockPresent(BlockContent.FRAMED_ITEM_PIPE_CONNECTION, pipe);
        helper.assertTrue(FramedPipe.connected(level.getBlockState(absolutePipe), Direction.EAST),
                "The painted pipe connects to the barrel");
        assertSavedFacade(helper, absolutePipe, rotated);

        helper.setBlock(barrel, Blocks.AIR);
        helper.assertBlockPresent(BlockContent.FRAMED_ITEM_PIPE, pipe);
        assertSavedFacade(helper, absolutePipe, rotated);

        player.setItemInHand(InteractionHand.MAIN_HAND, ItemStack.EMPTY);
        helper.useBlock(pipe, player);
        helper.assertTrue(getFacade(level.getBlockEntity(absolutePipe)) != null, "An empty hand alone leaves the facade in place");

        player.setShiftKeyDown(true);
        player.setItemInHand(InteractionHand.MAIN_HAND, new ItemStack(Items.STICK));
        helper.useBlock(pipe, player);
        helper.assertTrue(getFacade(level.getBlockEntity(absolutePipe)) != null, "Sneaking with a stick leaves the facade in place");

        player.setItemInHand(InteractionHand.MAIN_HAND, ItemStack.EMPTY);
        player.setItemInHand(InteractionHand.OFF_HAND, new ItemStack(Items.TORCH));
        var create = ModList.get().isLoaded("create");
        if (!create) {
            var hit = new BlockHitResult(Vec3.atCenterOf(absolutePipe), Direction.NORTH, absolutePipe, false);
            var click = CommonHooks.onRightClickBlock(player, InteractionHand.MAIN_HAND, absolutePipe, hit);
            helper.assertValueEqual(click.getUseBlock(), TriState.TRUE, "An offhand torch does not block removal");
        }
        helper.useBlock(pipe, player);
        if (create) {
            helper.assertTrue(getFacade(level.getBlockEntity(absolutePipe)) != null, "Create requires the wrench");
            player.setShiftKeyDown(false);
            var wrench = BuiltInRegistries.ITEM.get(ResourceLocation.fromNamespaceAndPath("create", "wrench"));
            player.setItemInHand(InteractionHand.MAIN_HAND, new ItemStack(wrench));
            helper.useBlock(pipe, player);
        }
        helper.assertTrue(getFacade(level.getBlockEntity(absolutePipe)) == null, "The facade is removed");
        helper.assertValueEqual(player.getInventory().countItem(Items.OAK_LOG), 1, "Removal returns the consumed log");

        helper.setBlock(pipe, Blocks.AIR);
        helper.setBlock(barrel, Blocks.BARREL);
        helper.setBlock(pipe, BlockContent.FRAMED_ITEM_PIPE);
        helper.assertBlockPresent(BlockContent.FRAMED_ITEM_PIPE_CONNECTION, pipe);
        helper.assertTrue(level.getChunkAt(absolutePipe).getBlockEntity(absolutePipe) instanceof ItemPipeInterfaceEntity,
                "Placing a pipe against the barrel keeps its interface entity");
        helper.succeed();
    }

    @GameTest(template = "empty_test")
    public static void facadeDropsOnlyForFramedPipes(GameTestHelper helper) {
        var pos = new BlockPos(2, 1, 2);
        var player = helper.makeMockPlayer(GameType.SURVIVAL);
        player.setItemInHand(InteractionHand.MAIN_HAND, new ItemStack(Items.STONE, 2));
        helper.setBlock(pos, BlockContent.ITEM_PIPE);
        var level = helper.getLevel();
        var absolute = helper.absolutePos(pos);
        var hit = new BlockHitResult(Vec3.atCenterOf(absolute), Direction.NORTH, absolute, false);
        var result = level.getBlockState(absolute).useItemOn(player.getMainHandItem(), level, player, InteractionHand.MAIN_HAND, hit);
        helper.assertFalse(result.consumesAction(), "An ordinary pipe leaves block placement to the held item");

        helper.setBlock(pos, BlockContent.FRAMED_ITEM_PIPE);
        helper.assertTrue(PistonBaseBlock.isPushable(level.getBlockState(absolute), level, absolute,
                Direction.EAST, false, Direction.EAST), "A bare framed pipe remains pushable");
        helper.useBlock(pos, player);
        helper.assertValueEqual(player.getMainHandItem().getCount(), 1, "The framed variant takes one block");
        helper.assertFalse(PistonBaseBlock.isPushable(level.getBlockState(absolute), level, absolute,
                Direction.EAST, false, Direction.EAST), "A facade stays with its pipe when a piston tries to push it");
        level.destroyBlock(absolute, true);
        helper.succeedWhen(() -> helper.assertItemEntityCountIs(Items.STONE, pos, 1.5, 1));
    }

    @GameTest(template = "empty_test")
    public static void allFramedPipesSupportCreativeFacades(GameTestHelper helper) {
        var player = helper.makeMockPlayer(GameType.CREATIVE);
        var pos = new BlockPos(2, 1, 2);
        var absolute = helper.absolutePos(pos);
        for (var block : List.of(BlockContent.FRAMED_ITEM_PIPE, BlockContent.FRAMED_ENERGY_PIPE,
          BlockContent.FRAMED_FLUID_PIPE, BlockContent.FRAMED_SUPERCONDUCTOR)) {
            helper.setBlock(pos, block);
            var held = new ItemStack(Items.GLASS);
            player.setItemInHand(InteractionHand.MAIN_HAND, held);
            helper.useBlock(pos, player);
            var facade = getFacade(helper.getLevel().getBlockEntity(absolute));
            helper.assertTrue(facade != null && facade.material().is(Blocks.GLASS), "Glass covers " + block);
            helper.assertTrue(held.getCount() == 1 && facade.consumedItem().isEmpty(), "Creative covers cost and drop nothing");
            assertSavedFacade(helper, absolute, facade);
            helper.setBlock(pos, Blocks.AIR);
        }
        helper.succeed();
    }

    @GameTest(template = "empty_test")
    public static void facadeUpdatesOnlySyncTheAppearance(GameTestHelper helper) {
        var pos = new BlockPos(2, 1, 2);
        var absolute = helper.absolutePos(pos);
        var level = helper.getLevel();
        var registries = level.registryAccess();
        helper.setBlock(pos, BlockContent.FRAMED_ITEM_PIPE);
        var pipe = (PipeFacadeBlockEntity) level.getBlockEntity(absolute);
        var copy = new PipeFacadeBlockEntity(absolute, pipe.getBlockState());

        var player = helper.makeMockPlayer(GameType.SURVIVAL);
        var chest = new ItemStack(Items.CHEST);
        player.setItemInHand(InteractionHand.MAIN_HAND, chest);
        // Check the pipe interaction alone, before vanilla places the rejected chest next to it.
        var hit = new BlockHitResult(Vec3.atCenterOf(absolute), Direction.NORTH, absolute, false);
        var result = pipe.getBlockState().useItemOn(chest, level, player, InteractionHand.MAIN_HAND, hit);
        helper.assertTrue(!result.consumesAction() && pipe.getFacade() == null && chest.getCount() == 1,
          "Containers cannot be used as covers");

        player.setItemInHand(InteractionHand.MAIN_HAND, new ItemStack(Items.STONE));
        helper.useBlock(pos, player);
        copy.loadWithComponents(pipe.getUpdateTag(registries), registries);
        helper.assertTrue(copy.getFacade() != null && copy.getFacade().material().is(Blocks.STONE)
          && copy.getFacade().consumedItem().isEmpty(), "Clients only receive the material");

        pipe.setFacade(null);
        copy.loadWithComponents(pipe.getUpdateTag(registries), registries);
        helper.assertTrue(copy.getFacade() == null, "Removal clears the previous client material");
        helper.succeed();
    }

    private static PipeFacade getFacade(BlockEntity entity) {
        return entity instanceof PipeFacadeBlockEntity pipe ? pipe.getFacade() : null;
    }

    private static void assertSavedFacade(GameTestHelper helper, BlockPos pos, PipeFacade expected) {
        var level = helper.getLevel();
        var entity = level.getBlockEntity(pos);
        var facade = getFacade(entity);
        helper.assertTrue(facade != null && facade.material() == expected.material(), "The pipe swap preserves its facade");
        var registries = level.registryAccess();
        var loaded = BlockEntity.loadStatic(pos, level.getBlockState(pos), entity.saveWithFullMetadata(registries), registries);
        var savedFacade = getFacade(loaded);
        helper.assertTrue(savedFacade != null && savedFacade.material() == expected.material()
                && ItemStack.matches(savedFacade.consumedItem(), expected.consumedItem()), "The facade survives saving and loading");
    }
}
