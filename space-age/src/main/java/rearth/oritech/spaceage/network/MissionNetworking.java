package rearth.oritech.spaceage.network;

import net.minecraft.core.UUIDUtil;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.chat.Component;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.Identifier;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.neoforged.neoforge.network.PacketDistributor;
import net.neoforged.neoforge.network.handling.IPayloadContext;
import net.neoforged.neoforge.network.registration.PayloadRegistrar;
import org.jspecify.annotations.Nullable;
import rearth.oritech.api.networking.NetworkManager;
import rearth.oritech.spaceage.OritechSpaceAge;
import rearth.oritech.spaceage.block.assembler.RocketAssemblerMenu;
import rearth.oritech.spaceage.block.mission_control.MissionControlMenu;
import rearth.oritech.spaceage.client.MissionNotifications;
import rearth.oritech.spaceage.client.mission_control.MissionControlScreen;
import rearth.oritech.spaceage.client.planner.RocketFlightPlannerScreen;
import rearth.oritech.spaceage.init.SpaceAgeComponents;
import rearth.oritech.spaceage.init.SpaceAgeItems;
import rearth.oritech.spaceage.recipe.VacuumRecipe;
import rearth.oritech.spaceage.simulation.AsteroidImpactRules;
import rearth.oritech.spaceage.simulation.SpaceSimulation;
import rearth.oritech.spaceage.simulation.SpaceObjects;
import rearth.oritech.spaceage.simulation.rocket.RocketSimulationController;
import rearth.oritech.spaceage.simulation.SpaceSimulationSavedData;
import rearth.oritech.spaceage.simulation.flight.RocketFlightPathCalculator;
import rearth.oritech.spaceage.simulation.flight.RocketFlightPlanRules;
import rearth.oritech.spaceage.simulation.mission.DockingTarget;
import rearth.oritech.spaceage.simulation.mission.MissionController;
import rearth.oritech.spaceage.simulation.mission.MissionForecast;
import rearth.oritech.spaceage.simulation.mission.MissionSavedData;
import rearth.oritech.spaceage.simulation.mission.MissionState;
import rearth.oritech.spaceage.simulation.mission.RocketDocking;
import rearth.oritech.spaceage.simulation.rocket.ActiveRocketData;
import rearth.oritech.spaceage.simulation.rocket.RocketPayloads;
import rearth.oritech.spaceage.simulation.service.RocketProcessingService;
import rearth.oritech.spaceage.simulation.survey.SpaceCommunications;
import rearth.oritech.spaceage.simulation.survey.EarthScan;

import java.util.HashSet;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;

public final class MissionNetworking {

    private MissionNetworking() {
    }

    @SuppressWarnings("unchecked")
    public static void register(PayloadRegistrar registrar) {

        NetworkManager.registerCodec(ByteBufCodecs.fromCodecWithRegistries(MissionState.Position.CODEC), MissionState.Position.class);
        NetworkManager.registerCodec(ByteBufCodecs.fromCodecWithRegistries(MissionState.Telemetry.CODEC), MissionState.Telemetry.class);
        NetworkManager.getAutoCodec(SpaceCommunications.Connection.class);
        NetworkManager.getAutoCodec(SpaceCommunications.NetworkStatus.class);
        NetworkManager.getAutoCodec(SpaceCommunications.Node.class);
        registerForecastCodecs();
        NetworkManager.getAutoCodec(FleetEntry.class);

        // to the client
        registrar.playToClient(FleetPayload.TYPE, NetworkManager.getAutoCodec(FleetPayload.class), (payload, context) -> context.enqueueWork(() ->
                MissionControlScreen.receive(payload)));
        registrar.playToClient(SelectedPayload.TYPE, NetworkManager.getAutoCodec(SelectedPayload.class), (payload, context) -> context.enqueueWork(() ->
                MissionControlScreen.select(payload)));
        registrar.playToClient(SurveyResultsPayload.TYPE, NetworkManager.getAutoCodec(SurveyResultsPayload.class), (payload, context) -> context.enqueueWork(() ->
                MissionNotifications.showSurveyResults(payload.discovered(), payload.updated())));
        NetworkManager.registerCodec(ByteBufCodecs.fromCodecWithRegistries(EarthScan.Report.CODEC), EarthScan.Report.class);
        registrar.playToClient(EarthReports.TYPE, NetworkManager.getAutoCodec(EarthReports.class), (payload, context) ->
                context.enqueueWork(() -> MissionControlScreen.receiveEarthReports(payload)));
        registrar.playToClient(SurveyNotice.TYPE, NetworkManager.getAutoCodec(SurveyNotice.class), (payload, context) ->
                context.enqueueWork(() -> MissionNotifications.showSurveyNotice(payload.kind())));
        registrar.playToClient(EarthBiomes.TYPE, NetworkManager.getAutoCodec(EarthBiomes.class), (payload, context) ->
                context.enqueueWork(() -> RocketFlightPlannerScreen.receiveEarthBiomes(payload.biomes())));

        // to the server
        registrar.playToServer(EarthReportRequest.TYPE, EarthReportRequest.STREAM_CODEC, MissionNetworking::earthReport);
        registrar.playToServer(FleetRequest.TYPE, NetworkManager.getAutoCodec(FleetRequest.class), MissionNetworking::request);

        registrar.playToServer(DebugSpeed.TYPE, NetworkManager.getAutoCodec(DebugSpeed.class), (payload, context) -> {
            if (!(context.player() instanceof ServerPlayer player) || !player.isCreative() || openMenu(player) == null)
                return;
            if (payload.multiplier() != 1 && payload.multiplier() != 5 && payload.multiplier() != 10) return;
            MissionSavedData.get(player.level().getServer()).debugSpeed = payload.multiplier();
            sendFleet(player);
        });

        registrar.playToServer(CancelCrafting.TYPE, NetworkManager.getAutoCodec(CancelCrafting.class), (payload, context) -> {
            if (!(context.player() instanceof ServerPlayer player) || openMenu(player) == null) return;
            var data = MissionSavedData.get(player.level().getServer());
            var state = data.craft.get(payload.id());
            if (state == null || !state.owner.equals(SpaceSimulationSavedData.networkOf(player)) || !state.canUpdateMission())
                return;

            RocketProcessingService.cancel(data, payload.id());
            sendFleet(player);
        });

        registrar.playToServer(DismissCraft.TYPE, NetworkManager.getAutoCodec(DismissCraft.class), (payload, context) -> {
            if (!(context.player() instanceof ServerPlayer player) || openMenu(player) == null) return;
            var data = MissionSavedData.get(player.level().getServer());
            if (!data.dismiss(SpaceSimulationSavedData.networkOf(player), payload.id())) return;
            sendFleet(player);
        });

        registrar.playToServer(DeleteCrafts.TYPE, NetworkManager.getAutoCodec(DeleteCrafts.class), (payload, context) -> {
            if (!(context.player() instanceof ServerPlayer player) || openMenu(player) == null) return;
            var server = player.level().getServer();
            var removed = MissionSavedData.get(server).deleteCrafts(SpaceSimulationSavedData.networkOf(player), payload.ids());
            RocketSimulationController.discard(server, removed);
            sendFleet(player);
        });

        registrar.playToServer(RedirectBeams.TYPE, NetworkManager.getAutoCodec(RedirectBeams.class), (payload, context) -> {
            if (!(context.player() instanceof ServerPlayer player) || openMenu(player) == null) return;
            var server = player.level().getServer();
            var data = MissionSavedData.get(server);
            var network = SpaceSimulationSavedData.networkOf(player);
            var stations = RocketDocking.targets(data, network);

            if (!payload.target().equals(SpaceObjects.EARTH_ID)
                    && stations.stream().noneMatch(station -> station.id().equals(payload.target()))) return;

            var system = SpaceSimulationSavedData.getForPlayer(player);
            var recipes = VacuumRecipe.all(server);
            var changed = 0;

            for (var id : payload.ids().stream().distinct().toList()) {
                var state = data.craft.get(id);
                if (state != null && state.owner.equals(network)
                        && MissionController.redirectBeam(state, payload.target(), payload.x(), payload.z(), system, recipes, stations))
                    changed++;
            }

            if (changed > 0) data.setDirty();
            player.sendOverlayMessage(Component.translatable("message.oritech_space_age.beams_redirected", changed, payload.ids().size()));
            sendFleet(player);
        });

        registrar.playToServer(CardRequest.TYPE, NetworkManager.getAutoCodec(CardRequest.class), MissionNetworking::card);
    }

    @SuppressWarnings("unchecked")
    public static void registerForecastCodecs() {

        NetworkManager.registerCodec(ByteBufCodecs.fromCodecWithRegistries(RocketFlightPathCalculator.CraftPath.CODEC), RocketFlightPathCalculator.CraftPath.class);
        NetworkManager.registerCodec(((StreamCodec<RegistryFriendlyByteBuf, AsteroidForecast>) NetworkManager.getAutoCodec(AsteroidForecast.class)).map(
                AsteroidForecast::path, AsteroidForecast::of), RocketFlightPathCalculator.AsteroidPath.class);
    }

    public static void sendFleet(ServerPlayer player) {

        FleetCategoryNetworking.send(player);
        PacketDistributor.sendToPlayer(player, fleetPayload(player));
    }

    public static FleetPayload fleetPayload(ServerPlayer player) {

        return fleetPayload(player, false);
    }

    private static FleetPayload fleetPayload(ServerPlayer player, boolean poll) {

        var data = MissionSavedData.get(player.level().getServer());
        var tick = MissionController.missionTime(player.level().getServer());
        var system = SpaceSimulationSavedData.getForPlayer(player);
        var recipes = VacuumRecipe.all(player.level().getServer());

        // Craft which are always included: the selected one, and those its cards refer to.
        var details = new HashSet<UUID>();
        if (player.containerMenu instanceof MissionControlMenu menu) {
            if (menu.selected != null) details.add(menu.selected);
            if (menu.detailTarget != null) details.add(menu.detailTarget);

            var selected = data.craft.get(menu.selected);
            if (selected != null)
                selected.plan.branches().stream().flatMap(branch -> branch.actions().stream()).forEach(action -> {
                    details.add(action.targetId());
                    details.add(action.settings().docking().host());
                    details.add(action.settings().processing().host());
                });
        }

        var network = SpaceSimulationSavedData.networkOf(player);
        var status = data.communications.network(network);

        // Polls only need craft that changed since the last packet. Any structural change sends the whole fleet.
        var since = Long.MIN_VALUE;
        if (player.containerMenu instanceof MissionControlMenu menu) {
            if (poll && system.id().equals(menu.sentSystem) && menu.sentRoster == data.schedule.rosterRevision
                    && status.equals(menu.network))
                since = menu.simulationTick;
            menu.sentSystem = system.id();
            menu.sentRoster = data.schedule.rosterRevision;
            menu.network = status;
            menu.simulationTick = tick;
        }

        var previous = since;
        var updates = data.craft.values().stream().filter(m -> m.owner.equals(network)
                && (details.contains(m.rocket.getRocketId()) || m.needsTelemetry(previous))).toList();
        var stations = RocketDocking.targets(data, network, details, updates);

        // Build station snapshots once for the packet, rather than copying every station per fleet entry.
        var entries = updates.stream().map(mission -> {
            var connection = data.communications.connection(mission);
            return new FleetEntry(mission.rocket.getRocketId(), player.containerMenu instanceof MissionControlMenu menu
                    && mission.rocket.getRocketId().equals(menu.selected) ? mission.telemetry(tick) : mission.summary(tick), connection.connected(),
                    mission.canDismiss() && !RocketDocking.linked(data, mission.rocket.getRocketId()),
                    connection, mission.navigationForecast(recipes));
        }).toList();

        var nodes = data.communications.nodes(network);
        return new FleetPayload(entries, system.id(), system.createMapObjectData(), tick, data.debugSpeed,
                status, nodes, stations, since != Long.MIN_VALUE);
    }

    public static void sendSurveyResults(MinecraftServer server, UUID owner, int discovered, int updated) {

        if (discovered + updated == 0) return;
        var systems = SpaceSimulationSavedData.get(server);
        for (var player : server.getPlayerList().getPlayers()) {
            if (owner.equals(systems.network(player.getUUID())))
                PacketDistributor.sendToPlayer(player, new SurveyResultsPayload(discovered, updated));
        }
    }

    public static void sendEarthReports(MinecraftServer server, UUID owner) {

        var systems = SpaceSimulationSavedData.get(server);
        for (var player : server.getPlayerList().getPlayers()) {
            if (!owner.equals(systems.network(player.getUUID()))) continue;
            PacketDistributor.sendToPlayer(player, new SurveyNotice(SurveyNotice.Kind.EARTH_RECEIVED));
            if (player.containerMenu instanceof MissionControlMenu menu && menu.stillValid(player))
                sendEarthReports(player, menu);
        }
    }

    private static void sendEarthReports(ServerPlayer player, MissionControlMenu menu) {

        var reports = SpaceSimulationSavedData.getForPlayer(player).earthKnowledge.earthReports();
        PacketDistributor.sendToPlayer(player, new EarthReports(menu.containerId, reports));
    }

    private static void earthReport(EarthReportRequest request, IPayloadContext context) {

        if (!(context.player() instanceof ServerPlayer player)) return;
        var menu = openMenu(player);
        if (menu == null || menu.containerId != request.menuId()) return;

        if (request.export().isEmpty()) {
            sendEarthReports(player, menu);
            return;
        }

        // Only export reports that this player has actually received from a mission.
        var reports = SpaceSimulationSavedData.getForPlayer(player).earthKnowledge.earthReports();
        for (var report : reports) {
            if (!report.id().equals(request.export().get()) || report.position().isEmpty()) continue;
            // Each exported map has its own ID, so it needs an empty slot.
            if (player.getInventory().getFreeSlot() < 0) {
                PacketDistributor.sendToPlayer(player, new SurveyNotice(SurveyNotice.Kind.INVENTORY_FULL));
                return;
            }

            player.getInventory().placeItemBackInInventory(report.createMap(player.level().getServer().overworld()));
            player.closeContainer();
            PacketDistributor.sendToPlayer(player, new SurveyNotice(SurveyNotice.Kind.MAP_EXPORTED));
            return;
        }
    }

    public static void sendEarthBiomes(ServerPlayer player) {

        PacketDistributor.sendToPlayer(player, new EarthBiomes(EarthScan.biomeIds(player.level().getServer().overworld())));
    }

    /**
     * The Mission Control this player currently uses, or null when the request is no longer valid.
     */
    private static @Nullable MissionControlMenu openMenu(ServerPlayer player) {

        return player.containerMenu instanceof MissionControlMenu menu && menu.stillValid(player) ? menu : null;
    }

    private static void request(FleetRequest payload, IPayloadContext context) {

        if (!(context.player() instanceof ServerPlayer player)) return;
        var menu = openMenu(player);
        if (menu == null) return;

        var network = SpaceSimulationSavedData.networkOf(player);
        var data = MissionSavedData.get(player.level().getServer());

        if (payload.equals(FleetRequest.POLL)) {
            FleetCategoryNetworking.send(player);
            PacketDistributor.sendToPlayer(player, fleetPayload(player, true));
            return;
        }

        // Looking at another craft only requests its details, without opening it.
        if (payload.edit) {
            menu.selected = payload.selected;
        } else {
            var target = data.craft.get(payload.selected);
            if (target != null && target.owner.equals(network)) menu.detailTarget = payload.selected;
        }

        sendFleet(player);
        if (!payload.edit) return;

        // Opening a craft also needs its full layout and the current program.
        var mission = data.craft.get(payload.selected);
        if (mission == null || !mission.owner.equals(network)) return;

        var connected = mission.canUpdateMission();
        var known = mission.telemetry(MissionController.missionTime(player.level().getServer()));
        menu.setPreview(known.rocket());

        var system = SpaceSimulationSavedData.getForPlayer(player);
        PacketDistributor.sendToPlayer(player, new SelectedPayload(known.position(),
                new SpaceSimulation.FlightPlannerSnapshot(system.id(), known.rocket().getRocketId(), system.createMapObjectData(), known.plan(),
                        RocketDocking.targets(data, network, Set.of(payload.selected))),
                known.rocket(), known.completed(), known.status(), connected));
    }

    public static void submit(ServerPlayer player, MissionControlMenu menu, SpaceSimulation.FlightPlan plan) {

        var data = MissionSavedData.get(player.level().getServer());
        var system = SpaceSimulationSavedData.getForPlayer(player);
        var recipes = VacuumRecipe.all(player.level().getServer());
        var network = SpaceSimulationSavedData.networkOf(player);
        var mission = data.craft.get(menu.selected);

        if (mission != null && mission.owner.equals(network))
            data.schedule.beforeCommand(player.level().getServer(), mission);

        var stations = RocketDocking.targets(data, network);
        var accepted = mission != null && mission.owner.equals(network)
                && MissionController.replace(mission,
                MissionController.resolveOrbitSlots(plan, data, network, mission.rocket.getRocketId()), system, recipes, stations);

        player.sendOverlayMessage(Component.translatable(accepted ? "message.oritech_space_age.mission_update_accepted"
                : "message.oritech_space_age.mission_update_rejected"));

        // Tell the player why the plan was rejected. Cards completed in the meantime are no longer part of it.
        if (!accepted && mission != null && mission.owner.equals(network) && mission.canUpdateMission()) {
            var finished = mission.completed.stream().map(SpaceSimulation.FlightPlanAction::id).collect(Collectors.toSet());
            var remaining = plan.withBranches(plan.branches().stream()
                    .map(b -> b.withActions(b.actions().stream().filter(a -> !finished.contains(a.id())).toList())).toList());
            var issues = RocketFlightPlanRules.inspect(remaining, mission.rocket, system.knownObjects(mission.knowledge),
                    false, mission.position, recipes, stations).issues();
            if (!issues.isEmpty()) player.sendOverlayMessage(issues.getFirst().description());
        }

        if (accepted) {
            data.setDirty();
            sendFleet(player);
            PacketDistributor.sendToPlayer(player, new SelectedPayload(mission.position,
                    new SpaceSimulation.FlightPlannerSnapshot(system.id(), mission.rocket.getRocketId(), system.createMapObjectData(), mission.plan, stations),
                    mission.rocket, List.copyOf(mission.completed), mission.status, true));
        }
    }

    private static void card(CardRequest payload, IPayloadContext context) {

        if (!(context.player() instanceof ServerPlayer player) || !(player.containerMenu instanceof RocketAssemblerMenu menu) || !menu.stillValid(player))
            return;

        var card = player.getMainHandItem().is(SpaceAgeItems.MISSION_CARD) ? player.getMainHandItem() : player.getOffhandItem();
        if (!card.is(SpaceAgeItems.MISSION_CARD)) {
            player.sendOverlayMessage(Component.translatable("message.oritech_space_age.hold_mission_card"));
            return;
        }

        var system = SpaceSimulationSavedData.getForPlayer(player);
        if (menu.getRocket() == null) return;

        if (payload.save) {
            var plan = validateCard(menu, payload.plan, system);
            if (plan == null || !sameActionCount(plan, payload.plan)) {
                player.sendOverlayMessage(Component.translatable("message.oritech_space_age.incompatible_mission"));
                return;
            }

            card.set(SpaceAgeComponents.MISSION.get(), new SpaceAgeComponents.MissionCard(system.id(), card.getHoverName().getString(), plan));
            player.sendOverlayMessage(Component.translatable("message.oritech_space_age.mission_saved"));
        } else {
            var stored = card.get(SpaceAgeComponents.MISSION.get());
            if (stored == null || !stored.system().equals(system.id())) {
                player.sendOverlayMessage(Component.translatable("message.oritech_space_age.invalid_mission_card"));
                return;
            }

            var plan = validateCard(menu, stored.plan(), system);
            if (plan == null || !sameActionCount(plan, stored.plan())) {
                player.sendOverlayMessage(Component.translatable("message.oritech_space_age.mission_card_mismatch"));
                return;
            }

            PacketDistributor.sendToPlayer(player, new RocketNetworking.FlightPlannerPayload(menu.blockPos,
                    new SpaceSimulation.FlightPlannerSnapshot(system.id(), menu.getRocket().getRocketId(), system.createMapObjectData(), plan,
                            RocketDocking.targets(MissionSavedData.get(player.level().getServer()), SpaceSimulationSavedData.networkOf(player))), true));
        }
    }

    private static SpaceSimulation.FlightPlan validateCard(RocketAssemblerMenu menu, SpaceSimulation.FlightPlan plan, SpaceSimulation system) {

        var anchors = RocketPayloads.planView(menu.getRocket()).getStaticSegments().values().stream().map(SpaceSimulation.SegmentRef::of).toList();
        if (plan.segmentConfigurations().stream().anyMatch(c -> !anchors.contains(c.segment()))) return null;
        if (plan.branches().size() > RocketFlightPlanRules.MAX_BRANCHES || plan.branches().stream().mapToInt(b -> b.actions().size()).sum() > RocketFlightPlanRules.MAX_ACTIONS)
            return null;
        return plan;
    }

    private static boolean sameActionCount(SpaceSimulation.FlightPlan a, SpaceSimulation.FlightPlan b) {

        return a.branches().stream().mapToInt(x -> x.actions().size()).sum() == b.branches().stream().mapToInt(x -> x.actions().size()).sum();
    }

    public record EarthReports(int menuId, List<EarthScan.Report> reports) implements CustomPacketPayload {

        public static final Type<EarthReports> TYPE = new Type<>(OritechSpaceAge.id("earth_reports"));

        @Override
        public Type<? extends CustomPacketPayload> type() {

            return TYPE;
        }
    }

    public record SurveyNotice(Kind kind) implements CustomPacketPayload {

        public static final Type<SurveyNotice> TYPE = new Type<>(OritechSpaceAge.id("survey_notice"));

        @Override
        public Type<? extends CustomPacketPayload> type() {

            return TYPE;
        }

        public enum Kind {

            EARTH_RECEIVED, MAP_EXPORTED, INVENTORY_FULL
        }
    }

    public record EarthBiomes(List<Identifier> biomes) implements CustomPacketPayload {

        public static final Type<EarthBiomes> TYPE = new Type<>(OritechSpaceAge.id("earth_biomes"));

        @Override
        public Type<? extends CustomPacketPayload> type() {

            return TYPE;
        }
    }

    public record EarthReportRequest(int menuId, Optional<UUID> export) implements CustomPacketPayload {

        public static final Type<EarthReportRequest> TYPE = new Type<>(OritechSpaceAge.id("earth_report_request"));
        public static final StreamCodec<RegistryFriendlyByteBuf, EarthReportRequest> STREAM_CODEC = StreamCodec.composite(
                ByteBufCodecs.VAR_INT, EarthReportRequest::menuId,
                ByteBufCodecs.optional(UUIDUtil.STREAM_CODEC), EarthReportRequest::export, EarthReportRequest::new);

        @Override
        public Type<? extends CustomPacketPayload> type() {

            return TYPE;
        }
    }

    /**
     * An empty impact list represents a coast that never hits Earth.
     */
    public record AsteroidForecast(UUID asteroid, List<RocketFlightPathCalculator.MotionSample> samples,
                                   List<AsteroidImpactRules.ImpactPrediction> impacts, int uncertainty) {

        static AsteroidForecast of(RocketFlightPathCalculator.AsteroidPath path) {

            return new AsteroidForecast(path.asteroidId(), path.samples(),
                    path.earthImpact() == null ? List.of() : List.of(path.earthImpact()), path.landingUncertaintyBlocks());
        }

        RocketFlightPathCalculator.AsteroidPath path() {

            return new RocketFlightPathCalculator.AsteroidPath(asteroid, samples, impacts.isEmpty() ? null : impacts.getFirst(), uncertainty);
        }
    }

    public record FleetEntry(UUID id, MissionState.Telemetry telemetry, boolean connected, boolean dismissible,
                             SpaceCommunications.Connection communication,
                             MissionForecast.Navigation navigation) {

    }

    public record FleetPayload(List<FleetEntry> fleet, UUID system, List<SpaceSimulation.SpaceObjectData> objects,
                               long simulationTick, int debugSpeed, SpaceCommunications.NetworkStatus network,
                               List<SpaceCommunications.Node> nodes,
                               List<DockingTarget> stations, boolean incremental) implements CustomPacketPayload {

        public static final Type<FleetPayload> TYPE = new Type<>(OritechSpaceAge.id("fleet"));

        public FleetPayload(List<FleetEntry> fleet, UUID system, List<SpaceSimulation.SpaceObjectData> objects,
                            long simulationTick, int debugSpeed, SpaceCommunications.NetworkStatus network,
                            List<SpaceCommunications.Node> nodes, List<DockingTarget> stations) {

            this(fleet, system, objects, simulationTick, debugSpeed, network, nodes, stations, false);
        }

        public Type<? extends CustomPacketPayload> type() {

            return TYPE;
        }
    }

    public record FleetRequest(UUID selected, boolean edit) implements CustomPacketPayload {

        public static final Type<FleetRequest> TYPE = new Type<>(OritechSpaceAge.id("fleet_request"));
        // Periodic telemetry refresh that keeps the current selection.
        public static final FleetRequest POLL = new FleetRequest(new UUID(0, 0), false);

        public Type<? extends CustomPacketPayload> type() {

            return TYPE;
        }
    }

    public record CardRequest(boolean save, SpaceSimulation.FlightPlan plan) implements CustomPacketPayload {

        public static final Type<CardRequest> TYPE = new Type<>(OritechSpaceAge.id("mission_card"));

        public Type<? extends CustomPacketPayload> type() {

            return TYPE;
        }
    }

    public record SelectedPayload(MissionState.Position position, SpaceSimulation.FlightPlannerSnapshot snapshot,
                                  ActiveRocketData rocket, List<SpaceSimulation.FlightPlanAction> completed,
                                  String status, boolean connected) implements CustomPacketPayload {

        public static final Type<SelectedPayload> TYPE = new Type<>(OritechSpaceAge.id("selected_mission"));

        public Type<? extends CustomPacketPayload> type() {

            return TYPE;
        }
    }

    public record DebugSpeed(int multiplier) implements CustomPacketPayload {

        public static final Type<DebugSpeed> TYPE = new Type<>(OritechSpaceAge.id("mission_debug_speed"));

        public Type<? extends CustomPacketPayload> type() {

            return TYPE;
        }
    }

    public record CancelCrafting(UUID id) implements CustomPacketPayload {

        public static final Type<CancelCrafting> TYPE = new Type<>(OritechSpaceAge.id("cancel_crafting"));

        public Type<? extends CustomPacketPayload> type() {

            return TYPE;
        }
    }

    public record RedirectBeams(List<UUID> ids, UUID target, int x, int z) implements CustomPacketPayload {

        public static final Type<RedirectBeams> TYPE = new Type<>(OritechSpaceAge.id("redirect_beams"));

        public Type<? extends CustomPacketPayload> type() {

            return TYPE;
        }
    }

    public record DeleteCrafts(List<UUID> ids) implements CustomPacketPayload {

        public static final Type<DeleteCrafts> TYPE = new Type<>(OritechSpaceAge.id("delete_crafts"));

        public Type<? extends CustomPacketPayload> type() {

            return TYPE;
        }
    }

    public record DismissCraft(UUID id) implements CustomPacketPayload {

        public static final Type<DismissCraft> TYPE = new Type<>(OritechSpaceAge.id("dismiss_craft"));

        public Type<? extends CustomPacketPayload> type() {

            return TYPE;
        }
    }

    public record SurveyResultsPayload(int discovered, int updated) implements CustomPacketPayload {

        public static final Type<SurveyResultsPayload> TYPE = new Type<>(OritechSpaceAge.id("survey_results"));

        public Type<? extends CustomPacketPayload> type() {

            return TYPE;
        }
    }
}
