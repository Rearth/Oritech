package rearth.oritech.spaceage.block;

import net.minecraft.core.BlockPos;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.MenuProvider;
import net.minecraft.world.SimpleMenuProvider;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.inventory.AbstractContainerMenu;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.entity.BlockEntity;
import org.jetbrains.annotations.Nullable;
import rearth.oritech.spaceage.block.assembler.RocketAssemblerBlockEntity;
import rearth.oritech.spaceage.block.assembler.RocketAssemblerMenu;
import rearth.oritech.spaceage.block.hologram.HoloControllerBlockEntity;
import rearth.oritech.spaceage.block.launch_ramp.LaunchRampBlockEntity;
import rearth.oritech.spaceage.init.SpaceAgeMenus;
import rearth.oritech.spaceage.network.RocketNetworking;
import rearth.oritech.spaceage.simulation.SpaceSimulationSavedData;

import java.util.List;
import java.util.UUID;

/**
 * The server keeps the original block and both bindings until the player confirms.
 * A hologram always acts on its attached Mission Control.
 */
public final class NetworkMenu extends AbstractContainerMenu {

    public static final int SETTINGS = 0;
    public static final int BACK = 1;
    public static final int LEAVE = 2;
    public static final int OVERRIDE = 3;

    public final UUID network;
    public final UUID machineNetwork;
    public final List<String> members;
    private final BlockEntity block;
    private final SpaceMachine machine;

    public NetworkMenu(int id, Inventory inventory, RegistryFriendlyByteBuf buffer) {

        this(id, null, buffer.readUUID(), buffer.readUUID(), buffer.readList(b -> b.readUtf()));
    }

    private NetworkMenu(int id, @Nullable BlockEntity block, UUID network, UUID machineNetwork, List<String> members) {

        super(SpaceAgeMenus.NETWORK.get(), id);
        this.block = block;
        this.machine = SpaceMachine.target(block);
        this.network = network;
        this.machineNetwork = machineNetwork;
        this.members = members;
    }

    public static void openMachine(ServerPlayer player, BlockEntity block) {

        if (!(block instanceof MenuProvider provider)) return;
        var machine = SpaceMachine.target(block);
        if (machine == null) {
            if (block instanceof HoloControllerBlockEntity controller) player.openMenu(controller, block.getBlockPos());
            return;
        }
        var systems = SpaceSimulationSavedData.get(player.level().getServer());
        var attached = machine.activeNetwork(systems);
        var network = systems.join(player.getUUID(), player.getGameProfile().name(), attached);
        if (attached != null && !attached.equals(network)) {
            open(player, block, network, attached, List.of());
            return;
        }
        if (attached == null) machine.bindNetwork(network);
        var pos = block.getBlockPos();
        player.openMenu(provider, pos);
        if (block instanceof RocketAssemblerBlockEntity assembler && player.containerMenu instanceof RocketAssemblerMenu menu) {
            RocketNetworking.sendAssemblerPreview(player, pos, menu.getRocket());
            if (menu.getRocket() == null && !assembler.scanIssue().isEmpty())
                player.sendOverlayMessage(Component.translatable(assembler.scanIssue()));
        }
    }

    public static void settings(ServerPlayer player, BlockPos pos) {

        var systems = SpaceSimulationSavedData.get(player.level().getServer());
        var network = systems.network(player.getUUID());
        if (network != null && SpaceMachine.canUse(player, pos))
            open(player, player.level().getBlockEntity(pos), network, network, systems.names(network));
    }

    private static void open(ServerPlayer player, BlockEntity block, UUID network, UUID attached, List<String> members) {

        var warning = block instanceof LaunchRampBlockEntity ? "launcher" : block instanceof HoloControllerBlockEntity
                                                                            ? "hologram" : block instanceof RocketAssemblerBlockEntity ? "assembler" : "station";
        var provider = new SimpleMenuProvider((id, inventory, viewer) -> new NetworkMenu(id, block, network, attached, members),
                Component.translatable("screen.oritech_space_age.network." + (network.equals(attached) ? "title" : warning)));
        player.openMenu(provider, buffer -> {
            buffer.writeUUID(network);
            buffer.writeUUID(attached);
            buffer.writeCollection(members, (b, name) -> b.writeUtf(name));
        });
    }

    public boolean conflict() {

        return !network.equals(machineNetwork);
    }

    @Override
    public boolean stillValid(Player player) {

        if (!(player instanceof ServerPlayer server)) return true;
        if (block == null || block.isRemoved() || block.getLevel() != player.level() || machine == null) return false;
        var pos = block.getBlockPos();
        if (player.distanceToSqr(pos.getX() + .5, pos.getY() + .5, pos.getZ() + .5) > 64
                || SpaceMachine.target(block) != machine || !machineNetwork.equals(machine.networkId())) return false;
        if (block instanceof LaunchRampBlockEntity ramp && !ramp.isAssembled(ramp.getBlockState())) return false;
        var systems = SpaceSimulationSavedData.get(server.level().getServer());
        return network.equals(systems.network(player.getUUID())) && systems.exists(machineNetwork);
    }

    @Override
    public boolean clickMenuButton(Player player, int button) {

        if (!(player instanceof ServerPlayer server) || !stillValid(player)) return false;
        if (conflict()) {
            if (button != OVERRIDE) return false;
            machine.bindNetwork(network);
            openMachine(server, block);
        } else if (button == BACK) {
            openMachine(server, block);
        } else if (button == LEAVE) {
            var systems = SpaceSimulationSavedData.get(server.level().getServer());
            // Never delete the last member's fleet based on an outdated warning.
            if (!members.equals(systems.names(network))) {
                settings(server, block.getBlockPos());
                return true;
            }
            machine.bindNetwork(null);
            systems.leave(server);
            server.closeContainer();
        } else return false;
        return true;
    }

    @Override
    public ItemStack quickMoveStack(Player player, int index) {

        return ItemStack.EMPTY;
    }
}
