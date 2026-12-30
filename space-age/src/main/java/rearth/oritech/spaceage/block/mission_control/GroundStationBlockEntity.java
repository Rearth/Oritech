package rearth.oritech.spaceage.block.mission_control;

import com.geckolib.animatable.GeoBlockEntity;
import com.geckolib.animatable.instance.AnimatableInstanceCache;
import com.geckolib.animatable.manager.AnimatableManager;
import com.geckolib.animation.AnimationController;
import com.geckolib.animation.RawAnimation;
import com.geckolib.util.GeckoLibUtil;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.GlobalPos;
import net.minecraft.core.UUIDUtil;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.inventory.AbstractContainerMenu;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.storage.ValueInput;
import net.minecraft.world.level.storage.ValueOutput;
import org.jetbrains.annotations.Nullable;
import rearth.oritech.spaceage.block.SpaceMachine;
import rearth.oritech.spaceage.init.SpaceAgeBlockEntities;
import rearth.oritech.spaceage.init.SpaceAgeBlocks;
import rearth.oritech.spaceage.simulation.SpaceSimulationSavedData;
import rearth.oritech.spaceage.simulation.mission.MissionSavedData;
import rearth.oritech.spaceage.simulation.survey.SpaceCommunications;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.UUID;

public class GroundStationBlockEntity extends BlockEntity implements SpaceMachine, GeoBlockEntity {

    private static final RawAnimation IDLE = RawAnimation.begin().thenLoop("idle");
    private final AnimatableInstanceCache cache = GeckoLibUtil.createInstanceCache(this);
    private final List<BlockPos> antennas = new ArrayList<>();
    public int connectedAntennas;
    private @Nullable UUID owner;
    private SpaceCommunications registered;

    public GroundStationBlockEntity(BlockPos pos, BlockState state) {

        super(SpaceAgeBlockEntities.GROUND_STATION.get(), pos, state);
    }

    @Override
    public void registerControllers(AnimatableManager.ControllerRegistrar controllers) {

        controllers.add(new AnimationController<>("idle", 0, state -> state.setAndContinue(IDLE)));
    }

    @Override
    public AnimatableInstanceCache getAnimatableInstanceCache() {

        return cache;
    }

    @Override
    protected void saveAdditional(ValueOutput output) {

        super.saveAdditional(output);
        if (owner != null) output.store("network", UUIDUtil.CODEC, owner);
    }

    @Override
    protected void loadAdditional(ValueInput input) {

        super.loadAdditional(input);
        owner = input.read("network", UUIDUtil.CODEC).orElse(null);
    }

    @Override
    public @Nullable UUID networkId() {

        return owner;
    }

    @Override
    public void bindNetwork(@Nullable UUID network) {

        unregister();
        owner = network;
        setChanged();
    }

    private void unregister() {

        if (registered != null) registered.station(GlobalPos.of(Level.OVERWORLD, worldPosition), null, 0);
        registered = null;
    }

    @Override
    public void setRemoved() {

        unregister();
        super.setRemoved();
    }

    @Override
    public void onChunkUnloaded() {

        unregister();
        super.onChunkUnloaded();
    }

    public void tick() {

        if (!(level instanceof ServerLevel server) || level.dimension() != Level.OVERWORLD || owner == null) return;
        if (activeNetwork(SpaceSimulationSavedData.get(server.getServer())) == null) return;
        if (level.getGameTime() % 20 == 0) findAntennas();
        var previous = connectedAntennas;
        connectedAntennas = 0;
        for (var pos : antennas) {
            if (level.hasChunkAt(pos) && level.getBlockState(pos).is(SpaceAgeBlocks.ANTENNA)) connectedAntennas++;
        }
        if (registered == null || previous != connectedAntennas) {
            registered = MissionSavedData.get(server.getServer()).communications;
            registered.station(GlobalPos.of(level.dimension(), worldPosition), owner, connectedAntennas);
        }
    }

    private void findAntennas() {

        antennas.clear();
        var open = new ArrayDeque<BlockPos>();
        var visited = new HashSet<BlockPos>();
        open.add(worldPosition);
        while (!open.isEmpty() && visited.size() < 256) {
            var pos = open.removeFirst();
            if (!visited.add(pos) || !level.hasChunkAt(pos)) continue;
            if (!pos.equals(worldPosition) && !level.getBlockState(pos).is(SpaceAgeBlocks.ANTENNA)) continue;
            if (!pos.equals(worldPosition)) antennas.add(pos);
            for (var direction : Direction.values()) open.add(pos.relative(direction));
        }
    }

    @Override
    public Component getDisplayName() {

        return getBlockState().getBlock().getName();
    }

    @Override
    public AbstractContainerMenu createMenu(int id, Inventory inventory, Player player) {

        return new MissionControlMenu(id, inventory, worldPosition);
    }
}
