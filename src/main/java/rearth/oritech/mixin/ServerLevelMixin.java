package rearth.oritech.mixin;

import net.minecraft.core.BlockPos;
import net.minecraft.core.SectionPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.chunk.LevelChunk;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import rearth.oritech.block.blocks.interaction.IndustrialDripstoneBlock;

@Mixin(ServerLevel.class)
public abstract class ServerLevelMixin {

    @Inject(method = "tickChunk", at = @At("TAIL"))
    private void oritech$tickIndustrialDripstone(LevelChunk chunk, int tickSpeed, CallbackInfo ci) {
        if (tickSpeed <= 0) return;

        var level = (ServerLevel) (Object) this;
        var sections = chunk.getSections();
        var chunkPos = chunk.getPos();
        var random = level.getRandom();

        // Give the industrial variant extra position draws in the same chunks as vanilla random ticks.
        // Sampling positions each game tick spreads the drips out and respects randomTickSpeed.
        for (int index = 0; index < sections.length; index++) {
            var section = sections[index];
            if (!section.isRandomlyTicking() || !section.maybeHas(state -> state.getBlock() instanceof IndustrialDripstoneBlock)) continue;

            var minY = SectionPos.sectionToBlockCoord(chunk.getSectionYFromSectionIndex(index));
            for (long draw = 0; draw < (long) tickSpeed * (IndustrialDripstoneBlock.SPEED_MULTIPLIER - 1); draw++) {
                var sample = random.nextInt(4096);
                var x = sample & 15;
                var y = (sample >> 4) & 15;
                var z = sample >> 8;
                var state = section.getBlockState(x, y, z);
                if (state.getBlock() instanceof IndustrialDripstoneBlock) {
                    var pos = new BlockPos(chunkPos.getMinBlockX() + x, minY + y, chunkPos.getMinBlockZ() + z);
                    state.randomTick(level, pos, random);
                }
            }
        }
    }
}
