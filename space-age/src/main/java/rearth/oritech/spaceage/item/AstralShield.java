package rearth.oritech.spaceage.item;

import net.minecraft.core.registries.Registries;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.tags.TagKey;
import net.minecraft.world.damagesource.DamageType;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.projectile.ProjectileDeflection;
import net.minecraft.world.phys.EntityHitResult;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.event.entity.ProjectileImpactEvent;
import net.neoforged.neoforge.event.entity.living.LivingEquipmentChangeEvent;
import net.neoforged.neoforge.event.entity.living.LivingIncomingDamageEvent;
import rearth.oritech.spaceage.OritechSpaceAge;
import rearth.oritech.spaceage.network.AstralShieldNetworking;

/**
 * A full set of astral armor deflects projectiles and blocks other ranged attacks. It needs no energy.
 */
public final class AstralShield {

    // Ranged damage without a projectile entity, such as beams, spells and sonic booms.
    public static final TagKey<DamageType> BLOCKED = TagKey.create(Registries.DAMAGE_TYPE, OritechSpaceAge.id("blocked_by_astral_shield"));

    private static final EquipmentSlot[] SLOTS = {EquipmentSlot.HEAD, EquipmentSlot.CHEST, EquipmentSlot.LEGS, EquipmentSlot.FEET};

    private AstralShield() {
    }

    public static boolean protects(LivingEntity wearer) {

        for (var slot : SLOTS) {
            if (!(wearer.getItemBySlot(slot).getItem() instanceof AstralArmorItem)) return false;
        }
        return true;
    }

    public static void onEquip(LivingEquipmentChangeEvent event) {

        // Only completing the set raises the shield, not swapping one astral piece for another.
        if (!(event.getTo().getItem() instanceof AstralArmorItem) || event.getFrom().getItem() instanceof AstralArmorItem) return;

        var wearer = event.getEntity();
        if (!protects(wearer)) return;
        AstralShieldNetworking.show(wearer, Vec3.ZERO);
        wearer.level().playSound(null, wearer, SoundEvents.BEACON_ACTIVATE, SoundSource.PLAYERS, .4f, 1.7f);
    }

    public static void onImpact(ProjectileImpactEvent event) {

        var projectile = event.getProjectile();
        if (!(event.getRayTraceResult() instanceof EntityHitResult hit) || !(hit.getEntity() instanceof LivingEntity wearer)) return;
        if (projectile.getOwner() == wearer || !protects(wearer)) return;

        // A projectile already flying away is still inside the bubble for a tick or two.
        event.setCanceled(true);
        var offset = projectile.position().subtract(wearer.getBoundingBox().getCenter());
        var movement = projectile.getDeltaMovement();
        if (movement.dot(offset) > 0) return;

        projectile.deflect(ProjectileDeflection.REVERSE, wearer, null, false);
        flash(wearer, movement.reverse());
    }

    public static void onDamage(LivingIncomingDamageEvent event) {

        var source = event.getSource();
        var wearer = event.getEntity();
        if (!source.is(BLOCKED) || !protects(wearer)) return;

        event.setCanceled(true);
        var origin = source.getSourcePosition();
        flash(wearer, origin == null ? new Vec3(0, 1, 0) : origin.subtract(wearer.getBoundingBox().getCenter()));
    }

    private static void flash(LivingEntity wearer, Vec3 direction) {

        if (wearer.level().isClientSide()) return;
        AstralShieldNetworking.show(wearer, direction.normalize());
        wearer.level().playSound(null, wearer, SoundEvents.AMETHYST_BLOCK_HIT, SoundSource.PLAYERS, 1, .7f);
    }
}
