package rearth.oritech.spaceage;

import com.mojang.logging.LogUtils;
import net.minecraft.resources.Identifier;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.CreativeModeTabs;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.fml.ModContainer;
import net.neoforged.fml.common.Mod;
import net.neoforged.fml.config.ModConfig;
import net.neoforged.fml.event.lifecycle.FMLCommonSetupEvent;
import net.neoforged.neoforge.capabilities.Capabilities;
import net.neoforged.neoforge.capabilities.RegisterCapabilitiesEvent;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.event.BuildCreativeModeTabContentsEvent;
import net.neoforged.neoforge.event.OnDatapackSyncEvent;
import net.neoforged.neoforge.event.entity.EntityAttributeCreationEvent;
import net.neoforged.neoforge.event.entity.player.PlayerEvent;
import net.neoforged.neoforge.event.server.ServerAboutToStartEvent;
import net.neoforged.neoforge.event.tick.ServerTickEvent;
import net.neoforged.neoforge.network.event.RegisterPayloadHandlersEvent;
import org.slf4j.Logger;
import rearth.oritech.Oritech;
import rearth.oritech.spaceage.block.addon.AstralAddonBlock;
import rearth.oritech.spaceage.block.basic.StellarLighting;
import rearth.oritech.spaceage.block.cubesat.CubeSatSplicerBehavior;
import rearth.oritech.spaceage.block.launch_ramp.LaunchRampImpactBehavior;
import rearth.oritech.spaceage.block.robot_arm.RobotRecording;
import rearth.oritech.spaceage.entity.AlienDeityEntity;
import rearth.oritech.spaceage.init.SpaceAgeBlockEntities;
import rearth.oritech.spaceage.init.SpaceAgeBlocks;
import rearth.oritech.spaceage.init.SpaceAgeComponents;
import rearth.oritech.spaceage.init.SpaceAgeCreativeTabs;
import rearth.oritech.spaceage.init.SpaceAgeDataMaps;
import rearth.oritech.spaceage.init.SpaceAgeEntityTypes;
import rearth.oritech.spaceage.init.SpaceAgeItems;
import rearth.oritech.spaceage.init.SpaceAgeMenus;
import rearth.oritech.spaceage.init.SpaceAgeRecipes;
import rearth.oritech.spaceage.init.SpaceAgeSounds;
import rearth.oritech.spaceage.item.AstralShield;
import rearth.oritech.spaceage.network.AstralShieldNetworking;
import rearth.oritech.spaceage.network.DeitySiphonNetworking;
import rearth.oritech.spaceage.network.FleetCategoryNetworking;
import rearth.oritech.spaceage.network.GroundBeamNetworking;
import rearth.oritech.spaceage.network.HoloNetworking;
import rearth.oritech.spaceage.network.MissionNetworking;
import rearth.oritech.spaceage.network.RobotNetworking;
import rearth.oritech.spaceage.network.RocketNetworking;
import rearth.oritech.spaceage.simulation.ResourceBodies;
import rearth.oritech.spaceage.simulation.SpaceAgeAdvancements;
import rearth.oritech.spaceage.simulation.SpaceAgeGameTests;
import rearth.oritech.spaceage.simulation.SpaceSimulationSavedData;
import rearth.oritech.spaceage.simulation.generation.AsteroidGenerator;
import rearth.oritech.spaceage.simulation.mission.MissionController;
import rearth.oritech.spaceage.simulation.rocket.RocketSimulationController;

import java.util.List;

@Mod(OritechSpaceAge.MOD_ID)
public final class OritechSpaceAge {

    public static final String MOD_ID = "oritech_space_age";
    public static final Logger LOGGER = LogUtils.getLogger();

    public OritechSpaceAge(IEventBus modEventBus, ModContainer modContainer) {

        modContainer.registerConfig(ModConfig.Type.SERVER, SpaceAgeConfig.SPEC);
        LOGGER.info("Initializing Oritech: Space Age with {}", Oritech.MOD_ID);
        SpaceAgeGameTests.FUNCTIONS.register(modEventBus);
        modEventBus.addListener(SpaceAgeGameTests::register);

        NeoForge.EVENT_BUS.addListener(this::onServerTickPost);
        NeoForge.EVENT_BUS.addListener(this::onPlayerLoggedIn);
        NeoForge.EVENT_BUS.addListener(this::onPlayerChangedDimension);
        NeoForge.EVENT_BUS.addListener(AstralShield::onEquip);
        NeoForge.EVENT_BUS.addListener(AstralShield::onImpact);
        NeoForge.EVENT_BUS.addListener(AstralShield::onDamage);
        modEventBus.addListener(this::addNetworkHandlers);
        modEventBus.addListener(SpaceAgeDataMaps::register);
        modEventBus.addListener(ResourceBodies::register);
        modEventBus.addListener(AsteroidGenerator::register);
        NeoForge.EVENT_BUS.addListener((ServerAboutToStartEvent event) ->
                AsteroidGenerator.definitions(event.getServer().registryAccess()).validateBlocks());
        modEventBus.addListener((FMLCommonSetupEvent event) -> event.enqueueWork(() -> {
            CubeSatSplicerBehavior.register();
            LaunchRampImpactBehavior.register();
        }));
        modEventBus.addListener((RegisterCapabilitiesEvent event) ->
                event.registerBlockEntity(Capabilities.Energy.BLOCK,
                        SpaceAgeBlockEntities.BEAM_APERTURE.get(), (entity, side) -> entity.energy));

        RobotRecording.register();
        StellarLighting.register(modEventBus);
        modEventBus.addListener((RegisterCapabilitiesEvent event) -> {
            event.registerBlockEntity(Capabilities.Energy.BLOCK, SpaceAgeBlockEntities.ROBOT_ARM.get(), (entity, side) -> entity.getEnergyStorage());
            event.registerBlockEntity(Capabilities.Item.BLOCK, SpaceAgeBlockEntities.ROBOT_ARM.get(), (entity, side) -> entity.inventory.getExternalAccess());
            event.registerBlockEntity(Capabilities.Energy.BLOCK, SpaceAgeBlockEntities.DEITY_SIPHON.get(), (entity, side) -> entity.getEnergyStorage());
            event.registerBlockEntity(Capabilities.Fluid.BLOCK, SpaceAgeBlockEntities.DEITY_SIPHON.get(), (entity, side) -> entity.tank);
        });

        SpaceAgeComponents.COMPONENTS.register(modEventBus);
        SpaceAgeRecipes.TYPES.register(modEventBus);
        SpaceAgeRecipes.SERIALIZERS.register(modEventBus);
        NeoForge.EVENT_BUS.addListener((OnDatapackSyncEvent event) ->
                event.sendRecipes(List.of(SpaceAgeRecipes.VACUUM_CRAFTING.get(), SpaceAgeRecipes.ROCKET_PAYLOAD.get(),
                        SpaceAgeRecipes.ALIEN_TRANSFORMATION.get())));
        SpaceAgeItems.addBlockItems();
        SpaceAgeBlocks.BLOCKS.register(modEventBus);
        SpaceAgeItems.ITEMS.register(modEventBus);
        SpaceAgeEntityTypes.ENTITY_TYPES.register(modEventBus);
        modEventBus.addListener((EntityAttributeCreationEvent event) ->
                event.put(SpaceAgeEntityTypes.ALIEN_DEITY.get(), AlienDeityEntity.attributes().build()));
        SpaceAgeBlockEntities.BLOCK_ENTITY_TYPES.register(modEventBus);
        modEventBus.addListener(AstralAddonBlock::addToAddonEntity);
        SpaceAgeMenus.MENUS.register(modEventBus);
        SpaceAgeCreativeTabs.TABS.register(modEventBus);
        modEventBus.addListener((BuildCreativeModeTabContentsEvent event) -> {
            if (event.getTabKey() == CreativeModeTabs.SPAWN_EGGS)
                event.accept(SpaceAgeItems.ALIEN_DEITY_SPAWN_EGG.get());
        });
        SpaceAgeSounds.SOUND_EVENTS.register(modEventBus);
    }

    public static Identifier id(String path) {

        return Identifier.fromNamespaceAndPath(MOD_ID, path);
    }

    private void addNetworkHandlers(RegisterPayloadHandlersEvent event) {

        RocketNetworking.register(event.registrar("1"));
        MissionNetworking.register(event.registrar("1"));
        HoloNetworking.register(event.registrar("1"));
        FleetCategoryNetworking.register(event.registrar("1"));
        GroundBeamNetworking.register(event.registrar("1"));
        StellarLighting.registerNetwork(event.registrar("1"));
        RobotNetworking.register(event.registrar("1"));
        DeitySiphonNetworking.register(event.registrar("1"));
        AstralShieldNetworking.register(event.registrar("1"));
    }

    private void onServerTickPost(ServerTickEvent.Post event) {

        RocketSimulationController.tick(event.getServer());
        MissionController.tick(event.getServer());
        SpaceAgeAdvancements.tick(event.getServer());
    }

    private void onPlayerLoggedIn(PlayerEvent.PlayerLoggedInEvent event) {

        if (event.getEntity() instanceof ServerPlayer serverPlayer) {
            RocketSimulationController.syncActiveRocketsToPlayer(serverPlayer);
            SpaceSimulationSavedData.get(serverPlayer.level().getServer()).refreshName(serverPlayer);
            MissionNetworking.sendEarthBiomes(serverPlayer);
        }
    }

    private void onPlayerChangedDimension(PlayerEvent.PlayerChangedDimensionEvent event) {

        if (event.getEntity() instanceof ServerPlayer serverPlayer) {
            RocketSimulationController.syncActiveRocketsToPlayer(serverPlayer);
        }
    }
}
