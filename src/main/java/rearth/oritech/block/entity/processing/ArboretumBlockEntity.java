package rearth.oritech.block.entity.processing;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Vec3i;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.inventory.AbstractContainerMenu;
import net.minecraft.world.inventory.MenuType;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.crafting.RecipeHolder;
import net.minecraft.world.item.crafting.RecipeType;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.storage.ValueInput;
import net.minecraft.world.level.storage.ValueOutput;
import net.neoforged.neoforge.network.handling.IPayloadContext;
import net.neoforged.neoforge.transfer.item.ItemResource;
import rearth.oritech.Oritech;
import rearth.oritech.api.networking.SyncField;
import rearth.oritech.api.networking.SyncType;
import rearth.oritech.block.base.entity.MultiblockMachineEntity;
import rearth.oritech.client.init.ModScreens;
import rearth.oritech.client.ui.ArboretumScreenHandler;
import rearth.oritech.config.OritechConfig;
import rearth.oritech.init.BlockEntitiesContent;
import rearth.oritech.init.recipes.OritechRecipe;
import rearth.oritech.init.recipes.OritechRecipeInput;
import rearth.oritech.init.recipes.RecipeContent;
import rearth.oritech.util.ContainerSlotAssignment;

import java.util.Collection;
import java.util.Comparator;
import java.util.List;

public class ArboretumBlockEntity extends MultiblockMachineEntity {

    // An empty ID enables automatic matching. A lock keeps its recipe ID across refills and reloads.
    @SyncField({SyncType.GUI_OPEN, SyncType.GUI_TICK})
    public String selectedMutation = "";

    // Players watching the chamber only need the visible stack, even with the menu closed.
    @SyncField({SyncType.INITIAL, SyncType.TICK})
    private ItemStack displayPlant = ItemStack.EMPTY;

    public ArboretumBlockEntity(BlockPos pos, BlockState state) {
        super(BlockEntitiesContent.ARBORETUM.get(), pos, state, OritechConfig.processingMachines.arboretumData.energyPerTick.get());
    }

    @Override
    public long getDefaultCapacity() {
        return OritechConfig.processingMachines.arboretumData.energyCapacity.get();
    }

    @Override
    public long getDefaultInsertRate() {
        return OritechConfig.processingMachines.arboretumData.maxEnergyInsertion.get();
    }

    @Override
    protected RecipeType<OritechRecipe> getOwnRecipeType() {
        return RecipeContent.ARBORETUM.get();
    }

    public Collection<RecipeHolder<OritechRecipe>> mutations() {
        if (level == null) return List.of();

        // Both sides need the same ingredients for slot validation, including shift-clicks.
        return level instanceof ServerLevel server
                ? server.recipeAccess().recipeMap().byType(getOwnRecipeType())
                : RecipeContent.getClientRecipes(getOwnRecipeType());
    }

    @Override
    protected boolean isValidInventoryItem(int slot, ItemResource resource) {
        if (!getSlotAssignments().isInput(slot)) return true;

        // Pipes may supply extras before the plant. Check each slot's role across all mutations
        // and leave the full ingredient check to recipe matching.
        var stack = resource.toStack();
        for (var mutation : mutations()) {
            var inputs = mutation.value().itemInputs();

            if (slot == 0) {
                if (inputs.getFirst().test(stack)) return true;
            } else {
                for (int i = 1; i < inputs.size(); i++)
                    if (inputs.get(i).test(stack)) return true;
            }
        }

        return false;
    }

    @Override
    protected OritechRecipe loadRecipeFromInput(ServerLevel server, OritechRecipeInput input, RecipeType<OritechRecipe> type) {
        if (input.getItem(0).isEmpty()) return OritechRecipe.EMPTY.get();

        // A locked machine waits for its own ingredients. In automatic mode, prefer the recipe
        // with the most inputs and break ties by ID so datapack ordering cannot change the result.
        return server.recipeAccess().recipeMap().getRecipesFor(type, input, server)
                .filter(holder -> selectedMutation.isEmpty() || selectedMutation.equals(holder.id().identifier().toString()))
                .min(Comparator.<RecipeHolder<OritechRecipe>>comparingInt(holder -> holder.value().itemInputs().size())
                        .reversed().thenComparing(RecipeHolder::id))
                .map(RecipeHolder::value).orElse(OritechRecipe.EMPTY.get());
    }

    @Override
    public void preNetworkUpdate(SyncType type) {
        super.preNetworkUpdate(type);
        if (type != SyncType.INITIAL && type != SyncType.TICK) return;

        // Progress returns to zero on completion. Preview the result in the second half
        // without changing the inventory until the recipe transaction succeeds.
        if (progress.get() == 0 || currentRecipe.isEmpty()) {
            displayPlant = ItemStack.EMPTY;
        } else if (progress.get() * 2L < currentRecipe.time()) {
            displayPlant = inventory.getItem(0).copyWithCount(1);
        } else {
            displayPlant = currentRecipe.itemResults().getFirst().create();
        }
    }

    public ItemStack getDisplayPlant() {
        return displayPlant;
    }

    @Override
    protected void onProgressed() {
        super.onProgressed();

        if (level instanceof ServerLevel server && server.getGameTime() % 6 == 0)
            server.sendParticles(ParticleTypes.HAPPY_VILLAGER, worldPosition.getX() + 0.5, worldPosition.getY() + 1.1,
                    worldPosition.getZ() + 0.5, 1, 0.14, 0.2, 0.14, 0);
    }

    @Override
    public ContainerSlotAssignment getSlotAssignments() {
        return new ContainerSlotAssignment(0, 4, 4, 1);
    }

    @Override
    public List<GuiSlot> getGuiSlots() {
        return List.of(new GuiSlot(0, 52, 27),
                new GuiSlot(1, 34, 56), new GuiSlot(2, 52, 56), new GuiSlot(3, 70, 56),
                new GuiSlot(4, 117, 35, true));
    }

    @Override
    public BarConfiguration getEnergyConfiguration() {
        return new BarConfiguration(9, 9, 16, 92);
    }

    @Override
    public AbstractContainerMenu createMenu(int syncId, Inventory playerInventory, Player player) {
        return new ArboretumScreenHandler(syncId, playerInventory, this);
    }

    @Override
    public MenuType<?> getScreenHandlerType() {
        return ModScreens.ARBORETUM_SCREEN.get();
    }

    @Override
    public int getInventorySize() {
        return 5;
    }

    @Override
    public List<Vec3i> getCorePositions() {
        return List.of(new Vec3i(0, 1, 0));
    }

    @Override
    public List<Vec3i> getAddonSlots() {
        return List.of();
    }

    @Override
    public boolean showExpansionPanel() {
        return false;
    }

    @Override
    public ColorVariant getDefaultColor() {
        return ColorVariant.CAMO;
    }

    @Override
    protected void saveAdditional(ValueOutput output) {
        super.saveAdditional(output);
        output.putString("mutation", selectedMutation);
    }

    @Override
    protected void loadAdditional(ValueInput input) {
        super.loadAdditional(input);
        selectedMutation = input.getStringOr("mutation", "");
    }

    public static void selectMutation(SelectMutationPacket packet, IPayloadContext context) {
        var player = context.player();

        // A delayed click can arrive after the player has opened a different machine.
        if (!(player.containerMenu instanceof ArboretumScreenHandler menu)
                || !menu.blockPos.equals(packet.position()) || !menu.stillValid(player)
                || !(menu.blockEntity instanceof ArboretumBlockEntity machine)) return;

        machine.setSelectedMutation(packet.mutation());
    }

    public void setSelectedMutation(String id) {
        if (selectedMutation.equals(id)) return;

        // The player can choose a mutation before adding extras. Recheck the plant on the server
        // in case automation replaced it since the screen displayed these options.
        if (!id.isEmpty() && mutations().stream().noneMatch(holder ->
                holder.id().identifier().toString().equals(id)
                        && holder.value().itemInputs().getFirst().test(inventory.getItem(0)))) return;

        selectedMutation = id;

        // Before the first recipe lookup, saved progress has no recipe identity. Once a recipe
        // is active, MachineBlockEntity handles progress resets when the recipe changes.
        if (currentRecipe.isEmpty()) resetProgress();

        setChanged();
    }

    public record SelectMutationPacket(BlockPos position, String mutation) implements CustomPacketPayload {
        public static final Type<SelectMutationPacket> PACKET_ID = new Type<>(Oritech.id("select_mutation"));

        @Override
        public Type<? extends CustomPacketPayload> type() {
            return PACKET_ID;
        }
    }
}
