package rearth.oritech.block.blocks.interaction;

import com.mojang.serialization.Codec;
import com.mojang.serialization.MapCodec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.util.RandomSource;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.context.BlockPlaceContext;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.ItemLike;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.LevelAccessor;
import net.minecraft.world.level.LevelReader;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.CropBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.StateDefinition;
import net.minecraft.world.level.block.state.properties.IntegerProperty;
import net.minecraft.world.phys.shapes.CollisionContext;
import net.minecraft.world.phys.shapes.VoxelShape;
import net.neoforged.neoforge.common.CommonHooks;
import org.jspecify.annotations.Nullable;
import rearth.oritech.init.BlockContent;

/**
 * Grows from the root and copies the age and rotation to each section of the stalk.
 * The top section supplies the ripe harvest for both players and the Destroyer.
 */
public final class CornCropBlock extends CropBlock {

    public static final int RIPE_AGE = 10;
    public static final IntegerProperty AGE = IntegerProperty.create("age", 0, RIPE_AGE);
    public static final IntegerProperty SECTION = IntegerProperty.create("section", 0, 2);
    public static final IntegerProperty ROTATION = IntegerProperty.create("rotation", 0, 2);
    public static final MapCodec<CornCropBlock> CODEC = RecordCodecBuilder.mapCodec(instance -> instance.group(
            Codec.intRange(2, 3).fieldOf("height").forGetter(CornCropBlock::matureHeight),
            propertiesCodec()
    ).apply(instance, CornCropBlock::new));
    private static final float GROWTH_DELAY = 100.0F;
    private static final VoxelShape[] SHAPES = {
            Block.column(8, 0, 4), Block.column(10, 0, 7), Block.column(12, 0, 11),
            Block.column(14, 0, 15), Block.column(14, 0, 16)
    };

    private final int matureHeight;

    public CornCropBlock(int matureHeight, Properties properties) {

        super(properties);
        this.matureHeight = matureHeight;
    }

    @Override
    public MapCodec<CornCropBlock> codec() {

        return CODEC;
    }

    public int matureHeight() {

        return matureHeight;
    }

    public int heightAtAge(int age) {

        if (age < 4) return 1;
        return age < 7 ? 2 : matureHeight;
    }

    @Override
    protected IntegerProperty getAgeProperty() {

        return AGE;
    }

    @Override
    public int getMaxAge() {

        return RIPE_AGE;
    }

    @Override
    protected void createBlockStateDefinition(StateDefinition.Builder<Block, BlockState> builder) {

        builder.add(AGE, SECTION, ROTATION);
    }

    @Override
    public @Nullable BlockState getStateForPlacement(BlockPlaceContext context) {

        // World generation and transformations may place corn on grass. Planting seeds still requires farmland.
        if (context.getLevel().getBlockState(context.getClickedPos().below()).is(Blocks.GRASS_BLOCK)) return null;
        return defaultBlockState().setValue(ROTATION, context.getLevel().getRandom().nextInt(3));
    }

    @Override
    protected boolean mayPlaceOn(BlockState soil, BlockGetter level, BlockPos pos) {

        return super.mayPlaceOn(soil, level, pos)
                || (soil.is(Blocks.GRASS_BLOCK)
                && (this == BlockContent.CORN_TALL.get() || this == BlockContent.CORN_ASTRAL.get()));
    }

    @Override
    protected VoxelShape getShape(BlockState state, BlockGetter level, BlockPos pos, CollisionContext context) {

        return SHAPES[Math.min(getAge(state), SHAPES.length - 1)];
    }

    @Override
    protected boolean canBeReplaced(BlockState state, BlockPlaceContext context) {

        return false;
    }

    @Override
    protected boolean canSurvive(BlockState state, LevelReader level, BlockPos pos) {

        var age = getAge(state);
        var section = state.getValue(SECTION);
        if (section >= heightAtAge(age)) return false;
        var supported = section == 0 ? canRootSurvive(state, level, pos)
                : level.getBlockState(pos.below()) == state.setValue(SECTION, section - 1);
        return supported && (section + 1 == heightAtAge(age)
                || level.getBlockState(pos.above()) == state.setValue(SECTION, section + 1));
    }

    private boolean canRootSurvive(BlockState state, LevelReader level, BlockPos pos) {

        if (this == BlockContent.CORN_RED.get())
            return level.getRawBrightness(pos, 0) >= 5 && mayPlaceOn(level.getBlockState(pos.below()), level, pos.below());
        return super.canSurvive(state, level, pos);
    }

    @Override
    protected boolean isRandomlyTicking(BlockState state) {

        return state.getValue(SECTION) == 0 && super.isRandomlyTicking(state);
    }

    @Override
    protected void randomTick(BlockState state, ServerLevel level, BlockPos pos, RandomSource random) {

        if (!isRandomlyTicking(state) || !level.isAreaLoaded(pos, 1) || level.getRawBrightness(pos, 0) < (this == BlockContent.CORN_RED.get() ? 5 : 9)) return;
        var age = getAge(state);
        if (!hasRoomToGrow(level, pos, age)) return;
        var speed = getGrowthSpeed(state, level, pos);
        if (this == BlockContent.CORN_GOLDEN.get()) speed *= 2;
        if (this == BlockContent.CORN_RED.get()) speed = Math.max(6, speed);
        if (CommonHooks.canCropGrow(level, pos, state, random.nextInt((int) (GROWTH_DELAY / speed) + 1) == 0)) {
            growOneStage(level, pos, state);
            CommonHooks.fireCropGrowPost(level, pos, state);
        }
    }

    @Override
    public boolean isValidBonemealTarget(LevelReader level, BlockPos pos, BlockState state) {

        var age = getAge(state);
        return age < RIPE_AGE && hasRoomToGrow(level, pos.below(state.getValue(SECTION)), age);
    }

    @Override
    public void growCrops(Level level, BlockPos pos, BlockState state) {

        if (isValidBonemealTarget(level, pos, state)) {
            growOneStage(level, pos.below(state.getValue(SECTION)), state);
        }
    }

    private boolean hasRoomToGrow(LevelReader level, BlockPos root, int age) {

        var height = heightAtAge(age);
        if (height == heightAtAge(age + 1)) return true;

        var pos = root.above(height);
        return level.isInsideBuildHeight(pos) && level.isEmptyBlock(pos);
    }

    private void growOneStage(Level level, BlockPos root, BlockState state) {

        placeStalk(level, root, state.setValue(AGE, getAge(state) + 1));
    }

    public boolean canTransform(LevelReader level, BlockPos root, BlockState state) {

        if (!(state.getBlock() instanceof CornCropBlock source) || state.getValue(SECTION) != 0) return false;
        var height = source.heightAtAge(source.getAge(state));
        if (height > matureHeight || !level.isInsideBuildHeight(root.above(matureHeight - 1))) return false;
        for (var section = 1; section < matureHeight; section++) {
            var current = level.getBlockState(root.above(section));
            if (section < height ? current != state.setValue(SECTION, section) : !current.isAir()) return false;
        }
        return true;
    }

    public void placeStalk(LevelAccessor level, BlockPos root, BlockState state) {

        // Update the column together so the neighbor survival checks never see mixed ages.
        for (var section = 0; section < heightAtAge(getAge(state)); section++) {
            level.setBlock(root.above(section), state.setValue(SECTION, section), UPDATE_CLIENTS | UPDATE_KNOWN_SHAPE);
        }
    }

    @Override
    protected ItemLike getBaseSeedId() {

        return asItem();
    }

    @Override
    public BlockState playerWillDestroy(Level level, BlockPos pos, BlockState state, Player player) {

        if (!level.isClientSide() && player.preventsBlockDrops()) {
            var root = pos.below(state.getValue(SECTION));
            for (var section = 0; section < heightAtAge(getAge(state)); section++) {
                var other = root.above(section);
                if (!other.equals(pos) && level.getBlockState(other).is(this)) {
                    level.setBlock(other, Blocks.AIR.defaultBlockState(), UPDATE_ALL | UPDATE_KNOWN_SHAPE);
                }
            }
        }
        return super.playerWillDestroy(level, pos, state, player);
    }
}
