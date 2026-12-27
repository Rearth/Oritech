package rearth.oritech.spaceage.block;

import com.geckolib.loading.loader.GeckoLibGsonLoader;
import com.geckolib.loading.math.MathParser;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import net.minecraft.client.resources.model.cuboid.CuboidModel;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.block.RenderShape;
import net.minecraft.world.phys.AABB;
import rearth.oritech.spaceage.block.basic.ThrusterBlockEntity;
import org.junit.jupiter.api.Test;
import rearth.oritech.spaceage.OritechSpaceAge;
import rearth.oritech.spaceage.init.SpaceAgeBlocks;

import java.io.IOException;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class AssemblyModelsTest {

    @Test
    void onlyTheOriginRendersTheOversizedThruster() {

        for (var block : List.of(SpaceAgeBlocks.ELITE_BOOSTER_ROCKET.get(), SpaceAgeBlocks.EXOTIC_BOOSTER_ROCKET.get(),
                SpaceAgeBlocks.ION_BOOSTER_ROCKET.get())) {
            var provider = (ThrusterBlockEntity.Provider) block;
            var origin = block.defaultBlockState();
            var entity = (ThrusterBlockEntity) provider.newBlockEntity(BlockPos.ZERO, origin);
            assertNotNull(entity);
            assertEquals(RenderShape.INVISIBLE, origin.getRenderShape());
            for (var part : block.getStateDefinition().getPossibleStates())
                if (part != origin) assertNull(provider.newBlockEntity(BlockPos.ZERO, part));
        }
        assertEquals(RenderShape.MODEL, SpaceAgeBlocks.BASIC_BOOSTER_ROCKET.get().defaultBlockState().getRenderShape());
    }

    @Test
    void previewsUseThePlacementAnchor() {

        assertTrue(SpaceAgeBlocks.BASIC_BOOSTER_ROCKET.get().placementPreview().isEmpty());
        assertEquals(new AABB(0, 0, 0, 1, 2, 1), SpaceAgeBlocks.ION_BOOSTER_ROCKET.get().placementPreview().bounds());
        assertEquals(new AABB(0, 0, 0, 2, 2, 2), SpaceAgeBlocks.ELITE_BOOSTER_ROCKET.get().placementPreview().bounds());
        assertEquals(new AABB(0, 0, 0, 2, 2, 2), SpaceAgeBlocks.EXOTIC_BOOSTER_ROCKET.get().placementPreview().bounds());
        assertEquals(new AABB(-1, 0, -1, 2, 4, 2), SpaceAgeBlocks.INDUSTRIAL_VACUUM_PROCESSOR.get().placementPreview().bounds());
    }

    @Test
    void stellarCoreResourcesBake() throws IOException {

        var loader = new GeckoLibGsonLoader();
        var model = "geckolib/models/stellar_core.geo.json";
        var animation = "geckolib/animations/stellar_core.animation.json";
        assertEquals(2, loader.bakeGeckoLibModelFile(OritechSpaceAge.id(model), resource(model)).topLevelBones().length);
        var clips = loader.bakeGeckoLibAnimationsFile(OritechSpaceAge.id(animation), resource(animation), MathParser.create());
        assertNotNull(clips.getAnimation("idle"));
        assertEquals(1, resource(animation).getAsJsonObject("animations").size());
    }

    @Test
    void staticProcessorResourcesBake() throws IOException {

        var loader = new GeckoLibGsonLoader();
        var model = "geckolib/models/industrial_vacuum_processor.geo.json";
        var animation = "geckolib/animations/industrial_vacuum_processor.animation.json";
        assertTrue(loader.bakeGeckoLibModelFile(OritechSpaceAge.id(model), resource(model)).topLevelBones().length > 0);
        var baked = loader.bakeGeckoLibAnimationsFile(OritechSpaceAge.id(animation), resource(animation), MathParser.create());
        assertNotNull(baked.getAnimation("idle"));
    }

    @Test
    void oversizedThrustersDisableSingleBlockAmbientOcclusion() throws IOException {

        for (var tier : List.of("elite", "exotic", "ion")) {
            var json = resource("models/block/" + tier + "_booster_rocket.json");
            var model = CuboidModel.GSON.fromJson(json, CuboidModel.class);
            assertEquals(Boolean.FALSE, model.ambientOcclusion());
        }
    }

    private JsonObject resource(String path) throws IOException {

        try (var reader = new InputStreamReader(getClass().getResourceAsStream("/assets/oritech_space_age/" + path), StandardCharsets.UTF_8)) {
            return JsonParser.parseReader(reader).getAsJsonObject();
        }
    }
}
