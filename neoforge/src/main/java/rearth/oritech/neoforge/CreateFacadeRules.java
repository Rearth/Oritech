package rearth.oritech.neoforge;

import com.simibubi.create.content.decoration.copycat.CopycatBlock;
import com.simibubi.create.content.equipment.wrench.WrenchItem;
import com.simibubi.create.content.redstone.RoseQuartzLampBlock;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.state.BlockState;
import org.jetbrains.annotations.Nullable;
import rearth.oritech.block.blocks.pipes.PipeFacade;

// Only load this class when Create is present.
final class CreateFacadeRules extends PipeFacade.Rules {
    private static final ResourceLocation COPYCAT_STEP = ResourceLocation.fromNamespaceAndPath("create", "copycat_step");
    private static final ResourceLocation COPYCAT_BASE = ResourceLocation.fromNamespaceAndPath("create", "copycat_base");

    @Override
    public boolean canRemove(Player player, InteractionHand hand, ItemStack stack) {
        return stack.getItem() instanceof WrenchItem;
    }

    @Override
    public boolean canRender(BlockState material) {
        return super.canRender(material) && !(material.getBlock() instanceof CopycatBlock)
          && !BuiltInRegistries.BLOCK.getKey(material.getBlock()).equals(COPYCAT_BASE);
    }

    @Override
    public @Nullable BlockState getMaterial(BlockItem item, ItemStack stack, Level level, BlockPos pos, Direction face) {
        return BuiltInRegistries.BLOCK.get(COPYCAT_STEP) instanceof CopycatBlock copycat
                ? copycat.getAcceptedBlockState(level, pos, stack, face) : null;
    }

    @Override
    public BlockState cycle(BlockState material) {
        var next = super.cycle(material);
        if (next != material) return next;
        return material.hasProperty(RoseQuartzLampBlock.POWERING) ? material.cycle(RoseQuartzLampBlock.POWERING) : material;
    }
}
