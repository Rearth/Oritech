package rearth.oritech.spaceage.network;

import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.network.PacketDistributor;
import net.neoforged.neoforge.network.handling.IPayloadContext;
import net.neoforged.neoforge.network.registration.PayloadRegistrar;
import rearth.oritech.api.networking.NetworkManager;
import rearth.oritech.spaceage.OritechSpaceAge;
import rearth.oritech.spaceage.block.assembler.RocketAssemblerMenu;
import rearth.oritech.spaceage.block.beam_aperture.BeamApertureMenu;
import rearth.oritech.spaceage.block.beam_aperture.BeamApertureMenu.Snapshot;
import rearth.oritech.spaceage.block.launch_ramp.LaunchRampMenu;
import rearth.oritech.spaceage.block.launch_ramp.LaunchRampBlockEntity;
import rearth.oritech.spaceage.block.assembler.RocketAssemblerBlockEntity;
import rearth.oritech.spaceage.block.vacuum_crafter.VacuumCrafterBlockEntity;
import rearth.oritech.spaceage.block.vacuum_crafter.VacuumCrafterMenu;
import rearth.oritech.spaceage.client.assembler.RocketAssemblerClientController;
import rearth.oritech.spaceage.client.rocket.RocketClientController;
import rearth.oritech.spaceage.client.rocket.RocketEffects;
import rearth.oritech.spaceage.init.SpaceAgeBlockEntities;
import rearth.oritech.spaceage.simulation.SpaceObjects;
import rearth.oritech.spaceage.simulation.SpaceBalance.OrbitSlot;
import rearth.oritech.spaceage.simulation.SpaceSimulation;
import rearth.oritech.spaceage.simulation.SpaceSimulation.SegmentRef;
import rearth.oritech.spaceage.simulation.mission.MissionSavedData;
import rearth.oritech.spaceage.simulation.rocket.ActiveRocketData;
import rearth.oritech.spaceage.simulation.rocket.SpacecraftModel;
import rearth.oritech.spaceage.simulation.service.RocketServiceSettings;

import java.util.List;
import java.util.UUID;

public final class RocketNetworking {

    private RocketNetworking() {
    }

    @SuppressWarnings("unchecked")
    public static void register(PayloadRegistrar registrar) {

        NetworkManager.registerCodec(ByteBufCodecs.fromCodecWithRegistries(ActiveRocketData.CODEC), ActiveRocketData.class);
        NetworkManager.registerCodec(ByteBufCodecs.fromCodecWithRegistries(RocketServiceSettings.CODEC), RocketServiceSettings.class);
        NetworkManager.registerCodec(Snapshot.STREAM_CODEC, Snapshot.class);
        registrar.playToClient(AperturePayload.TYPE, NetworkManager.getAutoCodec(AperturePayload.class), (payload, context) -> context.enqueueWork(() -> {
            if (context.player().containerMenu instanceof BeamApertureMenu menu
                    && menu.containerId == payload.menuId() && menu.pos.equals(payload.position()))
                menu.snapshot = payload.snapshot();
        }));
        NetworkManager.getAutoCodec(SpaceObjects.AsteroidMaterial.class);
        NetworkManager.getAutoCodec(SpaceSimulation.SpaceObjectData.class);
        NetworkManager.getAutoCodec(SpaceSimulation.SegmentRef.class);
        NetworkManager.getAutoCodec(SpaceSimulation.SegmentConfiguration.class);
        NetworkManager.getAutoCodec(SpaceSimulation.ActionAddon.class);
        NetworkManager.getAutoCodec(SpaceSimulation.ServiceSettings.class);
        NetworkManager.getAutoCodec(SpaceSimulation.FlightPlanAction.class);
        NetworkManager.getAutoCodec(SpaceSimulation.FlightPlanBranch.class);
        NetworkManager.getAutoCodec(SpaceSimulation.FlightPlan.class);
        NetworkManager.getAutoCodec(OrbitSlot.class);
        NetworkManager.getAutoCodec(SpaceSimulation.FlightPlannerSnapshot.class);

        NetworkManager.getAutoCodec(LaunchRampMenu.Status.class);
        registrar.playToClient(RampStatusPayload.TYPE, NetworkManager.getAutoCodec(RampStatusPayload.class), (payload, context) -> context.enqueueWork(() -> {
            if (context.player().containerMenu instanceof LaunchRampMenu menu && menu.containerId == payload.menuId())
                menu.receiveStatus(payload.status());
        }));
        registrar.playToServer(NameControllerPayload.TYPE, NetworkManager.getAutoCodec(NameControllerPayload.class), (payload, context) -> context.enqueueWork(() -> {
            var player = context.player();
            if (player.containerMenu instanceof VacuumCrafterMenu menu && menu.pos.equals(payload.position()) && menu.stillValid(player)
                    && player.level().getBlockEntity(menu.pos) instanceof VacuumCrafterBlockEntity controller)
                controller.setName(payload.name());
        }));
        registrar.playToClient(SyncRocketPayload.TYPE, NetworkManager.getAutoCodec(SyncRocketPayload.class),
                RocketNetworking::receiveRocket);
        registrar.playToClient(UnloadRocketPayload.TYPE, NetworkManager.getAutoCodec(UnloadRocketPayload.class),
                RocketNetworking::unloadRocket);
        registrar.playToClient(CollisionPayload.TYPE, NetworkManager.getAutoCodec(CollisionPayload.class),
                RocketNetworking::receiveCollision);
        registrar.playToClient(ClearRocketsPayload.TYPE, NetworkManager.getAutoCodec(ClearRocketsPayload.class),
                RocketNetworking::clearRockets);
        registrar.playToClient(AssemblerPreviewPayload.TYPE, NetworkManager.getAutoCodec(AssemblerPreviewPayload.class),
                RocketNetworking::receiveAssemblerPreview);
        registrar.playToClient(InvalidAssemblerPreviewPayload.TYPE, NetworkManager.getAutoCodec(InvalidAssemblerPreviewPayload.class),
                RocketNetworking::receiveInvalidAssemblerPreview);
        registrar.playToServer(SelectSpacecraftModel.TYPE, NetworkManager.getAutoCodec(SelectSpacecraftModel.class),
                (payload, context) -> context.enqueueWork(() -> selectSpacecraftModel(payload, context)));
        registrar.playToServer(LaunchRocketPayload.TYPE, NetworkManager.getAutoCodec(LaunchRocketPayload.class),
                RocketNetworking::launchRocket);
        registrar.playToServer(RequestFlightPlannerPayload.TYPE, NetworkManager.getAutoCodec(RequestFlightPlannerPayload.class),
                RocketNetworking::requestFlightPlanner);
        registrar.playToServer(SubmitFlightPlanPayload.TYPE, NetworkManager.getAutoCodec(SubmitFlightPlanPayload.class),
                RocketNetworking::submitFlightPlan);
        registrar.playToClient(FlightPlannerPayload.TYPE, NetworkManager.getAutoCodec(FlightPlannerPayload.class),
                RocketNetworking::receiveFlightPlanner);
    }

    public static void sendRocket(ServerPlayer player, ActiveRocketData rocket) {

        var mission = MissionSavedData.get(player.level().getServer()).craft.get(rocket.getRocketId());
        var engines = rocket.getStaticSegments().values().stream()
                .filter(segment -> mission == null || mission.plan.configurationFor(SegmentRef.of(segment)).usesEnginesDuring(mission.position.stage()))
                .map(segment -> segment.segmentId()).toList();
        PacketDistributor.sendToPlayer(player, new SyncRocketPayload(rocket, engines));
    }

    public static void unloadRocket(ServerPlayer player, UUID rocketId) {

        PacketDistributor.sendToPlayer(player, new UnloadRocketPayload(rocketId));
    }

    public static void sendCollision(ServerPlayer player, UUID rocketId, BlockPos position,
                                     double speedMetersPerSecond, float explosionStrength, boolean nuclearExplosion) {

        PacketDistributor.sendToPlayer(player,
                new CollisionPayload(rocketId, position, speedMetersPerSecond, explosionStrength, nuclearExplosion));
    }

    public static void clearRockets(ServerPlayer player) {

        PacketDistributor.sendToPlayer(player, ClearRocketsPayload.INSTANCE);
    }

    public static void sendAssemblerPreview(ServerPlayer player, BlockPos position, ActiveRocketData rocket) {

        if (rocket == null) {
            PacketDistributor.sendToPlayer(player, new InvalidAssemblerPreviewPayload(position));
        } else {
            PacketDistributor.sendToPlayer(player, new AssemblerPreviewPayload(position, rocket));
        }
    }

    private static void receiveRocket(SyncRocketPayload payload, IPayloadContext context) {

        context.enqueueWork(() -> RocketClientController.receiveRocket(payload.rocket(), payload.engineSegments()));
    }

    private static void unloadRocket(UnloadRocketPayload payload, IPayloadContext context) {

        context.enqueueWork(() -> {
            RocketClientController.removeRocket(payload.rocketId());
            OritechSpaceAge.LOGGER.debug("Unloaded orbiting rocket {} from the client", payload.rocketId());
        });
    }

    private static void receiveCollision(CollisionPayload payload, IPayloadContext context) {

        context.enqueueWork(() -> {
            RocketClientController.removeRocket(payload.rocketId());
            RocketEffects.impact(Vec3.atCenterOf(payload.position()), Math.min(2.5f, .5f + payload.explosionStrength() * .15f));
            OritechSpaceAge.LOGGER.debug("Received rocket collision {} at {}: speed={}m/s, strength={}, nuclear={}",
                    payload.rocketId(), payload.position(), payload.speedMetersPerSecond(),
                    payload.explosionStrength(), payload.nuclearExplosion());
        });
    }

    private static void clearRockets(ClearRocketsPayload payload, IPayloadContext context) {

        context.enqueueWork(RocketClientController::clearRockets);
    }

    private static void receiveAssemblerPreview(AssemblerPreviewPayload payload, IPayloadContext context) {

        context.enqueueWork(() -> RocketAssemblerClientController.receivePreview(payload.position(), payload.rocket()));
    }

    private static void receiveInvalidAssemblerPreview(InvalidAssemblerPreviewPayload payload, IPayloadContext context) {

        context.enqueueWork(() -> RocketAssemblerClientController.receivePreview(payload.position(), null));
    }

    private static void receiveFlightPlanner(FlightPlannerPayload payload, IPayloadContext context) {

        context.enqueueWork(() -> RocketAssemblerClientController.receiveFlightPlanner(payload.position(), payload.snapshot(), payload.replaceDraft()));
    }

    private static void requestFlightPlanner(RequestFlightPlannerPayload payload, IPayloadContext context) {

        if (!validAssemblerMenu(context, payload.position())) return;
        var player = (ServerPlayer) context.player();
        var menu = (RocketAssemblerMenu) player.containerMenu;
        sendFlightPlanner(player, menu);
    }

    private static void submitFlightPlan(SubmitFlightPlanPayload payload, IPayloadContext context) {

        if (!validAssemblerMenu(context, payload.position())) return;
        var player = (ServerPlayer) context.player();
        var menu = (RocketAssemblerMenu) player.containerMenu;
        var rocket = menu.getRocket();
        if (rocket == null || !rocket.getRocketId().equals(payload.rocketId())) return;

        menu.saveFlightPlan(player, payload.plan());
    }

    public static void sendFlightPlanner(ServerPlayer player, RocketAssemblerMenu menu) {

        FleetCategoryNetworking.send(player);
        var rocket = menu.getRocket();
        if (rocket == null) return;
        var snapshot = menu.createFlightPlannerSnapshot(player);
        PacketDistributor.sendToPlayer(player, new FlightPlannerPayload(menu.blockPos, snapshot));
    }

    private static boolean validAssemblerMenu(IPayloadContext context, BlockPos position) {

        return context.player() instanceof ServerPlayer player
                && player.containerMenu instanceof RocketAssemblerMenu menu
                && menu.blockPos.equals(position)
                && menu.stillValid(player);
    }

    private static void selectSpacecraftModel(SelectSpacecraftModel payload, IPayloadContext context) {

        if (!validAssemblerMenu(context, payload.position())) return;
        var player = (ServerPlayer) context.player();
        var menu = (RocketAssemblerMenu) player.containerMenu;
        var rocket = menu.getRocket();
        if (rocket == null || !rocket.getRocketId().equals(payload.rocketId())) return;
        var machine = player.level().getBlockEntity(menu.blockPos);
        if (machine instanceof RocketAssemblerBlockEntity assembler) assembler.setModelChoice(payload.model());
        else if (machine instanceof LaunchRampBlockEntity ramp) ramp.setModelChoice(payload.model());
        else return;
        rocket.setModelChoice(payload.model());
    }

    private static void launchRocket(LaunchRocketPayload payload, IPayloadContext context) {

        var player = context.player();
        if (!(player instanceof ServerPlayer serverPlayer)
                || !(serverPlayer.containerMenu instanceof RocketAssemblerMenu menu)
                || !menu.blockPos.equals(payload.position())
                || !menu.stillValid(serverPlayer)) {
            return;
        }

        var assembler = serverPlayer.level().getBlockEntity(payload.position(), SpaceAgeBlockEntities.ROCKET_ASSEMBLER.get());
        if (assembler.isPresent() && assembler.get().assemble(serverPlayer, payload.plan())) {
            serverPlayer.closeContainer();
        } else {
            serverPlayer.sendOverlayMessage(Component.translatable("message.oritech_space_age.rocket_invalid"));
        }
    }

    public record SelectSpacecraftModel(BlockPos position, UUID rocketId,
                                        SpacecraftModel model) implements CustomPacketPayload {

        public static final Type<SelectSpacecraftModel> TYPE = new Type<>(OritechSpaceAge.id("select_spacecraft_model"));

        @Override
        public Type<? extends CustomPacketPayload> type() {

            return TYPE;
        }
    }

    public record RampStatusPayload(int menuId, LaunchRampMenu.Status status) implements CustomPacketPayload {

        public static final Type<RampStatusPayload> TYPE = new Type<>(OritechSpaceAge.id("ramp_status"));

        @Override
        public Type<? extends CustomPacketPayload> type() {

            return TYPE;
        }
    }

    public record NameControllerPayload(BlockPos position, String name) implements CustomPacketPayload {

        public static final Type<NameControllerPayload> TYPE = new Type<>(OritechSpaceAge.id("name_controller"));

        @Override
        public Type<? extends CustomPacketPayload> type() {

            return TYPE;
        }
    }

    public record SyncRocketPayload(ActiveRocketData rocket, List<UUID> engineSegments) implements CustomPacketPayload {

        private static final Type<SyncRocketPayload> TYPE = new Type<>(OritechSpaceAge.id("sync_rocket"));

        @Override
        public Type<? extends CustomPacketPayload> type() {

            return TYPE;
        }
    }

    public record UnloadRocketPayload(UUID rocketId) implements CustomPacketPayload {

        private static final Type<UnloadRocketPayload> TYPE = new Type<>(OritechSpaceAge.id("unload_rocket"));

        @Override
        public Type<? extends CustomPacketPayload> type() {

            return TYPE;
        }
    }

    public record CollisionPayload(UUID rocketId, BlockPos position, double speedMetersPerSecond,
                                   float explosionStrength, boolean nuclearExplosion) implements CustomPacketPayload {

        private static final Type<CollisionPayload> TYPE = new Type<>(OritechSpaceAge.id("rocket_collision"));

        @Override
        public Type<? extends CustomPacketPayload> type() {

            return TYPE;
        }
    }

    public record ClearRocketsPayload() implements CustomPacketPayload {

        private static final ClearRocketsPayload INSTANCE = new ClearRocketsPayload();
        private static final Type<ClearRocketsPayload> TYPE = new Type<>(OritechSpaceAge.id("clear_rockets"));

        @Override
        public Type<? extends CustomPacketPayload> type() {

            return TYPE;
        }
    }

    public record AssemblerPreviewPayload(BlockPos position, ActiveRocketData rocket) implements CustomPacketPayload {

        private static final Type<AssemblerPreviewPayload> TYPE = new Type<>(OritechSpaceAge.id("assembler_preview"));

        @Override
        public Type<? extends CustomPacketPayload> type() {

            return TYPE;
        }
    }

    public record InvalidAssemblerPreviewPayload(BlockPos position) implements CustomPacketPayload {

        private static final Type<InvalidAssemblerPreviewPayload> TYPE = new Type<>(OritechSpaceAge.id("invalid_assembler_preview"));

        @Override
        public Type<? extends CustomPacketPayload> type() {

            return TYPE;
        }
    }

    public record AperturePayload(int menuId, BlockPos position, Snapshot snapshot) implements CustomPacketPayload {

        public static final Type<AperturePayload> TYPE = new Type<>(OritechSpaceAge.id("aperture"));

        @Override
        public Type<? extends CustomPacketPayload> type() {

            return TYPE;
        }
    }

    public record LaunchRocketPayload(BlockPos position,
                                      SpaceSimulation.FlightPlan plan) implements CustomPacketPayload {

        public static final Type<LaunchRocketPayload> TYPE = new Type<>(OritechSpaceAge.id("launch_rocket"));

        @Override
        public Type<? extends CustomPacketPayload> type() {

            return TYPE;
        }
    }

    public record RequestFlightPlannerPayload(BlockPos position) implements CustomPacketPayload {

        public static final Type<RequestFlightPlannerPayload> TYPE = new Type<>(OritechSpaceAge.id("request_flight_planner"));

        @Override
        public Type<? extends CustomPacketPayload> type() {

            return TYPE;
        }
    }

    public record SubmitFlightPlanPayload(BlockPos position, UUID rocketId,
                                          SpaceSimulation.FlightPlan plan) implements CustomPacketPayload {

        public static final Type<SubmitFlightPlanPayload> TYPE = new Type<>(OritechSpaceAge.id("submit_flight_plan"));

        @Override
        public Type<? extends CustomPacketPayload> type() {

            return TYPE;
        }
    }

    public record FlightPlannerPayload(BlockPos position,
                                       SpaceSimulation.FlightPlannerSnapshot snapshot,
                                       boolean replaceDraft) implements CustomPacketPayload {

        public static final Type<FlightPlannerPayload> TYPE = new Type<>(OritechSpaceAge.id("flight_planner"));

        public FlightPlannerPayload(BlockPos position, SpaceSimulation.FlightPlannerSnapshot snapshot) {

            this(position, snapshot, false);
        }

        @Override
        public Type<? extends CustomPacketPayload> type() {

            return TYPE;
        }
    }
}
