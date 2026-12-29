package rearth.oritech.spaceage.block;

import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.MenuProvider;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.block.entity.BlockEntity;
import org.jetbrains.annotations.Nullable;
import rearth.oritech.spaceage.block.hologram.HoloControllerBlockEntity;
import rearth.oritech.spaceage.simulation.SpaceSimulationSavedData;

import java.util.UUID;

public interface SpaceMachine extends MenuProvider {

    @Nullable UUID networkId();

    void bindNetwork(@Nullable UUID network);

    default @Nullable UUID activeNetwork(SpaceSimulationSavedData systems) {

        var id = networkId();
        if (id == null || systems.exists(id)) return id;
        // An unloaded machine may outlive the last member of its network.
        bindNetwork(null);
        return null;
    }

    static @Nullable SpaceMachine target(BlockEntity block) {

        if (block instanceof HoloControllerBlockEntity controller) return controller.station();
        return block instanceof SpaceMachine machine ? machine : null;
    }

    static boolean canUse(Player player, BlockPos pos) {

        if (!(player instanceof ServerPlayer server)) return true;
        var machine = target(player.level().getBlockEntity(pos));
        var network = SpaceSimulationSavedData.networkOf(server);
        return machine != null && network != null && network.equals(machine.networkId());
    }
}
