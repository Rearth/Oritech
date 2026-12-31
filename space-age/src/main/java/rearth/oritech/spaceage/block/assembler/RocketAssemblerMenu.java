package rearth.oritech.spaceage.block.assembler;

import rearth.oritech.spaceage.block.NetworkMenu;
import net.minecraft.core.BlockPos;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.core.GlobalPos;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.inventory.AbstractContainerMenu;
import net.minecraft.world.inventory.MenuType;
import net.minecraft.world.item.ItemStack;
import org.jetbrains.annotations.Nullable;
import rearth.oritech.spaceage.block.SpaceMachine;
import rearth.oritech.spaceage.init.SpaceAgeBlocks;
import rearth.oritech.spaceage.init.SpaceAgeMenus;
import rearth.oritech.spaceage.simulation.SpaceSimulation;
import rearth.oritech.spaceage.simulation.SpaceSimulationSavedData;
import rearth.oritech.spaceage.simulation.mission.MissionState;
import rearth.oritech.spaceage.simulation.mission.MissionController;
import rearth.oritech.spaceage.simulation.mission.MissionSavedData;
import rearth.oritech.spaceage.simulation.mission.RocketDocking;
import rearth.oritech.spaceage.simulation.rocket.ActiveRocketData;

import java.util.List;
import java.util.UUID;

public class RocketAssemblerMenu extends AbstractContainerMenu {

    public final BlockPos blockPos;
    private @Nullable ActiveRocketData rocket;
    private boolean previewLoaded;
    private int previewRevision;
    private @Nullable SpaceSimulation.FlightPlannerSnapshot flightPlannerSnapshot;
    private int flightPlannerRevision;
    private @Nullable SpaceSimulation.FlightPlan draftFlightPlan;
    private @Nullable UUID draftRocketId;
    private boolean draftFlightPlanDirty;

    protected RocketAssemblerMenu(MenuType<?> type, int id, BlockPos pos) {

        super(type, id);
        this.blockPos = pos;
    }

    public RocketAssemblerMenu(int syncId, Inventory inventory, RegistryFriendlyByteBuf buffer) {

        super(SpaceAgeMenus.ROCKET_ASSEMBLER.get(), syncId);
        this.blockPos = buffer.readBlockPos();
    }

    public RocketAssemblerMenu(int syncId, Inventory inventory, RocketAssemblerBlockEntity assembler,
                               @Nullable ActiveRocketData rocket) {

        super(SpaceAgeMenus.ROCKET_ASSEMBLER.get(), syncId);
        this.blockPos = assembler.getBlockPos();
        this.rocket = rocket;
        this.previewLoaded = true;
    }

    public @Nullable ActiveRocketData getRocket() {

        return rocket;
    }

    public boolean isPreviewLoaded() {

        return previewLoaded;
    }

    public int getPreviewRevision() {

        return previewRevision;
    }

    public void setPreview(@Nullable ActiveRocketData rocket) {

        var changedRocket = this.rocket == null || rocket == null
                || !this.rocket.getRocketId().equals(rocket.getRocketId());
        this.rocket = rocket;
        this.previewLoaded = true;
        this.previewRevision++;
        if (changedRocket) {
            flightPlannerSnapshot = null;
            draftFlightPlan = null;
            draftRocketId = null;
            draftFlightPlanDirty = false;
            flightPlannerRevision++;
        }
    }

    /**
     * Replaces changing resources/flight state without treating the same rocket as a new preview.
     */
    public void updatePreviewData(ActiveRocketData rocket) {

        this.rocket = rocket;
        this.previewLoaded = true;
    }

    public @Nullable SpaceSimulation.FlightPlannerSnapshot getFlightPlannerSnapshot() {

        return flightPlannerSnapshot;
    }

    public void setFlightPlannerSnapshot(SpaceSimulation.FlightPlannerSnapshot snapshot) {

        setFlightPlannerSnapshot(snapshot, false);
    }

    public void setFlightPlannerSnapshot(SpaceSimulation.FlightPlannerSnapshot snapshot, boolean replaceDraft) {

        if (rocket == null || !rocket.getRocketId().equals(snapshot.rocketId())) return;
        this.flightPlannerSnapshot = snapshot;
        if (replaceDraft || draftFlightPlan == null || !snapshot.rocketId().equals(draftRocketId) || !draftFlightPlanDirty) {
            draftFlightPlan = snapshot.plan();
            draftRocketId = snapshot.rocketId();
            // An explicit card load replaces the draft and must still be saved to this assembler.
            draftFlightPlanDirty = replaceDraft;
        }
        this.flightPlannerRevision++;
    }

    public int getFlightPlannerRevision() {

        return flightPlannerRevision;
    }

    /**
     * Replaces live mission inputs without rebuilding an open editor.
     */
    public void updateFlightPlannerSnapshotData(SpaceSimulation.FlightPlannerSnapshot snapshot) {

        this.flightPlannerSnapshot = snapshot;
    }

    public @Nullable SpaceSimulation.FlightPlan getDraftFlightPlan() {

        return draftFlightPlan;
    }

    public void setDraftFlightPlan(SpaceSimulation.FlightPlan plan) {

        draftFlightPlan = plan;
        draftRocketId = rocket == null ? null : rocket.getRocketId();
        draftFlightPlanDirty = true;
    }

    public boolean isDraftFlightPlanDirty() {

        return draftFlightPlanDirty;
    }

    public void markDraftFlightPlanSaved() {

        draftFlightPlanDirty = false;
    }

    /**
     * Where previews of this menu's craft start. Null starts at rest on the scanned launch pad.
     */
    public @Nullable MissionState.Position launchPosition(List<SpaceSimulation.SpaceObjectData> objects) {

        return null;
    }

    public boolean savesOnClose() {

        return true;
    }

    /**
     * The source owns which saved plan and simulation are shown in its editor.
     */
    public SpaceSimulation.FlightPlannerSnapshot createFlightPlannerSnapshot(ServerPlayer player) {

        var missions = MissionSavedData.get(player.level().getServer());
        var network = SpaceSimulationSavedData.networkOf(player);
        return SpaceSimulationSavedData.getForPlayer(player)
                .createFlightPlannerSnapshot(GlobalPos.of(player.level().dimension(), blockPos), rocket.getRocketId())
                .withStations(RocketDocking.targets(missions, network))
                .withOrbitSlots(MissionController.orbitSlots(missions, network, rocket.getRocketId()))
                .withCoverage(missions.communications.network(network).coverageAltitude());
    }

    public boolean canLaunch() {

        return true;
    }

    /**
     * Server-side destination of this source's draft.
     */
    public void saveFlightPlan(ServerPlayer player, SpaceSimulation.FlightPlan plan) {

        if (rocket == null) return;
        SpaceSimulationSavedData.updateFlightPlan(player, GlobalPos.of(player.level().dimension(), blockPos), plan, rocket);
    }

    @Override
    public boolean clickMenuButton(Player player, int button) {

        if (button != NetworkMenu.SETTINGS || !(player instanceof ServerPlayer server) || !stillValid(player))
            return false;
        NetworkMenu.settings(server, blockPos);
        return true;
    }

    @Override
    public ItemStack quickMoveStack(Player player, int index) {

        return ItemStack.EMPTY;
    }

    @Override
    public boolean stillValid(Player player) {

        return SpaceMachine.canUse(player, blockPos) && player.level().getBlockState(blockPos).is(SpaceAgeBlocks.ROCKET_ASSEMBLER)
                && player.distanceToSqr(blockPos.getX() + 0.5, blockPos.getY() + 0.5, blockPos.getZ() + 0.5) <= 64.0;
    }
}
