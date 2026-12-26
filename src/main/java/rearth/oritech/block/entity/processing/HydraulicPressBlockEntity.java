package rearth.oritech.block.entity.processing;

import com.geckolib.animation.object.PlayState;
import com.geckolib.animation.state.AnimationTest;
import com.geckolib.constant.DataTickets;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.Vec3i;
import net.minecraft.core.particles.ItemParticleOption;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.inventory.AbstractContainerMenu;
import net.minecraft.world.inventory.MenuType;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.ItemStackTemplate;
import net.minecraft.world.item.crafting.CraftingInput;
import net.minecraft.world.item.crafting.Ingredient;
import net.minecraft.world.item.crafting.RecipeManager;
import net.minecraft.world.item.crafting.RecipeType;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.storage.ValueInput;
import net.minecraft.world.level.storage.ValueOutput;
import net.neoforged.neoforge.fluids.FluidType;
import net.neoforged.neoforge.transfer.ResourceHandler;
import net.neoforged.neoforge.transfer.fluid.FluidResource;
import net.neoforged.neoforge.transfer.transaction.Transaction;
import net.neoforged.neoforge.transfer.transaction.TransactionContext;
import org.jetbrains.annotations.Nullable;
import rearth.oritech.api.networking.SyncField;
import rearth.oritech.api.networking.SyncType;
import rearth.oritech.api.transfer.SlotRangeResourceHandler;
import rearth.oritech.api.transfer.fluid.FluidProvider;
import rearth.oritech.api.transfer.fluid.SimpleFluidStorage;
import rearth.oritech.block.base.entity.MachineBlockEntity;
import rearth.oritech.block.base.entity.MultiblockMachineEntity;
import rearth.oritech.client.init.ModScreens;
import rearth.oritech.client.init.ParticleContent;
import rearth.oritech.client.ui.HydraulicPressScreenHandler;
import rearth.oritech.config.OritechConfig;
import rearth.oritech.config.OritechConfig.HydraulicPressConfig;
import rearth.oritech.init.BlockEntitiesContent;
import rearth.oritech.init.recipes.OritechRecipe;
import rearth.oritech.init.recipes.RecipeContent;
import rearth.oritech.util.ContainerSlotAssignment;

import java.util.Collections;
import java.util.List;
import java.util.Optional;

public class HydraulicPressBlockEntity extends MultiblockMachineEntity implements FluidProvider {

    // The moving piston first reaches its bottom position at 1.56 of 3.04 authored seconds.
    public static final double IMPACT_PHASE = 1.56 / 3.04;

    @SyncField({SyncType.INITIAL, SyncType.TICK})
    private ItemStack visualInput = ItemStack.EMPTY;
    @SyncField({SyncType.INITIAL, SyncType.TICK})
    private ItemStack visualResult = ItemStack.EMPTY;
    @SyncField({SyncType.INITIAL, SyncType.TICK})
    private int visualElapsed;
    @SyncField({SyncType.INITIAL, SyncType.TICK})
    private int visualDuration = HydraulicPressConfig.DEFAULT_CYCLE_TICKS;

    @SyncField({SyncType.GUI_OPEN, SyncType.GUI_TICK})
    private final SimpleFluidStorage outputTank = new SimpleFluidStorage(8 * FluidType.BUCKET_VOLUME, this::setChanged);
    private final ResourceHandler<FluidResource> fluidOutputAccess = new SlotRangeResourceHandler<>(
            outputTank, 0, 1, (slot, fluid, amount, transaction) -> 0, outputTank::extract);

    private Mode mode = Mode.ANY;
    private ItemStack lastInput = ItemStack.EMPTY;
    private RecipeManager lastRecipeManager;
    private int lastCycleTicks;

    public HydraulicPressBlockEntity(BlockPos pos, BlockState state) {
        super(BlockEntitiesContent.HYDRAULIC_PRESS.get(), pos, state,
                OritechConfig.processingMachines.hydraulicPressData.energyPerTick.get());
    }

    @Override
    public long getDefaultCapacity() {
        return OritechConfig.processingMachines.hydraulicPressData.energyCapacity.get();
    }

    @Override
    public long getDefaultInsertRate() {
        return OritechConfig.processingMachines.hydraulicPressData.maxEnergyInsertion.get();
    }

    @Override
    protected RecipeType<OritechRecipe> getOwnRecipeType() {
        return RecipeContent.HYDRAULIC_PRESS_ADAPTER.get();
    }

    @Override
    protected OritechRecipe findActiveRecipe() {
        if (!(level instanceof ServerLevel serverLevel)) return currentRecipe;

        var input = inventory.getItem(0);
        var count = input.getCount();
        var canSqueeze = mode == Mode.ANY || mode == Mode.RECIPE_ONLY;
        // Cache by the largest batch the input can satisfy in this mode.
        var available = canSqueeze && count > 0 ? 1 : 0;
        if (mode != Mode.RECIPE_ONLY) {
            if (count >= 9 && mode != Mode.TWO_BY_TWO) available = 9;
            else if (count >= 4 && mode != Mode.THREE_BY_THREE) available = 4;
        }
        var recipes = serverLevel.recipeAccess();
        int cycleTicks = OritechConfig.processingMachines.hydraulicPressData.cycleTicks.get();
        if (available == lastInput.getCount() && recipes == lastRecipeManager && cycleTicks == lastCycleTicks
                && (available == 0 || ItemStack.isSameItemSameComponents(input, lastInput))) {
            return currentRecipe;
        }

        var sameInput = ItemStack.isSameItemSameComponents(input, lastInput);
        lastInput = available == 0 ? ItemStack.EMPTY : input.copyWithCount(available);
        lastRecipeManager = recipes;
        lastCycleTicks = cycleTicks;

        var recipe = OritechRecipe.EMPTY.get();
        if (canSqueeze && available > 0) {
            var squeezing = recipes.getRecipeFor(RecipeContent.SQUEEZING.get(), getRecipeInput(), serverLevel);
            if (squeezing.isPresent()) return squeezing.get().value();
        }
        if (available == 9) recipe = findCompaction(serverLevel, input, 3, cycleTicks);
        if (available >= 4 && mode != Mode.THREE_BY_THREE && recipe.isEmpty()) recipe = findCompaction(serverLevel, input, 2, cycleTicks);
        // Crossing nine items in Any mode can still resolve to the same 2x2 recipe.
        return sameInput && recipe.equals(currentRecipe) ? currentRecipe : recipe;
    }

    private OritechRecipe findCompaction(ServerLevel level, ItemStack input, int width, int cycleTicks) {
        var itemCount = width * width;
        var grid = CraftingInput.of(width, width, Collections.nCopies(itemCount, input.copyWithCount(1)));
        var match = level.recipeAccess().getRecipeFor(RecipeType.CRAFTING, grid, level);
        if (match.isEmpty()) return OritechRecipe.EMPTY.get();

        var crafting = match.get().value();
        // There is no slot for buckets or other crafting remainders.
        if (crafting.getRemainingItems(grid).stream().anyMatch(stack -> !stack.isEmpty())) return OritechRecipe.EMPTY.get();
        var result = crafting.assemble(grid);
        if (result.isEmpty()) return OritechRecipe.EMPTY.get();

        return new OritechRecipe(Collections.nCopies(itemCount, Ingredient.of(input.getItem())),
                List.of(ItemStackTemplate.fromNonEmptyStack(result)), Optional.empty(), List.of(),
                cycleTicks, getOwnRecipeType());
    }

    public Mode getMode() {
        return mode;
    }

    public void cycleMode() {
        mode = mode.next();
        lastRecipeManager = null;
        resetProgress();
        setChanged();
    }

    @Override
    protected void saveAdditional(ValueOutput output) {
        super.saveAdditional(output);
        output.putInt("compaction_mode", mode.ordinal());
        outputTank.serialize(output);
    }

    @Override
    protected void loadAdditional(ValueInput input) {
        super.loadAdditional(input);
        mode = Mode.fromId(input.getIntOr("compaction_mode", Mode.ANY.ordinal()));
        outputTank.deserialize(input);
        lastRecipeManager = null;
    }

    @Override
    public ResourceHandler<FluidResource> getFluidLookup(@Nullable Direction direction) {
        return fluidOutputAccess;
    }

    @Override
    public boolean canOutputRecipe(OritechRecipe recipe) {
        if (!super.canOutputRecipe(recipe)) return false;
        if (recipe.fluidOutputs().isEmpty()) return true;

        try (var simulation = Transaction.openRoot()) {
            return insertFluidOutput(recipe, simulation);
        }
    }

    @Override
    protected boolean createCraftingOutputs(Transaction transaction) {
        return super.createCraftingOutputs(transaction) && insertFluidOutput(currentRecipe, transaction);
    }

    private boolean insertFluidOutput(OritechRecipe recipe, TransactionContext transaction) {
        if (recipe.fluidOutputs().isEmpty()) return true;
        var fluid = recipe.fluidOutputs().getFirst();
        return outputTank.insert(0, FluidResource.of(fluid), fluid.amount(), transaction) == fluid.amount();
    }

    @Override
    protected float getAnimationSpeed() {
        return (float) HydraulicPressConfig.DEFAULT_CYCLE_TICKS / visualDuration;
    }

    @Override
    protected void onProgressed() {
        var duration = Math.max(1, (int) Math.ceil(currentRecipe.time() * getSpeedMultiplier()));
        // The base machine resets progress on completion. Keep the end of the animation available.
        var elapsed = progress.get() == 0 ? duration : progress.get();
        visualInput = lastInput.copyWithCount(1);
        visualResult = currentRecipe.itemResults().isEmpty() ? ItemStack.EMPTY : currentRecipe.itemResults().getFirst().create();
        visualDuration = duration;
        visualElapsed = elapsed;

        if (elapsed == (int) Math.ceil(duration * IMPACT_PHASE) && level instanceof ServerLevel serverLevel) {
            var particle = new ItemParticleOption(ParticleTypes.ITEM, ItemStackTemplate.fromNonEmptyStack(visualInput));
            ParticleContent.sendParticles(serverLevel, particle, worldPosition.getX() + 0.5,
                    worldPosition.getY() + 0.7, worldPosition.getZ() + 0.5, 12, 0.17, 0.04, 0.17, 0.16);
        }

        super.onProgressed();
    }

    @Override
    public PlayState onAnimationUpdate(AnimationTest<MachineBlockEntity> state) {
        var playState = super.onAnimationUpdate(state);
        var controller = state.controller();
        if (!state.isCurrentAnimation(WORKING)) return playState;

        // The working timeline is driven directly by the machine's cycle, without a transition track.
        controller.setTransitionTicks(0);
        var point = controller.getCurrentAnimationPoint();
        if (point != null) {
            var partialTick = state.renderState().getOrDefaultGeckolibData(DataTickets.PARTIAL_TICK, 0f);
            // Interpolate between network updates, then hold the last pose if the press stops.
            var sinceUpdate = Math.clamp(level.getGameTime() - lastWorkedAt + partialTick, 0, getTickUpdateInterval());
            var phase = Math.clamp((visualElapsed - 1 + sinceUpdate) / visualDuration, 0, 0.99999);
            controller.setTimelineTime(phase * point.animation().length());
        }
        return playState;
    }

    public ItemStack getVisualInput() {
        return visualInput;
    }

    public ItemStack getVisualResult() {
        return visualResult;
    }

    @Override
    public ContainerSlotAssignment getSlotAssignments() {
        return new ContainerSlotAssignment(0, 1, 1, 1);
    }

    @Override
    public List<GuiSlot> getGuiSlots() {
        return List.of(new GuiSlot(0, 56, 38), new GuiSlot(1, 117, 38, true));
    }

    @Override
    public int getInventorySize() {
        return 2;
    }

    @Override
    public boolean inputOptionsEnabled() {
        return false;
    }

    @Override
    public List<Vec3i> getCorePositions() {
        return List.of(new Vec3i(0, 1, 0));
    }

    @Override
    public List<Vec3i> getAddonSlots() {
        return List.of(new Vec3i(0, -1, 0));
    }

    @Override
    public MenuType<?> getScreenHandlerType() {
        return ModScreens.HYDRAULIC_PRESS_SCREEN.get();
    }

    @Override
    public AbstractContainerMenu createMenu(int syncId, Inventory inventory, Player player) {
        return new HydraulicPressScreenHandler(syncId, inventory, this);
    }

    public enum Mode {
        // Keep this order for existing saves and menu synchronization.
        ANY, TWO_BY_TWO, THREE_BY_THREE, RECIPE_ONLY;

        private static final Mode[] MODES = values();

        public static Mode fromId(int id) {
            return id >= 0 && id < MODES.length ? MODES[id] : ANY;
        }

        public Mode next() {
            return MODES[(ordinal() + 1) % MODES.length];
        }
    }
}
