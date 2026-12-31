package rearth.oritech.spaceage.entity;

import net.minecraft.core.BlockPos;
import net.minecraft.core.particles.DustParticleOptions;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.block.AmethystClusterBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.gamerules.GameRules;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.event.EventHooks;
import rearth.oritech.block.blocks.interaction.CornCropBlock;
import rearth.oritech.spaceage.init.SpaceAgeBlocks;
import rearth.oritech.spaceage.init.SpaceAgeRecipes;
import rearth.oritech.spaceage.init.SpaceAgeSounds;
import rearth.oritech.spaceage.recipe.AlienTransformationRecipe.Input;
import rearth.oritech.spaceage.recipe.AlienTransformationRecipe;

final class AlienDeityTerrain {

    private final AlienDeityEntity mob;
    private int steps;
    private int nextSearch = 100;
    private BlockPos target;
    private AlienTransformationRecipe recipe;
    private int progress;

    AlienDeityTerrain(AlienDeityEntity mob) {

        this.mob = mob;
        resetGemTimer();
    }

    private void sparkle(ServerLevel world, Vec3 point) {

        world.sendParticles(new DustParticleOptions(0x71FFF4, 1.1f), point.x, point.y, point.z, 22, .3, .3, .3, .03);
        world.sendParticles(ParticleTypes.END_ROD, point.x, point.y, point.z, 12, .2, .2, .2, .045);
        world.playSound(null, point.x, point.y, point.z, SpaceAgeSounds.DEITY_TRANSFORM, mob.getSoundSource(), 1, 1);
    }

    private void resetGemTimer() {

        steps = mob.getRandom().nextIntBetweenInclusive(300, 600);
    }

    boolean canChange(ServerLevel world) {

        return world.getGameRules().get(GameRules.MOB_GRIEFING) && EventHooks.canEntityGrief(world, mob);
    }

    void walk(ServerLevel world) {

        if (!mob.onGround() || mob.getDeltaMovement().horizontalDistanceSqr() < .0001 || --steps > 0) return;
        var random = mob.getRandom();
        resetGemTimer();
        if (!canChange(world)) return;
        for (var i = 0; i < 12; i++) {
            var end = mob.position().add(random.nextIntBetweenInclusive(-11, 11),
                    i < 8 ? -4 : random.nextIntBetweenInclusive(3, 21), random.nextIntBetweenInclusive(-11, 11));
            var hit = mob.probe(mob.eye(), end);
            if (hit != null && grow(world, hit)) return;
        }
    }

    boolean grow(ServerLevel world, BlockHitResult hit) {

        var face = hit.getDirection();
        var support = hit.getBlockPos();
        var pos = support.relative(face);
        var state = world.getBlockState(support);
        if (!pos.closerToCenterThan(mob.position(), 12) || !world.isEmptyBlock(pos)
                || !state.isFaceSturdy(world, support, face)) return false;
        var gems = SpaceAgeBlocks.STELLAR_GEMS.get();
        var nearby = 0;
        for (var check : BlockPos.betweenClosed(pos.offset(-5, -5, -5), pos.offset(5, 5, 5))) {
            if (world.hasChunkAt(check) && world.getBlockState(check).is(gems) && ++nearby >= 4) return false;
        }
        if (!world.setBlockAndUpdate(pos, gems.defaultBlockState().setValue(AmethystClusterBlock.FACING, face)))
            return false;
        sparkle(world, pos.getCenter());
        return true;
    }

    boolean findTarget(ServerLevel world) {

        if (mob.tickCount < nextSearch) return false;
        nextSearch = mob.tickCount + 100;
        if (!canChange(world)) return false;
        var recipes = world.recipeAccess().recipeMap().byType(SpaceAgeRecipes.ALIEN_TRANSFORMATION.get());
        if (recipes.isEmpty()) return false;
        var probes = 0;
        for (var pos : BlockPos.withinManhattan(mob.blockPosition(), 10, 6, 10)) {
            if (!world.hasChunkAt(pos) || !pos.closerToCenterThan(mob.position(), 11)) continue;
            var state = world.getBlockState(pos);
            if (state.isAir() || state.hasBlockEntity() || state.getDestroySpeed(world, pos) < 0) continue;
            var input = new Input(state, mob.friendliness());
            for (var holder : recipes) {
                if (!holder.value().matches(input, world)) continue;
                if (++probes > 64) return false;
                if (!visible(world, pos, state, holder.value())) break;
                target = pos.immutable();
                recipe = holder.value();
                progress = 0;
                return true;
            }
        }
        return false;
    }

    private boolean visible(ServerLevel world, BlockPos pos, BlockState state, AlienTransformationRecipe transformation) {

        var hit = mob.probe(mob.eye(), pos.getCenter());
        // Corn has no collision shape, so an unobstructed ray ends inside the stalk without a hit.
        if (transformation.result() instanceof CornCropBlock corn)
            return hit == null && corn.canTransform(world, pos, state);
        return hit != null && hit.getBlockPos().equals(pos);
    }

    boolean investigate(ServerLevel world, boolean held, int age) {

        if (!world.hasChunkAt(target) || !target.closerToCenterThan(mob.position(), 12)) return false;
        var state = world.getBlockState(target);
        if (state.hasBlockEntity() || !recipe.matches(new Input(state, mob.friendliness()), world)
                || !visible(world, target, state, recipe)) return false;
        var point = target.getCenter();
        mob.behavior.gaze = point;
        var facing = mob.face(point, 3);
        if (!held && mob.position().subtract(point).horizontalDistance() > 8) {
            if (age >= 200) return false;
            if (mob.tickCount % 10 == 0) mob.getNavigation().moveTo(point.x, point.y + 1, point.z, 1.4);
            if (mob.getNavigation().isDone()) mob.getMoveControl().setWantedPosition(point.x, mob.getY(), point.z, 1.4);
            return true;
        }
        mob.getNavigation().stop();
        if (!facing) return true;
        if (++progress % 4 == 0) {
            var dust = new DustParticleOptions(0xBE83FF, .9f);
            world.sendParticles(dust, point.x, point.y + .5, point.z, 5, .4, .35, .4, .01);
        }
        if (progress < recipe.duration()) return true;
        nextSearch = mob.tickCount + 200;
        if (canChange(world) && state.canEntityDestroy(world, target, mob)
                && mob.getRandom().nextFloat() < recipe.chance()
                && transform(world, state)) sparkle(world, point);
        return false;
    }

    private boolean transform(ServerLevel world, BlockState state) {

        if (!(recipe.result() instanceof CornCropBlock corn))
            return world.setBlockAndUpdate(target, recipe.result().defaultBlockState());
        var ripe = corn.getStateForAge(corn.getMaxAge()).setValue(CornCropBlock.ROTATION, state.getValue(CornCropBlock.ROTATION));
        corn.placeStalk(world, target, ripe);
        return true;
    }
}
