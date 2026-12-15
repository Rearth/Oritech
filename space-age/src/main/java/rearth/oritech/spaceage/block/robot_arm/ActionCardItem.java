package rearth.oritech.spaceage.block.robot_arm;

import net.minecraft.core.GlobalPos;
import net.minecraft.network.chat.Component;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.SimpleMenuProvider;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.TooltipFlag;
import net.minecraft.world.item.component.TooltipDisplay;
import net.minecraft.world.item.context.UseOnContext;
import net.minecraft.world.level.Level;
import rearth.oritech.spaceage.entity.AlienDeityEntity;
import rearth.oritech.spaceage.init.SpaceAgeComponents;

import java.util.List;
import java.util.Optional;
import java.util.function.Consumer;

public final class ActionCardItem extends Item {

    public ActionCardItem(Properties properties) {

        super(properties);
    }

    public static InteractionResult target(Player player, InteractionHand hand, AlienDeityEntity deity) {

        var stack = player.getItemInHand(hand);
        if (!(stack.getItem() instanceof ActionCardItem)) return InteractionResult.PASS;
        if (player.level().isClientSide()) return InteractionResult.SUCCESS;

        var program = stack.getOrDefault(SpaceAgeComponents.ROBOT_PROGRAM.get(), RobotProgram.EMPTY);
        if (!program.actions().isEmpty()) {
            player.sendSystemMessage(Component.translatable("message.oritech_space_age.empty_card"));
            return InteractionResult.FAIL;
        }

        stack.set(SpaceAgeComponents.ROBOT_PROGRAM.get(), program.restrain(deity.getUUID()));
        player.sendSystemMessage(Component.translatable("tooltip.oritech_space_age.restrain", deity.getUUID().toString()));
        return InteractionResult.SUCCESS;
    }

    public static void bind(Player player, ItemStack stack, RobotArmBlockEntity arm) {

        var previous = stack.getOrDefault(SpaceAgeComponents.ROBOT_PROGRAM.get(), RobotProgram.EMPTY);

        // Containment cards stay reusable across several powered controllers.
        if (previous.isRestraint()) {
            if (arm.assignRestraint(previous))
                player.sendSystemMessage(Component.translatable("message.oritech_space_age.robot_containment",
                        arm.getBlockPos().toShortString(), previous.actions().getFirst().deity().orElseThrow().toString()));
            else player.sendSystemMessage(Component.translatable("screen.oritech_space_age.robot." + arm.status));
            return;
        }

        var binding = GlobalPos.of(player.level().dimension(), arm.getBlockPos());
        stack.set(SpaceAgeComponents.ROBOT_PROGRAM.get(), new RobotProgram(Optional.of(binding),
                previous.binding().filter(binding::equals).isPresent() ? previous.actions() : List.of()));
        player.sendSystemMessage(Component.translatable("message.oritech_space_age.robot_bound", arm.getBlockPos().toShortString()));
    }

    @Override
    public InteractionResult useOn(UseOnContext context) {

        return use(context.getLevel(), context.getPlayer(), context.getHand());
    }

    @Override
    public InteractionResult use(Level level, Player player, InteractionHand hand) {

        // The offhand is the recording slot. A fallback use must not open a menu
        // and cause the recorder to discard the main-hand interaction.
        if (hand == InteractionHand.OFF_HAND) return InteractionResult.PASS;
        if (!level.isClientSide()) {
            player.openMenu(new SimpleMenuProvider((id, inventory, ignored) -> new ActionCardMenu(id, inventory, hand),
                    getName(player.getItemInHand(hand))), buffer -> buffer.writeEnum(hand));
        }
        return InteractionResult.SUCCESS;
    }

    @Override
    public void appendHoverText(ItemStack stack, TooltipContext context, TooltipDisplay display, Consumer<Component> tooltip, TooltipFlag flag) {

        var program = stack.getOrDefault(SpaceAgeComponents.ROBOT_PROGRAM.get(), RobotProgram.EMPTY);
        tooltip.accept(Component.translatable("tooltip.oritech_space_age.action_card"));
        tooltip.accept(Component.translatable("tooltip.oritech_space_age.action_card.offhand"));
        tooltip.accept(Component.translatable("tooltip.oritech_space_age.target_deity"));
        for (var action : program.actions())
            action.deity().ifPresent(id -> tooltip.accept(Component.translatable("tooltip.oritech_space_age.restrain", id.toString())));
        program.binding().ifPresent(binding -> tooltip.accept(Component.literal(binding.pos().toShortString())));
        tooltip.accept(Component.translatable("screen.oritech_space_age.robot.actions", program.actions().size()));
    }
}
