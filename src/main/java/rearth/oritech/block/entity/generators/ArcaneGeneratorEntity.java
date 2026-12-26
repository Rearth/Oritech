package rearth.oritech.block.entity.generators;

import com.geckolib.animatable.manager.AnimatableManager;
import com.geckolib.animation.AnimationController;
import com.geckolib.animation.RawAnimation;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.Vec3i;
import net.minecraft.util.Tuple;
import net.minecraft.world.inventory.MenuType;
import net.minecraft.world.item.crafting.RecipeType;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.level.chunk.status.ChunkStatus;
import net.minecraft.world.level.storage.ValueInput;
import net.minecraft.world.level.storage.ValueOutput;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.transfer.ResourceHandler;
import net.neoforged.neoforge.transfer.item.ItemResource;
import net.neoforged.neoforge.transfer.transaction.Transaction;
import org.jetbrains.annotations.Nullable;
import rearth.oritech.api.networking.SyncField;
import rearth.oritech.api.networking.SyncType;
import rearth.oritech.block.base.entity.MultiblockGeneratorBlockEntity;
import rearth.oritech.block.entity.arcane.ArcaneCatalystBlockEntity;
import rearth.oritech.client.init.ModScreens;
import rearth.oritech.client.init.ParticleContent;
import rearth.oritech.config.OritechConfig;
import rearth.oritech.init.BlockEntitiesContent;
import rearth.oritech.init.recipes.OritechRecipe;
import rearth.oritech.util.ContainerSlotAssignment;
import rearth.oritech.util.Geometry;
import rearth.oritech.util.MachineSoundHandler;

import java.util.*;

public class ArcaneGeneratorEntity extends MultiblockGeneratorBlockEntity {

    private static final int CYCLE_TICKS = 120;
    private static final int DEPLOY_TICKS = 128;
    private static final int CATALYST_RANGE = 16;
    private static final RawAnimation DEPLOYED_IDLE = RawAnimation.begin().thenLoop("idle");
    private static final RawAnimation DEPLOYED_WORKING = RawAnimation.begin().thenLoop("working");
    private static final int PRIMARY_CHANNELS = 4;
    private static final Vec3 CORE_OFFSET = new Vec3(8, 21, 0).scale(1 / 16d);
    private static final List<Vec3i> CORE_POSITIONS = List.of(
            new Vec3i(0, 0, -1), new Vec3i(0, 0, 1),
            new Vec3i(1, 0, -1), new Vec3i(1, 0, 0), new Vec3i(1, 0, 1),
            new Vec3i(0, 1, -1), new Vec3i(0, 1, 0), new Vec3i(0, 1, 1),
            new Vec3i(1, 1, -1), new Vec3i(1, 1, 0), new Vec3i(1, 1, 1)
    );

    @SyncField({SyncType.GUI_OPEN, SyncType.GUI_TICK, SyncType.INITIAL, SyncType.TICK})
    private int activeChannels;
    @SyncField({SyncType.TICK, SyncType.INITIAL})
    private long deploymentEndsAt;
    @SyncField({SyncType.GUI_OPEN, SyncType.GUI_TICK})
    private int productionRate;

    private long nextCatalystSearch;
    private List<BlockPos> cycleCatalysts = List.of();

    public ArcaneGeneratorEntity(BlockPos pos, BlockState state) {
        super(BlockEntitiesContent.ARCANE_GENERATOR.get(), pos, state, OritechConfig.generators.arcaneGeneratorData.arcaneGeneratorRfPerChannel.get());
    }

    @Override
    public ColorVariant getDefaultColor() {
        return ColorVariant.SCULK;
    }

    @Override
    protected void workTick() {

        if (level.getGameTime() < deploymentEndsAt) return;

        if (isProducingSteam && (boilerStorage.getAmountAsInt(0) <= 0 || boilerStorage.getAmountAsInt(1) >= boilerStorage.getCapacity()))
            return;

        if (!isProducingSteam && energyStorage.getAmountAsLong() >= energyStorage.getCapacityAsLong())
            return;

        var startingCycle = progress.isEmpty();
        if (startingCycle && level.getGameTime() < nextCatalystSearch) return;

        var catalysts = startingCycle ? findCatalysts() : List.<ArcaneCatalystBlockEntity>of();
        if (startingCycle && catalysts.isEmpty()) {
            nextCatalystSearch = level.getGameTime() + 15;
            return;
        }

        var channels = startingCycle ? catalysts.size() : activeChannels;
        var rate = energyForChannels(channels);
        var cycleTicks = startingCycle ? Math.max(1, (int) (CYCLE_TICKS * getSpeedMultiplier() / getEfficiencyMultiplier())) : currentMaxBurnTime;

        try (var transaction = Transaction.openRoot()) {
            if (!produceEnergy(transaction, rate)) return;

            if (startingCycle) progress.set(cycleTicks, transaction);
            progress.decrement(transaction);
            transaction.commit();
        }

        // Charge souls once, after the first tick of the new cycle has produced output.
        if (startingCycle) {
            currentMaxBurnTime = cycleTicks;
            activeChannels = channels;
            cycleCatalysts = catalysts.stream().map(ArcaneCatalystBlockEntity::getBlockPos).toList();
            catalysts.forEach(ArcaneCatalystBlockEntity::consumeGeneratorSoul);
        }

        if (startingCycle || level.getGameTime() % 2 == 0) emitCatalystParticles();
        productionRate = rate;
        lastWorkedAt = level.getGameTime();
        setChanged();
    }

    private void emitCatalystParticles() {

        var core = Vec3.atBottomCenterOf(worldPosition).add(Geometry.rotatePosition(CORE_OFFSET, getFacing()));
        // Enchant particles drop 1.2 blocks as they reach their target.
        var target = core.add(0, 1.2, 0);

        // The catalysts that paid for this cycle feed the core, even if they are now empty.
        for (var source : cycleCatalysts) {
            if (!level.hasChunkAt(source) || !(level.getBlockEntity(source) instanceof ArcaneCatalystBlockEntity) || level.getRandom().nextFloat() < 0.6f) continue;
            ParticleContent.CatalystConnection(level, source.getCenter(), target);
        }
    }

    private List<ArcaneCatalystBlockEntity> findCatalysts() {

        var catalysts = new ArrayList<ArcaneCatalystBlockEntity>();
        var chunkX = worldPosition.getX() >> 4;
        var chunkZ = worldPosition.getZ() >> 4;

        // The range fits in the surrounding chunks. Skip any that are unloaded.
        for (int x = chunkX - 1; x <= chunkX + 1; x++) {
            for (int z = chunkZ - 1; z <= chunkZ + 1; z++) {
                if (!(level.getChunk(x, z, ChunkStatus.FULL, false) instanceof LevelChunk chunk)) continue;

                for (var entity : chunk.getBlockEntities().values()) {
                    if (entity instanceof ArcaneCatalystBlockEntity catalyst && catalyst.collectedSouls > 0
                            && catalyst.getBlockPos().distManhattan(worldPosition) < CATALYST_RANGE)
                        catalysts.add(catalyst);
                }
            }
        }

        // Keep the closest catalysts on the four primary channels.
        catalysts.sort(Comparator.comparingInt((ArcaneCatalystBlockEntity catalyst) -> catalyst.getBlockPos().distManhattan(worldPosition))
                .thenComparing(ArcaneCatalystBlockEntity::getBlockPos));
        return catalysts;
    }

    private int energyForChannels(int channels) {

        var baseChannels = Math.min(channels, PRIMARY_CHANNELS);
        var additionalChannels = channels - baseChannels;
        var extraRate = OritechConfig.generators.arcaneGeneratorData.arcaneGeneratorRfPerExtraChannel.get();
        return (int) ((baseChannels * (double) energyPerTick + additionalChannels * (double) extraRate) / getSpeedMultiplier());
    }

    @Override
    protected float calculateEnergyUsage() {
        return isActivelyWorking() ? productionRate : 0;
    }

    @Override
    public boolean isActivelyWorking() {
        return activeChannels > 0 && lastWorkedAt > 0 && super.isActivelyWorking();
    }

    public int getActiveChannels() {
        return isActivelyWorking() ? activeChannels : 0;
    }

    @Override
    public float getProgress() {
        return currentMaxBurnTime > 0 && !progress.isEmpty() ? super.getProgress() : 0;
    }

    @Override
    protected float getAnimationSpeed() {
        return isActivelyWorking() && currentMaxBurnTime > 0 ? (float) CYCLE_TICKS / currentMaxBurnTime : 1;
    }

    @Override
    public void triggerSetupAnimation() {

        deploymentEndsAt = level.getGameTime() + DEPLOY_TICKS;
        setChanged();
    }

    @Override
    public void registerControllers(AnimatableManager.ControllerRegistrar controllers) {

        // Deployment ends at the same tick on both sides, even if nobody was looking at the machine.
        controllers.add(new AnimationController<ArcaneGeneratorEntity>("machine", 0, state -> {
            if (!isAssembled(getBlockState())) return state.setAndContinue(PACKAGED);
            if (level != null && level.getGameTime() < deploymentEndsAt) {
                state.setControllerSpeed(1);
                return state.setAndContinue(SETUP);
            }

            state.setControllerSpeed(getAnimationSpeed());
            return state.setAndContinue(isActivelyWorking() ? DEPLOYED_WORKING : DEPLOYED_IDLE);
        }).setSoundKeyframeHandler(new MachineSoundHandler<>()));
    }

    @Override
    protected Set<Tuple<BlockPos, Direction>> getOutputTargets(BlockPos pos, Level level) {

        var footprint = new HashSet<BlockPos>();
        footprint.add(pos);
        for (var offset : CORE_POSITIONS) footprint.add(pos.offset(Geometry.rotatePosition(offset, getFacing())));

        // Every exposed face can output, including the faces on the assembled cores.
        var targets = new HashSet<Tuple<BlockPos, Direction>>();
        for (var part : footprint) {
            for (var side : Direction.values()) {
                var neighbor = part.relative(side);
                if (!footprint.contains(neighbor)) targets.add(new Tuple<>(neighbor, side.getOpposite()));
            }
        }
        return targets;
    }

    @Override
    protected RecipeType<OritechRecipe> getOwnRecipeType() {
        return null;
    }

    @Override
    public ResourceHandler<ItemResource> getItemLookup(@Nullable Direction direction) {
        return null;
    }

    @Override
    public ContainerSlotAssignment getSlotAssignments() {
        return new ContainerSlotAssignment(0, 0, 0, 0);
    }

    @Override
    public List<GuiSlot> getGuiSlots() {
        return List.of();
    }

    @Override
    public ArrowConfiguration getIndicatorConfiguration() {

        var arrow = super.getIndicatorConfiguration();
        return new ArrowConfiguration(arrow.empty(), arrow.full(), 73, 62, arrow.width(), arrow.height(), arrow.horizontal());
    }

    @Override
    public int getInventorySize() {
        return 0;
    }

    @Override
    public MenuType<?> getScreenHandlerType() {
        return ModScreens.ARCANE_GENERATOR_SCREEN.get();
    }

    @Override
    public List<Vec3i> getAddonSlots() {
        return List.of(new Vec3i(2, 0, -1), new Vec3i(2, 0, 1));
    }

    @Override
    public List<Vec3i> getCorePositions() {
        return CORE_POSITIONS;
    }

    @Override
    public long getDefaultCapacity() {
        return OritechConfig.generators.arcaneGeneratorData.energyCapacity.get();
    }

    @Override
    public long getDefaultExtractionRate() {
        return OritechConfig.generators.arcaneGeneratorData.maxEnergyExtraction.get();
    }

    @Override
    protected void saveAdditional(ValueOutput output) {
        super.saveAdditional(output);
        output.putInt("activeChannels", activeChannels);
        output.store("cycleCatalysts", BlockPos.CODEC.listOf(), cycleCatalysts);
    }

    @Override
    protected void loadAdditional(ValueInput input) {
        super.loadAdditional(input);
        activeChannels = input.getIntOr("activeChannels", 0);
        cycleCatalysts = input.read("cycleCatalysts", BlockPos.CODEC.listOf()).orElse(List.of());
    }
}
