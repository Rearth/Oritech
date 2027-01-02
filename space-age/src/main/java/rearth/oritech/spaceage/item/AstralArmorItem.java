package rearth.oritech.spaceage.item;

import com.geckolib.animatable.GeoItem;
import com.geckolib.animatable.client.GeoRenderProvider;
import com.geckolib.animatable.instance.AnimatableInstanceCache;
import com.geckolib.animatable.manager.AnimatableManager;
import com.geckolib.animation.AnimationController;
import com.geckolib.animation.RawAnimation;
import com.geckolib.renderer.GeoArmorRenderer;
import com.geckolib.util.GeckoLibUtil;
import net.minecraft.ChatFormatting;
import net.minecraft.core.Holder;
import net.minecraft.core.component.DataComponents;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceKey;
import net.minecraft.util.Unit;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.TooltipFlag;
import net.minecraft.world.item.component.TooltipDisplay;
import net.minecraft.world.item.enchantment.Enchantment;
import net.minecraft.world.item.enchantment.Enchantments;
import net.minecraft.world.item.equipment.ArmorMaterial;
import net.minecraft.world.item.equipment.ArmorMaterials;
import net.minecraft.world.item.equipment.ArmorType;
import net.minecraft.world.item.equipment.EquipmentAssets;
import rearth.oritech.init.TagContent;
import rearth.oritech.spaceage.OritechSpaceAge;
import rearth.oritech.spaceage.client.AstralArmorRenderer;

import java.util.EnumMap;
import java.util.function.Consumer;

public final class AstralArmorItem extends Item implements GeoItem {

    private static final ArmorMaterial ASTRAL = createMaterial();
    private static final RawAnimation IDLE = RawAnimation.begin().thenLoop("idle");
    private final AnimatableInstanceCache cache = GeckoLibUtil.createInstanceCache(this);

    public AstralArmorItem(ArmorType type, Properties properties) {

        super(properties.humanoidArmor(ASTRAL, type).fireResistant().component(DataComponents.UNBREAKABLE, Unit.INSTANCE));
    }

    private static ArmorMaterial createMaterial() {

        var netherite = ArmorMaterials.NETHERITE;
        // Double each slot independently. Minecraft caps the wearer's combined attributes.
        var defense = new EnumMap<>(netherite.defense());
        defense.replaceAll((type, value) -> value * 2);
        return new ArmorMaterial(netherite.durability(), defense, netherite.enchantmentValue(), netherite.equipSound(),
                netherite.toughness() * 2, netherite.knockbackResistance() * 2,
                TagContent.UNBREAKABLE_REPAIRS, ResourceKey.create(EquipmentAssets.ROOT_ID, OritechSpaceAge.id("astral")));
    }

    @Override
    public boolean supportsEnchantment(ItemStack stack, Holder<Enchantment> enchantment) {

        return !enchantment.is(Enchantments.UNBREAKING) && !enchantment.is(Enchantments.MENDING)
                && super.supportsEnchantment(stack, enchantment);
    }

    @Override
    public void appendHoverText(ItemStack stack, TooltipContext context, TooltipDisplay display, Consumer<Component> tooltip, TooltipFlag flag) {

        super.appendHoverText(stack, context, display, tooltip, flag);
        tooltip.accept(Component.translatable("tooltip.oritech_space_age.astral_shield").withStyle(ChatFormatting.GRAY));
    }

    @Override
    public void createGeoRenderer(Consumer<GeoRenderProvider> consumer) {

        consumer.accept(new GeoRenderProvider() {
            private AstralArmorRenderer<?> renderer;

            @Override
            public GeoArmorRenderer<?, ?> getGeoArmorRenderer(ItemStack stack, EquipmentSlot slot) {

                if (renderer == null) renderer = new AstralArmorRenderer<>();
                return renderer;
            }
        });
    }

    @Override
    public void registerControllers(AnimatableManager.ControllerRegistrar controllers) {

        controllers.add(new AnimationController<>("idle", 0, state -> state.setAndContinue(IDLE)));
    }

    @Override
    public AnimatableInstanceCache getAnimatableInstanceCache() {

        return cache;
    }
}
