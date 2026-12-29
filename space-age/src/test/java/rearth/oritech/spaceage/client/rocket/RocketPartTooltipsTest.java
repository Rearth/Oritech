package rearth.oritech.spaceage.client.rocket;

import net.minecraft.ChatFormatting;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.TextColor;
import net.minecraft.network.chat.contents.TranslatableContents;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.level.block.Block;
import org.junit.jupiter.api.Test;
import rearth.oritech.init.ItemContent;
import rearth.oritech.spaceage.init.SpaceAgeBlocks;
import rearth.oritech.spaceage.init.SpaceAgeCreativeTabs;

import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class RocketPartTooltipsTest {

    @Test
    void rocketPartsShowOnlyTheHintUntilExpanded() {

        var hint = Component.translatable("tooltip.oritech.item_extra_info").withStyle(ChatFormatting.GRAY, ChatFormatting.ITALIC);
        for (var entry : SpaceAgeBlocks.BLOCKS.getEntries()) {
            var block = entry.get();
            if (!SpaceAgeCreativeTabs.isRocketPart(block)) continue;
            var lines = new ArrayList<Component>();
            RocketPartTooltips.append(block, lines, false);
            assertEquals(List.of(hint), lines);
            lines.clear();
            RocketPartTooltips.append(block, lines, true);
            assertTrue(lines.size() >= 3, block::toString);
            for (var line : lines) {
                assertEquals(TextColor.fromLegacyFormat(ChatFormatting.GRAY), line.getStyle().getColor());
                for (var arg : ((TranslatableContents) line.getContents()).getArgs())
                    assertEquals(TextColor.fromLegacyFormat(ChatFormatting.GOLD), ((Component) arg).getStyle().getColor());
            }
        }
    }

    @Test
    void engineRatingsIncludeTheWholeFootprintAndFullPowerConsumption() {

        var ion = ((BlockItem) ItemContent.ION_THRUSTER.get()).getBlock();
        assertEquals(SpaceAgeBlocks.ION_BOOSTER_ROCKET.get(), ion);
        assertEquals("1×2×1", value(ion, "size").getString());
        assertEquals("20 RF/t", value(ion, "burn").getString());
        assertEquals("500,000 N", value(ion, "vacuum_thrust").getString());
        assertEquals("50,000 N", value(ion, "air_thrust").getString());
        assertEquals("1×1×1", value(SpaceAgeBlocks.BASIC_BOOSTER_ROCKET.get(), "size").getString());
        assertEquals("2×2×2", value(SpaceAgeBlocks.ELITE_BOOSTER_ROCKET.get(), "size").getString());
        assertEquals("40", ((TranslatableContents) value(SpaceAgeBlocks.BASIC_BOOSTER_ROCKET.get(), "burn").getContents()).getArgs()[0]);
        assertEquals("120", ((TranslatableContents) value(SpaceAgeBlocks.ELITE_BOOSTER_ROCKET.get(), "burn").getContents()).getArgs()[0]);
        assertEquals("1 mB/s", value(SpaceAgeBlocks.EXOTIC_BOOSTER_ROCKET.get(), "burn").getString());
    }

    private static Component value(Block block, String key) {

        var lines = new ArrayList<Component>();
        RocketPartTooltips.append(block, lines, true);
        for (var line : lines) {
            var content = (TranslatableContents) line.getContents();
            if (content.getKey().equals("tooltip.oritech_space_age.part." + key))
                return (Component) content.getArgs()[0];
        }
        throw new AssertionError(key);
    }
}
