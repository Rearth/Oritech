package rearth.oritech.spaceage.client;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.HashMap;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class AstralArmorModelTest {

    @Test
    void trimFacesMatchTheAnimatedPlates() throws IOException {

        var armor = new HashMap<String, List<JsonObject>>();
        for (var bone : bones("astral_armor")) {
            var part = bone.getAsJsonObject();
            if (part.has("cubes")) {
                armor.put(part.get("name").getAsString(), part.getAsJsonArray("cubes").asList().stream()
                        .map(cube -> geometry(cube.getAsJsonObject())).toList());
            }
        }

        for (var bone : bones("astral_trim")) {
            var part = bone.getAsJsonObject();
            var name = part.get("name").getAsString();
            var plates = armor.get(name);
            assertNotNull(plates, name);
            for (var cube : part.getAsJsonArray("cubes")) {
                assertTrue(plates.contains(geometry(cube.getAsJsonObject())), "Trim no longer fits " + name);
            }
        }
    }

    private JsonObject geometry(JsonObject cube) {

        // Only the texture coordinates and the subset of visible faces may differ.
        var shape = cube.deepCopy();
        shape.remove("uv");
        return shape;
    }

    private JsonArray bones(String model) throws IOException {

        var path = "/assets/oritech_space_age/geckolib/models/entity/armor/" + model + ".geo.json";
        try (var reader = new InputStreamReader(getClass().getResourceAsStream(path), StandardCharsets.UTF_8)) {
            return JsonParser.parseReader(reader).getAsJsonObject().getAsJsonArray("minecraft:geometry")
                    .get(0).getAsJsonObject().getAsJsonArray("bones");
        }
    }
}
