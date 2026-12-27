package rearth.oritech.spaceage;

import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.item.ItemStack;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.fml.ModContainer;
import net.neoforged.fml.common.Mod;
import net.neoforged.fml.config.ModConfig;
import net.neoforged.neoforge.client.event.ClientPlayerNetworkEvent;
import net.neoforged.neoforge.client.event.EntityRenderersEvent;
import net.neoforged.neoforge.client.event.RegisterRenderPipelinesEvent;
import net.neoforged.neoforge.client.gui.ConfigurationScreen;
import net.neoforged.neoforge.client.gui.IConfigScreenFactory;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.event.entity.player.ItemTooltipEvent;
import rearth.oritech.spaceage.client.SpaceAgeClientConfig;
import rearth.oritech.spaceage.client.alien_deity.AlienDeityRenderer;
import rearth.oritech.spaceage.client.beam_aperture.GroundBeamRenderer;
import rearth.oritech.spaceage.client.cubesat.CubeSatRenderer;
import rearth.oritech.spaceage.client.hologram.HoloRenderer;
import rearth.oritech.spaceage.client.launch_ramp.ParticleLauncherRenderer;
import rearth.oritech.spaceage.client.mission_control.FleetViewPreferences;
import rearth.oritech.spaceage.client.mission_control.MissionControlRenderer;
import rearth.oritech.spaceage.client.planner.RocketFlightPlannerScreen;
import rearth.oritech.spaceage.client.robot_arm.RobotArmRenderer;
import rearth.oritech.spaceage.client.robot_arm.RobotWorkArea;
import rearth.oritech.spaceage.client.rocket.ExhaustParticle;
import rearth.oritech.spaceage.client.rocket.RocketClientController;
import rearth.oritech.spaceage.client.rocket.RocketEffects;
import rearth.oritech.spaceage.client.rocket.RocketRenderer;
import rearth.oritech.spaceage.client.StellarCoreRenderer;
import rearth.oritech.spaceage.client.rocket.ThrusterRenderer;
import rearth.oritech.spaceage.client.starmap.StarMapObjectRenderer;
import rearth.oritech.spaceage.client.trophy.SpaceTrophyRenderer;
import rearth.oritech.spaceage.client.vacuum_crafter.IndustrialProcessorRenderer;
import rearth.oritech.spaceage.datagen.SpaceAgeDataGenerators;
import rearth.oritech.spaceage.init.SpaceAgeBlockEntities;
import rearth.oritech.spaceage.init.SpaceAgeBlocks;
import rearth.oritech.spaceage.init.SpaceAgeDataMaps;
import rearth.oritech.spaceage.init.SpaceAgeEntityTypes;
import rearth.oritech.spaceage.init.SpaceAgeMenus;
import rearth.oritech.spaceage.simulation.DenseOres;
import rearth.oritech.spaceage.simulation.SpaceBalance;
import rearth.oritech.util.TooltipHelper;

import java.util.List;
import java.util.Locale;

@Mod(value = OritechSpaceAge.MOD_ID, dist = Dist.CLIENT)
public final class OritechSpaceAgeClient {

    public OritechSpaceAgeClient(IEventBus modEventBus, ModContainer modContainer) {

        modContainer.registerConfig(ModConfig.Type.CLIENT, SpaceAgeClientConfig.SPEC);
        modContainer.registerExtensionPoint(IConfigScreenFactory.class, ConfigurationScreen::new);
        OritechSpaceAge.LOGGER.info("Initializing Oritech: Space Age client");

        NeoForge.EVENT_BUS.addListener((ItemTooltipEvent event) -> {
            if (event.getItemStack().getItem() instanceof BlockItem item) {
                var block = item.getBlock();
                if (block == SpaceAgeBlocks.VACUUM_CRAFTER.get() || block == SpaceAgeBlocks.INDUSTRIAL_VACUUM_PROCESSOR.get()) {
                    var industrial = block == SpaceAgeBlocks.INDUSTRIAL_VACUUM_PROCESSOR.get();
                    event.getToolTip().add(Component.translatable(industrial ? "tooltip.oritech_space_age.industrial" : "tooltip.oritech_space_age.basic"));
                    event.getToolTip().add(Component.translatable(industrial ? "tooltip.oritech_space_age.industrial_cells" : "screen.oritech_space_age.pair.faces"));
                    event.getToolTip().add(Component.translatable("tooltip.oritech_space_age.zero_g"));
                } else if (block == SpaceAgeBlocks.CARGO.get()) {
                    event.getToolTip().add(Component.translatable("screen.oritech_space_age.pair.faces"));
                    event.getToolTip().add(Component.translatable("tooltip.oritech_space_age.cargo"));
                } else if (block == SpaceAgeBlocks.LUNAR_REGOLITH.get())
                    event.getToolTip().add(Component.translatable("tooltip.oritech_space_age.lunar_regolith"));
                else if (block == SpaceAgeBlocks.VOID_REGOLITH.get())
                    event.getToolTip().add(Component.translatable("tooltip.oritech_space_age.void_regolith"));
                else if (block == SpaceAgeBlocks.CRYSTAL_GLASS.get() || block == SpaceAgeBlocks.STELLAR_GEMS.get())
                    event.getToolTip().add(Component.translatable("tooltip.oritech_space_age.stellar_growth"));
                else if (block == SpaceAgeBlocks.EXOTIC_BOOSTER_ROCKET.get())
                    event.getToolTip().add(Component.translatable("tooltip.oritech_space_age.exotic"));
                else if (block == SpaceAgeBlocks.ELITE_BOOSTER_ROCKET.get())
                    event.getToolTip().add(Component.translatable("tooltip.oritech_space_age.elite"));
                else if (block == SpaceAgeBlocks.ION_BOOSTER_ROCKET.get())
                    event.getToolTip().add(Component.translatable("tooltip.oritech_space_age.ion"));
                var dense = DenseOres.family(BuiltInRegistries.BLOCK.getKey(item.getBlock()));
                if (dense != null) {
                    event.getToolTip().add(Component.translatable("tooltip.oritech_space_age.superdense_yield", new ItemStack(dense.output()).getHoverName()));
                    event.getToolTip().add(Component.translatable("tooltip.oritech_space_age.superdense_mass", (int) (dense.mass * 1_000)));
                }
                var quality = item.getBlock().builtInRegistryHolder().getData(SpaceAgeDataMaps.BEAM_APERTURE_MATERIALS);
                if (quality != null && quality > 0)
                    event.getToolTip().add(Component.translatable("tooltip.oritech_space_age.aperture_glass",
                            String.format(Locale.ROOT, "%.2f", quality), TooltipHelper.getEnergyText((long) (quality * SpaceBalance.BEAM_RF_PER_GLASS))));
            }
            if (event.getItemStack().is(SpaceAgeBlocks.BEAM_APERTURE.get().asItem())) {
                event.getToolTip().add(Component.translatable("tooltip.oritech_space_age.beam_aperture.structure"));
                event.getToolTip().add(Component.translatable("tooltip.oritech_space_age.beam_aperture.operation"));
            }
        });
        NeoForge.EVENT_BUS.addListener((ClientPlayerNetworkEvent.LoggingOut event) -> FleetViewPreferences.clearWorld());
        NeoForge.EVENT_BUS.addListener((ClientPlayerNetworkEvent.LoggingOut event) -> RocketFlightPlannerScreen.receiveEarthBiomes(List.of()));
        NeoForge.EVENT_BUS.addListener(RocketRenderer::onExtractRenderState);
        NeoForge.EVENT_BUS.addListener(RocketRenderer::onSubmitGeometry);
        NeoForge.EVENT_BUS.addListener(RocketEffects::tick);
        NeoForge.EVENT_BUS.addListener(RocketEffects::camera);
        modEventBus.addListener(ExhaustParticle::registerPipelines);
        modEventBus.addListener((RegisterRenderPipelinesEvent event) -> AlienDeityRenderer.registerPipelines(event));
        modEventBus.addListener((EntityRenderersEvent.RegisterRenderers event) -> event.registerEntityRenderer(SpaceAgeEntityTypes.ALIEN_DEITY.get(), AlienDeityRenderer::new));
        modEventBus.addListener(StarMapObjectRenderer::registerPipelines);
        NeoForge.EVENT_BUS.addListener((ClientPlayerNetworkEvent.LoggingOut event) -> RocketClientController.clearRockets());
        NeoForge.EVENT_BUS.addListener(HoloRenderer::extract);
        NeoForge.EVENT_BUS.addListener(HoloRenderer::submit);
        NeoForge.EVENT_BUS.addListener(HoloRenderer::render);
        NeoForge.EVENT_BUS.addListener(HoloRenderer::clear);
        NeoForge.EVENT_BUS.addListener(HoloRenderer::interact);
        NeoForge.EVENT_BUS.addListener(GroundBeamRenderer::extract);
        NeoForge.EVENT_BUS.addListener(GroundBeamRenderer::submit);
        NeoForge.EVENT_BUS.addListener(GroundBeamRenderer::clear);
        modEventBus.addListener((EntityRenderersEvent.RegisterRenderers event) -> event.registerBlockEntityRenderer(SpaceAgeBlockEntities.ROBOT_ARM.get(), RobotArmRenderer::new));
        modEventBus.addListener((EntityRenderersEvent.RegisterRenderers event) -> event.registerBlockEntityRenderer(
                SpaceAgeBlockEntities.STELLAR_CORE.get(), StellarCoreRenderer::new));
        modEventBus.addListener((EntityRenderersEvent.RegisterRenderers event) -> event.registerBlockEntityRenderer(SpaceAgeBlockEntities.THRUSTER.get(), ThrusterRenderer::new));
        modEventBus.addListener((EntityRenderersEvent.RegisterRenderers event) -> event.registerBlockEntityRenderer(SpaceAgeBlockEntities.CUBE_SAT.get(), CubeSatRenderer::new));
        modEventBus.addListener((EntityRenderersEvent.RegisterRenderers event) -> event.registerBlockEntityRenderer(SpaceAgeBlockEntities.LAUNCH_RAMP.get(), ParticleLauncherRenderer::new));
        modEventBus.addListener((EntityRenderersEvent.RegisterRenderers event) -> event.registerBlockEntityRenderer(
                SpaceAgeBlockEntities.INDUSTRIAL_VACUUM_PROCESSOR.get(), IndustrialProcessorRenderer::new));
        modEventBus.addListener((EntityRenderersEvent.RegisterRenderers event) -> event.registerBlockEntityRenderer(SpaceAgeBlockEntities.SPACE_TROPHY.get(), SpaceTrophyRenderer::new));
        modEventBus.addListener((EntityRenderersEvent.RegisterRenderers event) -> event.registerBlockEntityRenderer(SpaceAgeBlockEntities.GROUND_STATION.get(), MissionControlRenderer::new));
        NeoForge.EVENT_BUS.addListener(RobotWorkArea::extract);
        NeoForge.EVENT_BUS.addListener(RobotWorkArea::submit);
        modEventBus.addListener(SpaceAgeDataGenerators::gatherData);
        modEventBus.addListener(SpaceAgeMenus::registerScreens);
    }
}
