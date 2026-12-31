package rearth.oritech;

import com.mojang.blaze3d.platform.InputConstants;
import earth.terrarium.athena.api.client.models.FactoryManager;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.minecraft.client.model.HumanoidModel;
import net.minecraft.data.advancements.AdvancementProvider;
import net.minecraft.data.loot.LootTableProvider;
import net.minecraft.network.chat.Component;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.crafting.RecipeMap;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.storage.loot.parameters.LootContextParamSets;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.EventPriority;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.fml.ModContainer;
import net.neoforged.fml.ModList;
import net.neoforged.fml.common.Mod;
import net.neoforged.fml.config.ModConfig;
import net.neoforged.neoforge.client.event.*;
import net.neoforged.neoforge.client.extensions.common.IClientItemExtensions;
import net.neoforged.neoforge.client.extensions.common.RegisterClientExtensionsEvent;
import net.neoforged.neoforge.client.gui.ConfigurationScreen;
import net.neoforged.neoforge.client.gui.IConfigScreenFactory;
import net.neoforged.neoforge.client.network.ClientPacketDistributor;
import net.neoforged.neoforge.client.network.event.RegisterClientPayloadHandlersEvent;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.data.event.GatherDataEvent;
import org.jspecify.annotations.Nullable;
import org.lwjgl.glfw.GLFW;
import rearth.oritech.block.entity.augmenter.PlayerAugments;
import rearth.oritech.block.logistics.PipeToolPreview;
import rearth.oritech.block.logistics.payload.PipeMovementPayload;
import rearth.oritech.client.cablesurfer.ActiveCableRenderer;
import rearth.oritech.client.cablesurfer.ClientZiplineHandler;
import rearth.oritech.client.cablesurfer.ZiplineFxHandler;
import rearth.oritech.client.drone.DroneControls;
import rearth.oritech.client.drone.DroneVehicleRenderer;
import rearth.oritech.client.init.*;
import rearth.oritech.client.model.PipeCoreModel;
import rearth.oritech.client.renderers.BlockOutlineRenderer;
import rearth.oritech.client.renderers.MachineOutlineRenderer;
import rearth.oritech.client.renderers.NuclearExplosionRenderer;
import rearth.oritech.client.renderers.OreFinderRenderer;
import rearth.oritech.client.renderers.PortableTankItemRenderer;
import rearth.oritech.client.renderers.ResonatorRenderer;
import rearth.oritech.client.renderers.models.ColoredConnectedBlockModel;
import rearth.oritech.client.renderers.pipes.PipeMovementRenderer;
import rearth.oritech.client.renderers.pipes.PipeOutlineRenderer;
import rearth.oritech.client.ui.AugmentSelectionScreen;
import rearth.oritech.client.ui.render.PreviewBlockRenderTypes;
import rearth.oritech.datagen.*;
import rearth.oritech.datagen.builders.OritechAugmentDataGenerator;
import rearth.oritech.datagen.tags.BlockTagGenerator;
import rearth.oritech.datagen.tags.EntityTagGenerator;
import rearth.oritech.datagen.tags.FluidTagGenerator;
import rearth.oritech.datagen.tags.ItemTagGenerator;
import rearth.oritech.init.ToolsContent;
import rearth.oritech.init.recipes.RecipeContent;
import rearth.oritech.item.tools.EndericRailgunItem;
import rearth.oritech.item.tools.harvesting.PromethiumPickaxeItem;
import rearth.oritech.item.tools.util.ClientTickableItem;

import java.util.List;
import java.util.Set;

@Mod(value = Oritech.MOD_ID, dist = Dist.CLIENT)
public final class OritechClient {

    public static final KeyMapping.Category ORITECH_KEYS_CATEGORY = new KeyMapping.Category(Oritech.id("keys"));
    public static final KeyMapping AUGMENT_SELECTOR = new KeyMapping("key.oritech.augment_screen", GLFW.GLFW_KEY_G, ORITECH_KEYS_CATEGORY);

    public static AugmentSelectionScreen activeScreen = null;

    public static boolean laserActive = false;

    public OritechClient(IEventBus modEventBus, ModContainer container) {
        Oritech.LOGGER.info("Oritech client initialization");

        FactoryManager.register(Oritech.id("colored_ctm"), json -> () -> new ColoredConnectedBlockModel(json));

        container.registerExtensionPoint(IConfigScreenFactory.class, ConfigurationScreen::new);

        container.registerConfig(ModConfig.Type.CLIENT, OritechClientConfig.CLIENT_SPEC);

        var neoEventBus = NeoForge.EVENT_BUS;

        var droneControls = new DroneControls();
        neoEventBus.addListener(droneControls::onMovementInput);
        neoEventBus.addListener(droneControls::onKeyInput);
        neoEventBus.addListener(droneControls::onMouseInput);
        neoEventBus.addListener(droneControls::onLogout);
        neoEventBus.addListener(RenderPlayerEvent.Pre.class, DroneVehicleRenderer::tiltPilot);

        neoEventBus.addListener(this::onPreClientTick);
        neoEventBus.addListener(this::onPostClientTick);
        neoEventBus.addListener(this::onMouseClicked);
        neoEventBus.addListener(this::onBlockOutlinesRendered);
        neoEventBus.addListener(this::onPlayerLoggingIn);

        // Update the shared recipes before JEI handles the same event.
        neoEventBus.addListener(EventPriority.HIGHEST, (RecipesReceivedEvent event) -> RecipeContent.setClientRecipes(event.getRecipeMap()));
        neoEventBus.addListener((ClientPlayerNetworkEvent.LoggingOut event) -> RecipeContent.setClientRecipes(RecipeMap.EMPTY));

        neoEventBus.addListener(PipeMovementRenderer::tick);
        neoEventBus.addListener(PipeMovementRenderer::extract);
        neoEventBus.addListener(PipeMovementRenderer::submit);
        neoEventBus.addListener(PipeMovementRenderer::renderEnergy);

        neoEventBus.addListener(NuclearExplosionRenderer::extract);
        neoEventBus.addListener(NuclearExplosionRenderer::submit);
        neoEventBus.addListener(NuclearExplosionRenderer::onLogout);

        // zipline cable rendering uses the split-phase extraction/submission render flow
        neoEventBus.addListener(ActiveCableRenderer::onExtractRenderState);
        neoEventBus.addListener(ActiveCableRenderer::onSubmitGeometry);
        neoEventBus.addListener(ZiplineFxHandler::onLogout);

        // ore-scanner highlight uses the same split-phase world-render flow
        neoEventBus.addListener(ResonatorRenderer::onAfterLevel);
        neoEventBus.addListener(MachineOutlineRenderer::onExtractBlockOutline);
        neoEventBus.addListener(ResonatorRenderer::onExtractRenderState);
        neoEventBus.addListener(ResonatorRenderer::onLogout);
        neoEventBus.addListener(OreFinderRenderer::onFrameGraphSetup);
        neoEventBus.addListener(OreFinderRenderer::onExtractRenderState);
        neoEventBus.addListener(OreFinderRenderer::onSubmitGeometry);

        modEventBus.addListener(this::registerBindings);
        modEventBus.addListener(this::registerClientPayloadHandlers);
        modEventBus.addListener(this::registerClientExtensions);
        modEventBus.addListener(this::registerSpecialModelRenderers);
        modEventBus.addListener(this::registerBlockStateModels);
        modEventBus.addListener(this::gatherData);
        modEventBus.addListener(ModScreens::registerScreens);
        modEventBus.addListener(ModRenderers::registerRenderers);
        modEventBus.addListener(ClientGuiRenderers::registerPipRenderers);
        modEventBus.addListener(FluidModelContent::registerFluidModels);
        modEventBus.addListener(OreFinderRenderer::registerPipelines);
        modEventBus.addListener(ResonatorRenderer::registerPipelines);
        modEventBus.addListener(PreviewBlockRenderTypes::registerPipelines);
    }

    // client datagen
    public void gatherData(GatherDataEvent.Client event) {
        event.createProvider(ModelGenerator::new);
        event.createProvider(GeoItemModelGenerator::new);
        event.createProvider(BlockTagGenerator::new);
        event.createProvider(ItemTagGenerator::new);
        event.createProvider(FluidTagGenerator::new);
        event.createProvider(EntityTagGenerator::new);
        event.createProvider(OritechDataMapProvider::new);

        var generator = event.getGenerator();
        var packOutput = generator.getPackOutput();
        var lookupProvider = event.getLookupProvider();

        // Register Recipe Generator
        generator.addProvider(true, new RecipeGenerator.Runner(packOutput, lookupProvider));

        generator.addProvider(true, new OritechAugmentDataGenerator(packOutput, lookupProvider));

        event.createProvider((output, provider) ->
                new AdvancementProvider(output, provider, List.of(new AdvancementGenerator())));

        // no idea why this is on the client, but oh well
        event.createProvider((output, lookup) -> new LootTableProvider(
                output,
                Set.of(),
                List.of(
                        new LootTableProvider.SubProviderEntry(BlockLootGenerator::new, LootContextParamSets.BLOCK)
                ),
                lookup
        ));
    }

    private void registerBindings(RegisterKeyMappingsEvent event) {
        event.registerCategory(ORITECH_KEYS_CATEGORY);
        event.register(AUGMENT_SELECTOR);
    }

    private void registerClientExtensions(RegisterClientExtensionsEvent event) {
        event.registerItem(new IClientItemExtensions() {
            @Override
            public HumanoidModel.ArmPose getArmPose(LivingEntity entity, InteractionHand hand, ItemStack stack) {
                return hand == InteractionHand.MAIN_HAND ? HumanoidModel.ArmPose.CROSSBOW_HOLD : null;
            }
        }, ToolsContent.ENDERIC_RAILGUN);
    }

    private void onPlayerLoggingIn(ClientPlayerNetworkEvent.LoggingIn event) {
        if (!OritechClientConfig.showOracleIndexWarning.get() || ModList.get().isLoaded("oracle_index")) return;

        event.getPlayer().sendSystemMessage(Component.translatable("message.oritech.oracle_index_missing"));
        OritechClientConfig.showOracleIndexWarning.set(false);
        OritechClientConfig.CLIENT_SPEC.save();
    }

    // wires the portable tank item renderer into the 26.1 special-model item pipeline
    private void registerSpecialModelRenderers(RegisterSpecialModelRendererEvent event) {
        event.register(PortableTankItemRenderer.ID, PortableTankItemRenderer.Unbaked.MAP_CODEC);
    }

    private void registerBlockStateModels(RegisterBlockStateModels event) {
        PipeCoreModel.register(event);
    }

    private void onPreClientTick(ClientTickEvent.Pre event) {
        var client = Minecraft.getInstance();
        var player = client.player;
        if (client.player == null || client.level == null) return;

        tickClientItems(client);

        // ensure prometheum pick is animated correctly
        var stack = client.player.getMainHandItem();
        if (stack.getItem() instanceof PromethiumPickaxeItem pickaxeItem) {
            pickaxeItem.onHeldTick(stack, client.player, client.level);
        }

        // laser player use event
        if (player.getMainHandItem().getItem() instanceof EndericRailgunItem && laserActive) {
            ClientPacketDistributor.sendToServer(new EndericRailgunItem.LaserPlayerUsePacket());
        } else {
            laserActive = false;
        }

        // used for augment UI
        if (AUGMENT_SELECTOR.consumeClick() && activeScreen == null) {
            activeScreen = new AugmentSelectionScreen();
            client.setScreen(activeScreen);
        } else if (activeScreen != null && !InputConstants.isKeyDown(client.getWindow(), AUGMENT_SELECTOR.getKey().getValue())) {
            activeScreen.onClose();
        }

        for (var augment : PlayerAugments.getAllAugments(player.registryAccess()).values()) {
            if (augment.isEnabled((Player) player))
                augment.refreshClient(player);
        }
    }

    private static void tickClientItems(Minecraft client) {
        var player = client.player;
        var level = client.level;
        var inventory = player.getInventory();
        var selectedSlot = inventory.getSelectedSlot();
        var mainItems = inventory.getNonEquipmentItems();

        for (int i = 0; i < mainItems.size(); i++) {
            var slot = i == selectedSlot ? EquipmentSlot.MAINHAND : null;
            tickClientItem(mainItems.get(i), level, player, slot);
        }

        for (var slot : EquipmentSlot.VALUES) {
            if (slot == EquipmentSlot.MAINHAND) continue;
            tickClientItem(player.getItemBySlot(slot), level, player, slot);
        }
    }

    private static void tickClientItem(ItemStack stack, Level level, Player player, @Nullable EquipmentSlot slot) {
        if (stack.isEmpty()) return;

        if (stack.getItem() instanceof ClientTickableItem item) {
            item.clientInventoryTick(stack, level, player, slot);
        }
    }

    private void onPostClientTick(ClientTickEvent.Post event) {
        ClientZiplineHandler.onClientTick();
        ZiplineFxHandler.tick();
        PipeOutlineRenderer.tick();
    }

    private void registerClientPayloadHandlers(RegisterClientPayloadHandlersEvent event) {
        event.register(PipeMovementPayload.TYPE, PipeMovementRenderer::receive);
        event.register(PipeToolPreview.Outline.TYPE, PipeOutlineRenderer::receivePreview);
    }

    private void onMouseClicked(InputEvent.MouseButton.Pre event) {

        var client = Minecraft.getInstance();

        if (client.player != null && client.player.getMainHandItem().getItem() instanceof EndericRailgunItem && event.getButton() == 0 && client.screen == null) {
            var wasDown = event.getAction() == 1;
            laserActive = wasDown; // activate laser on mouse down
            event.setCanceled(wasDown);
        }
    }

    private void onBlockOutlinesRendered(ExtractBlockOutlineRenderStateEvent event) {
        MachineOutlineRenderer.onExtractBlockOutline(event);
        PipeOutlineRenderer.onExtractBlockOutline(event);
        BlockOutlineRenderer.onOutlineExtract(event);
    }
}
