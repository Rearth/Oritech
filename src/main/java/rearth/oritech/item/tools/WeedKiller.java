package rearth.oritech.item.tools;

import net.minecraft.ChatFormatting;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.tags.BlockTags;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.TooltipFlag;
import net.minecraft.world.item.component.TooltipDisplay;
import net.minecraft.world.item.context.UseOnContext;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Blocks;
import rearth.oritech.client.init.ParticleContent;

import java.util.ArrayDeque;
import java.util.HashSet;
import java.util.function.Consumer;

public class WeedKiller extends Item {
    public WeedKiller(Properties settings) {
        super(settings);
    }

    @Override
    public InteractionResult useOn(UseOnContext context) {
        if (context.getLevel().isClientSide())
            return InteractionResult.SUCCESS;

        var startPos = context.getClickedPos();

        new Thread(() -> doWeedKilling(context.getLevel(), startPos)).start();

        context.getItemInHand().consume(1, context.getPlayer());

        return InteractionResult.SUCCESS;
    }

    private void doWeedKilling(Level level, BlockPos startPos) {

        var maxRange = 20;
        var spreadRange = 3;
        var visited = new HashSet<BlockPos>();
        var open = new ArrayDeque<BlockPos>();
        open.add(startPos);

        while (!open.isEmpty()) {
            var candidate = open.pop();

            for (int x = -spreadRange; x <= spreadRange; x++) {
                for (int y = -1; y <= 1; y++) {
                    for (int z = -spreadRange; z <= spreadRange; z++) {

                        var target = new BlockPos(candidate.offset(x, y, z));

                        if (visited.contains(target)) continue;
                        var distance = target.distManhattan(startPos);

                        if (isWeedBlock(target, level) && distance < maxRange) {
                            open.add(target);
                            level.setBlockAndUpdate(target, Blocks.AIR.defaultBlockState());

                            ParticleContent.WeedKiller(level, candidate.getCenter(), target.getCenter());

                            try {
                                Thread.sleep(50);
                            } catch (InterruptedException e) {
                                throw new RuntimeException(e);
                            }

                        }

                        visited.add(target);

                    }
                }
            }

        }

    }

    @Override
    public void appendHoverText(ItemStack itemStack, TooltipContext context, TooltipDisplay display, Consumer<Component> builder, TooltipFlag tooltipFlag) {
        super.appendHoverText(itemStack, context, display, builder, tooltipFlag);
        builder.accept(Component.translatable("tooltip.oritech.weed_killer").withStyle(ChatFormatting.GRAY));
    }

    private boolean isWeedBlock(BlockPos pos, Level level) {
        var state = level.getBlockState(pos);
        if (state.isAir() || state.getFluidState().isSource()) return false;
        return state.canBeReplaced() || state.is(BlockTags.FLOWERS);
    }
}
