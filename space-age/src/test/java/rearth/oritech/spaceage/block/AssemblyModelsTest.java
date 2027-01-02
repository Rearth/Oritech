package rearth.oritech.spaceage.block;

import com.geckolib.loading.loader.GeckoLibGsonLoader;
import com.geckolib.loading.math.MathParser;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.block.RenderShape;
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
    void animatedBlockResourcesBake() throws IOException {

        var loader = new GeckoLibGsonLoader();
        for (var name : List.of("stellar_core", "industrial_vacuum_processor", "deity_siphon")) {
            var model = "geckolib/models/" + name + ".geo.json";
            var animation = "geckolib/animations/" + name + ".animation.json";
            assertTrue(loader.bakeGeckoLibModelFile(OritechSpaceAge.id(model), resource(model)).topLevelBones().length > 0);
            var clips = loader.bakeGeckoLibAnimationsFile(OritechSpaceAge.id(animation), resource(animation), MathParser.create());
            assertNotNull(clips.getAnimation("idle"));
        }
    }

    private JsonObject resource(String path) throws IOException {

        try (var reader = new InputStreamReader(getClass().getResourceAsStream("/assets/oritech_space_age/" + path), StandardCharsets.UTF_8)) {
            return JsonParser.parseReader(reader).getAsJsonObject();
        }
    }
}
