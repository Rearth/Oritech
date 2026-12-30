package rearth.oritech.spaceage.block;

import com.mojang.authlib.GameProfile;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.MenuProvider;
import net.neoforged.neoforge.common.util.FakePlayer;
import rearth.oritech.spaceage.block.mission_control.GroundStationBlockEntity;
import rearth.oritech.spaceage.block.mission_control.MissionControlMenu;
import rearth.oritech.spaceage.init.SpaceAgeBlocks;
import rearth.oritech.spaceage.network.MissionNetworking;
import rearth.oritech.spaceage.simulation.SpaceAgeAdvancements;
import rearth.oritech.spaceage.simulation.SpaceSimulation.FlightPlan;
import rearth.oritech.spaceage.simulation.SpaceSimulationSavedData;
import rearth.oritech.spaceage.simulation.mission.MissionSavedData;
import rearth.oritech.spaceage.simulation.mission.MissionState;
import rearth.oritech.spaceage.simulation.rocket.ActiveRocketData;
import rearth.oritech.spaceage.simulation.rocket.DynamicRocketSegment;
import rearth.oritech.spaceage.simulation.rocket.StaticRocketSegment;

import java.util.List;
import java.util.Map;
import java.util.OptionalInt;
import java.util.Set;
import java.util.UUID;
import java.util.function.Consumer;

public final class NetworkGameTests {

    private NetworkGameTests() {
    }

    private static FakePlayer player(ServerLevel level, BlockPos pos, String name) {

        var player = new FakePlayer(level, new GameProfile(UUID.randomUUID(), name)) {
            @Override
            public OptionalInt openMenu(MenuProvider provider, Consumer<RegistryFriendlyByteBuf> writer) {

                containerMenu = provider.createMenu(1, getInventory(), this);
                return OptionalInt.of(1);
            }
        };
        player.setPos(pos.getX() + .5, pos.getY() + .5, pos.getZ() + .5);
        return player;
    }

    public static void membership(GameTestHelper test) {

        var level = test.getLevel();
        var pos = test.absolutePos(new BlockPos(1, 2, 1));
        var systems = SpaceSimulationSavedData.get(level.getServer());
        var missions = MissionSavedData.get(level.getServer());
        var alice = player(level, pos, "Alice");
        var bob = player(level, pos, "Bob");
        var casey = player(level, pos, "Casey");
        var station = SpaceAgeBlocks.MISSION_CONTROL.get().defaultBlockState();
        level.setBlockAndUpdate(pos, station);
        level.setBlockAndUpdate(pos.east(), station);
        var first = (GroundStationBlockEntity) level.getBlockEntity(pos);
        var second = (GroundStationBlockEntity) level.getBlockEntity(pos.east());
        SpaceAgeAdvancements.checkPlayer(alice);
        test.assertTrue(systems.network(alice.getUUID()) == null, "Advancement checks leave new players unbound");
        NetworkMenu.openMachine(alice, first);
        var network = first.networkId();
        NetworkMenu.openMachine(bob, first);
        var original = bob.containerMenu;
        test.assertTrue(original instanceof MissionControlMenu && original.stillValid(bob)
                        && SpaceSimulationSavedData.getForPlayer(alice) == SpaceSimulationSavedData.getForPlayer(bob),
                "Opening the same machine shares one system");
        var id = UUID.randomUUID();
        var segment = new StaticRocketSegment(id, Set.of(new StaticRocketSegment.BlockData(BlockPos.ZERO,
                SpaceAgeBlocks.BASIC_BOOSTER_ROCKET.get().defaultBlockState())), Map.of(), 1, 1, 1000, 10000);
        var rocket = new ActiveRocketData(Map.of(id, segment), Map.of(id, new DynamicRocketSegment(10000, 1000, 1, Set.of())));
        missions.craft.put(rocket.getRocketId(), new MissionState(network, rocket, FlightPlan.empty(),
                MissionState.Position.surface(), SpaceSimulationSavedData.getForPlayer(bob).earthKnowledge.copy(), pos));
        NetworkMenu.openMachine(casey, second);
        var other = second.networkId();
        test.assertTrue(MissionNetworking.fleetPayload(bob).fleet().size() == 1
                && MissionNetworking.fleetPayload(casey).fleet().isEmpty(), "Only members see the shared fleet");
        NetworkMenu.openMachine(casey, first);
        var conflict = (NetworkMenu) casey.containerMenu;
        test.assertTrue(conflict.conflict() && network.equals(first.networkId()), "Opening a conflict leaves both networks untouched");
        alice.containerMenu.clickMenuButton(alice, NetworkMenu.SETTINGS);
        var settings = (NetworkMenu) alice.containerMenu;
        test.assertTrue(settings.members.equals(List.of("Alice", "Bob")), "Members include offline players");
        settings.clickMenuButton(alice, NetworkMenu.LEAVE);
        test.assertTrue(first.networkId() == null && systems.network(alice.getUUID()) == null
                && missions.craft.containsKey(rocket.getRocketId()), "Leaving unbinds only this station and keeps the shared fleet");
        test.assertTrue(!conflict.clickMenuButton(casey, NetworkMenu.OVERRIDE), "A stale override cannot rebind the station");
        NetworkMenu.openMachine(bob, first);
        NetworkMenu.openMachine(casey, first);
        casey.containerMenu.clickMenuButton(casey, NetworkMenu.OVERRIDE);
        test.assertTrue(casey.containerMenu instanceof MissionControlMenu && other.equals(first.networkId())
                && !original.stillValid(bob), "Override opens the new fleet and invalidates the old menu");
        NetworkMenu.openMachine(bob, first);
        bob.containerMenu.clickMenuButton(bob, NetworkMenu.OVERRIDE);
        bob.containerMenu.clickMenuButton(bob, NetworkMenu.SETTINGS);
        bob.containerMenu.clickMenuButton(bob, NetworkMenu.LEAVE);
        test.assertTrue(!systems.exists(network) && !missions.craft.containsKey(rocket.getRocketId()) && systems.exists(other),
                "The last departure removes just that network and its fleet");
        NetworkMenu.openMachine(alice, first);
        test.assertTrue(first.networkId() != null && !network.equals(first.networkId()), "A disconnected machine starts fresh");
        test.succeed();
    }
}
