package rearth.oritech.spaceage.block.assembler;

import net.minecraft.core.BlockPos;
import net.minecraft.core.GlobalPos;
import net.minecraft.core.UUIDUtil;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.inventory.AbstractContainerMenu;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.level.storage.ValueInput;
import net.minecraft.world.level.storage.ValueOutput;
import org.jetbrains.annotations.Nullable;
import rearth.oritech.spaceage.OritechSpaceAge;
import rearth.oritech.spaceage.block.SpaceMachine;
import rearth.oritech.spaceage.init.SpaceAgeBlockEntities;
import rearth.oritech.spaceage.recipe.VacuumRecipe;
import rearth.oritech.spaceage.simulation.SpaceSimulation;
import rearth.oritech.spaceage.simulation.SpaceSimulationSavedData;
import rearth.oritech.spaceage.simulation.flight.RocketFlightPathCalculator;
import rearth.oritech.spaceage.simulation.flight.RocketFlightPlanRules;
import rearth.oritech.spaceage.simulation.mission.MissionController;
import rearth.oritech.spaceage.simulation.mission.MissionSavedData;
import rearth.oritech.spaceage.simulation.mission.RocketDocking;
import rearth.oritech.spaceage.simulation.rocket.ActiveRocketData;
import rearth.oritech.spaceage.simulation.rocket.SpacecraftModel;
import rearth.oritech.spaceage.simulation.rocket.RocketPerformanceCalculator;
import rearth.oritech.spaceage.simulation.rocket.RocketStructureScan;

import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.UUID;

public class RocketAssemblerBlockEntity extends BlockEntity implements SpaceMachine {

    private static final int FAILURE_MESSAGE_RANGE = 16;
    private SpacecraftModel modelChoice = SpacecraftModel.AUTO;
    private String scanIssue = "";
    // The plan of a redstone launch comes from the bound network, even when nobody is online.
    private @Nullable UUID owner;
    private boolean powered;

    public RocketAssemblerBlockEntity(BlockPos pos, BlockState state) {

        super(SpaceAgeBlockEntities.ROCKET_ASSEMBLER.get(), pos, state);
    }

    public String scanIssue() {

        return scanIssue;
    }

    @Override
    public @Nullable UUID networkId() {

        return owner;
    }

    @Override
    public void bindNetwork(@Nullable UUID network) {

        owner = network;
        setChanged();
    }

    /**
     * A rising redstone edge launches the rocket on the pad with the plan stored for this assembler.
     */
    public void updateRedstone(boolean signal) {

        if (signal == powered) return;
        powered = signal;
        setChanged();
        if (!signal || owner == null || !(level instanceof ServerLevel serverLevel)) return;
        var systems = SpaceSimulationSavedData.get(serverLevel.getServer());
        if (activeNetwork(systems) == null) return;
        var plan = systems.getOrCreate(owner)
                .flightPlan(GlobalPos.of(serverLevel.dimension(), worldPosition));
        assemble(owner, plan).ifPresent(failure -> serverLevel.players().stream()
                .filter(player -> player.blockPosition().closerThan(worldPosition, FAILURE_MESSAGE_RANGE))
                .forEach(player -> player.sendOverlayMessage(failure)));
    }

    /**
     * Launches the rocket on the pad. Returns the reason if it stays there.
     */
    public Optional<Component> assemble(ServerPlayer player, SpaceSimulation.FlightPlan plan) {

        return SpaceMachine.canUse(player, worldPosition) ? assemble(owner, plan) : failure("message.oritech_space_age.rocket_invalid");
    }

    private static Optional<Component> failure(String key) {

        return Optional.of(Component.translatable(key));
    }

    private Optional<Component> assemble(UUID owner, SpaceSimulation.FlightPlan plan) {

        OritechSpaceAge.LOGGER.debug("Starting assembling process");

        if (!(level instanceof ServerLevel serverLevel) || level.dimension() != Level.OVERWORLD)
            return failure("message.oritech_space_age.launch_overworld_only");
        if (plan.root().actions().isEmpty()) return failure("message.oritech_space_age.launch_empty_plan");
        var server = serverLevel.getServer();

        // Launch readiness must be checked before blocks are removed. Scans are side-effect free.
        var scanned = scan(serverLevel);
        var preview = scanned.rocket();
        if (preview == null) return failure(scanIssue.isEmpty() ? "screen.oritech_space_age.invalid_rocket" : scanIssue);
        var readiness = RocketPerformanceCalculator.getLaunchReadiness(preview, plan);
        if (readiness != RocketPerformanceCalculator.LaunchReadiness.READY) {
            OritechSpaceAge.LOGGER.warn("Rocket launch at {} failed: {}", worldPosition, readiness.failureReason());
            return failure("screen.oritech_space_age.warning." + readiness.name().toLowerCase(Locale.ROOT));
        }

        var system = SpaceSimulationSavedData.get(server).getOrCreate(owner);
        var recipes = VacuumRecipe.all(server);
        var stations = RocketDocking.targets(MissionSavedData.get(server), owner);
        var validation = RocketFlightPlanRules.inspect(plan, preview, system.createObjectData(), true, null, recipes, stations, null,
                MissionSavedData.get(server).communications.network(owner).coverageAltitude());
        if (!validation.valid()) return Optional.of(validation.issues().getFirst().description());
        var validated = validation.plan();
        if (validated == null || validated.root().actions().isEmpty()
                || validated.branches().stream().mapToInt(b -> b.actions().size()).sum() != plan.branches().stream().mapToInt(b -> b.actions().size()).sum())
            return failure("screen.oritech_space_age.validation.invalid_plan");
        validated = MissionController.resolveOrbitSlots(validated, MissionSavedData.get(server), owner, preview.getRocketId());
        var first = validated.root().actions().getFirst();
        if (first.type() != SpaceSimulation.ActionType.NAVIGATE_TO)
            return failure("message.oritech_space_age.launch_navigate_first");
        var firstPlan = validated.withBranches(List.of(validated.root().withActions(List.of(first))));
        var predicted = RocketFlightPathCalculator.calculateFrom(preview, system.createObjectData(), firstPlan, null, recipes, stations);
        if (predicted.paths().isEmpty()) return failure("screen.oritech_space_age.validation.invalid_plan");
        var path = predicted.paths().getFirst();
        if (path.terminalState().preventsLaunch()) return Optional.of(path.failure().map(cause -> (Component) cause.description())
                .orElseGet(() -> Component.translatable("screen.oritech_space_age.blocked." + path.terminalState().name().toLowerCase(Locale.ROOT))));
        RocketStructureScan.removeBlocks(serverLevel, scanned);
        MissionController.launch(serverLevel, owner, preview, validated, preview.getLaunchPosition());
        return Optional.empty();
    }

    public ActiveRocketData createPreview() {

        return level instanceof ServerLevel serverLevel ? scan(serverLevel).rocket() : null;
    }

    private RocketStructureScan.Result scan(ServerLevel level) {

        var pad = worldPosition.relative(getBlockState().getValue(BlockStateProperties.HORIZONTAL_FACING).getOpposite());
        var result = RocketStructureScan.scan(level, pad, false);
        scanIssue = result.issue();
        if (result.rocket() != null) result.rocket().setModelChoice(modelChoice);
        return result;
    }

    public void setModelChoice(SpacecraftModel choice) {

        modelChoice = choice;
        setChanged();
    }

    @Override
    protected void saveAdditional(ValueOutput output) {

        super.saveAdditional(output);
        if (modelChoice != SpacecraftModel.AUTO) output.store("spacecraft_model", SpacecraftModel.CODEC, modelChoice);
        if (owner != null) output.store("network", UUIDUtil.CODEC, owner);
        output.putBoolean("powered", powered);
    }

    @Override
    protected void loadAdditional(ValueInput input) {

        super.loadAdditional(input);
        modelChoice = input.read("spacecraft_model", SpacecraftModel.CODEC).orElse(SpacecraftModel.AUTO);
        owner = input.read("network", UUIDUtil.CODEC).orElse(null);
        powered = input.getBooleanOr("powered", false);
    }

    @Override
    public Component getDisplayName() {

        return getBlockState().getBlock().getName();
    }

    @Override
    public AbstractContainerMenu createMenu(int syncId, Inventory playerInventory, Player player) {

        return new RocketAssemblerMenu(syncId, playerInventory, this, createPreview());
    }

}
