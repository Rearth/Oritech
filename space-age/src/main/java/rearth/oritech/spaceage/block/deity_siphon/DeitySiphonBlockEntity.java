package rearth.oritech.spaceage.block.deity_siphon;

import com.geckolib.animation.RawAnimation;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.Vec3i;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.inventory.MenuType;
import net.minecraft.world.item.crafting.RecipeType;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.gameevent.GameEvent;
import net.minecraft.world.level.storage.ValueInput;
import net.minecraft.world.level.storage.ValueOutput;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.fluids.FluidType;
import net.neoforged.neoforge.transfer.ResourceHandler;
import net.neoforged.neoforge.transfer.fluid.FluidResource;
import net.neoforged.neoforge.transfer.transaction.Transaction;
import org.jetbrains.annotations.Nullable;
import rearth.oritech.api.networking.NetworkedBlockEntity;
import rearth.oritech.api.networking.SyncField;
import rearth.oritech.api.networking.SyncType;
import rearth.oritech.api.transfer.fluid.FluidProvider;
import rearth.oritech.api.transfer.fluid.SimpleFluidStorage;
import rearth.oritech.block.base.entity.MultiblockMachineEntity;
import rearth.oritech.init.FluidContent;
import rearth.oritech.init.recipes.OritechRecipe;
import rearth.oritech.spaceage.entity.AlienDeityEntity;
import rearth.oritech.spaceage.entity.AlienDeityRestraint;
import rearth.oritech.spaceage.init.SpaceAgeBlockEntities;
import rearth.oritech.spaceage.init.SpaceAgeMenus;
import rearth.oritech.spaceage.simulation.SpaceBalance;
import rearth.oritech.util.ContainerSlotAssignment;

import java.util.List;

/**
 * Drains the nearest deity or burns stored strange matter to release souls.
 */
public final class DeitySiphonBlockEntity extends MultiblockMachineEntity implements FluidProvider {

    // The tips sweep almost nine pixels from the axle. Leave clearance at diagonal headings.
    public static final float TRACKING_SCALE = .89f;
    private static final RawAnimation IDLE_SOULS = RawAnimation.begin().thenPlayAndHold("idle_souls");
    private static final RawAnimation WORKING_SOULS = RawAnimation.begin().thenPlay("working_souls");

    @SyncField(SyncType.GUI_TICK)
    public final SimpleFluidStorage tank = new SimpleFluidStorage(SpaceBalance.SIPHON_TANK_BUCKETS * FluidType.BUCKET_VOLUME, this::setChanged) {
        @Override
        public boolean isValid(int slot, FluidResource resource) {

            return resource.is(FluidContent.STILL_STRANGE_MATTER.get());
        }
    };
    @SyncField({SyncType.SPARSE_TICK, SyncType.INITIAL, SyncType.GUI_OPEN})
    public boolean releasingSouls;

    // The renderer follows the same deity as the server, even while the tank is full.
    @SyncField({SyncType.SPARSE_TICK, SyncType.INITIAL, SyncType.GUI_OPEN})
    public int deityId = -1;
    @SyncField(SyncType.GUI_TICK)
    public float tension;
    @SyncField(SyncType.GUI_TICK)
    public int arms;
    @SyncField(SyncType.GUI_TICK)
    public int requiredArms;

    // Fractions of a mB and of a soul carried over to the next tick.
    private float drained;
    private float soulProgress;

    public DeitySiphonBlockEntity(BlockPos pos, BlockState state) {

        super(SpaceAgeBlockEntities.DEITY_SIPHON.get(), pos, state, SpaceBalance.SIPHON_RF);
    }

    @Override
    public void serverTick(ServerLevel world, BlockPos pos, BlockState state, NetworkedBlockEntity blockEntity) {

        addBurstTicks();
        var assembled = isAssembled(state);
        var target = assembled && !releasingSouls ? nearestDeity(world) : null;
        updateTarget(target);
        if (!assembled || disabledViaRedstone) return;

        if (releasingSouls) releaseSouls(world);
        else if (target != null) drainDeity(world, target);
    }

    private @Nullable AlienDeityEntity nearestDeity(ServerLevel world) {

        var origin = center();
        var range = AlienDeityRestraint.RANGE;
        var area = new AABB(worldPosition).inflate(range);
        AlienDeityEntity nearest = null;
        double closest = range * range;
        for (var deity : world.getEntitiesOfClass(AlienDeityEntity.class, area)) {
            var distance = deity.distanceToSqr(origin);
            if (!deity.isAlive() || distance > closest) continue;
            nearest = deity;
            closest = distance;
        }
        return nearest;
    }

    private void updateTarget(@Nullable AlienDeityEntity target) {

        tension = target == null ? 0 : target.tension();
        arms = target == null ? 0 : target.restraint.count();
        requiredArms = target == null ? 0 : target.restraint.requiredArms();

        var id = target == null ? -1 : target.getId();
        if (id == deityId) return;
        deityId = id;
        sendUpdate(SyncType.SPARSE_TICK);
    }

    private void drainDeity(ServerLevel world, AlienDeityEntity target) {

        var amount = drained + SpaceBalance.SIPHON_MATTER_PER_TICK * workRate();
        var whole = (int) amount;
        try (var transaction = Transaction.openRoot()) {
            if (tank.insert(FluidResource.of(FluidContent.STILL_STRANGE_MATTER.get()), whole, transaction) != whole) return;
            if (!consumeEnergy(transaction)) return;
            transaction.commit();
        }
        drained = amount - whole;

        // Only a committed drain adds chain tension or provokes an unrestrained deity.
        target.restraint.drain(worldPosition, workRate());
        markWorking(world);
        if (world.getGameTime() % 4 == 0) matterParticles(world, target);
    }

    private void releaseSouls(ServerLevel world) {

        if (tank.getAmount() < SpaceBalance.SIPHON_MATTER_PER_SOUL) return;

        var progress = soulProgress + workRate() / SpaceBalance.SIPHON_SOUL_TICKS;
        var souls = Math.min((int) progress, tank.getAmount() / SpaceBalance.SIPHON_MATTER_PER_SOUL);
        try (var transaction = Transaction.openRoot()) {
            if (!consumeEnergy(transaction)) return;
            tank.extract(tank.getResource(0), souls * SpaceBalance.SIPHON_MATTER_PER_SOUL, transaction);
            transaction.commit();
        }
        soulProgress = progress - souls;

        markWorking(world);
        for (int i = 0; i < souls; i++) releaseSoul(world);
    }

    private void releaseSoul(ServerLevel world) {

        // Soul collectors ignore repeated deaths at the same position, so each soul leaves from its own spot.
        var origin = center().add(0, 1.2, 0).offsetRandom(world.getRandom(), 1);
        world.gameEvent(GameEvent.ENTITY_DIE, origin, GameEvent.Context.of(getBlockState()));
        world.sendParticles(ParticleTypes.SCULK_SOUL, origin.x, origin.y, origin.z, 2, .2, .2, .2, .04);
    }

    public Vec3 headPivot() {

        // The axle sits 8.5 pixels above the yoke's foot on the 15-pixel deck.
        return worldPosition.getBottomCenter().add(0, (15 + 8.5 * TRACKING_SCALE) / 16, 0);
    }

    private void matterParticles(ServerLevel world, AlienDeityEntity target) {

        var from = target.eye(1);
        var pull = headPivot().subtract(from);
        var point = from.add(pull.scale(world.getRandom().nextDouble()));
        world.sendParticles(ParticleTypes.REVERSE_PORTAL, point.x, point.y, point.z, 0, pull.x, pull.y, pull.z, .05);
    }

    private boolean consumeEnergy(Transaction transaction) {

        var cost = (int) calculateEnergyUsage();
        return energyStorage.internalExtract(cost, transaction) == cost;
    }

    private void markWorking(ServerLevel world) {

        consumeBurstTicks();
        lastWorkedAt = world.getGameTime();
        setChanged();
    }

    /**
     * Speed relative to an unmodified siphon. Extra chambers each add another full siphon.
     */
    public float workRate() {

        return (1 + getBaseAddonData().extraChambers()) / getSpeedMultiplier();
    }

    public void toggleMode() {

        releasingSouls = !releasingSouls;
        deityId = -1;
        setChanged();
        sendUpdate(SyncType.SPARSE_TICK);
    }

    private Vec3 center() {

        return worldPosition.getCenter().add(0, .5, 0);
    }

    @Override
    protected void saveAdditional(ValueOutput output) {

        super.saveAdditional(output);
        tank.serialize(output);
        output.putBoolean("releasing_souls", releasingSouls);
    }

    @Override
    protected void loadAdditional(ValueInput input) {

        super.loadAdditional(input);
        tank.deserialize(input);
        releasingSouls = input.getBooleanOr("releasing_souls", false);
    }

    @Override
    protected RawAnimation getIdleAnimation() {

        return releasingSouls ? IDLE_SOULS : IDLE;
    }

    @Override
    protected RawAnimation getWorkingAnimation() {

        return releasingSouls ? WORKING_SOULS : WORKING;
    }

    @Override
    protected float getAnimationSpeed() {

        return Math.clamp(workRate(), .5f, 2);
    }

    @Override
    public ResourceHandler<FluidResource> getFluidLookup(@Nullable Direction direction) {

        return tank;
    }

    @Override
    public long getDefaultCapacity() {

        return 200_000;
    }

    @Override
    public long getDefaultInsertRate() {

        return 16_384;
    }

    @Override
    protected RecipeType<OritechRecipe> getOwnRecipeType() {

        return null;
    }

    @Override
    public ContainerSlotAssignment getSlotAssignments() {

        return new ContainerSlotAssignment(0, 0, 0, 0);
    }

    @Override
    public List<GuiSlot> getGuiSlots() {

        return List.of();
    }

    @Override
    public int getInventorySize() {

        return 0;
    }

    @Override
    public boolean showProgress() {

        return false;
    }

    @Override
    public boolean inputOptionsEnabled() {

        return false;
    }

    @Override
    public MenuType<?> getScreenHandlerType() {

        return SpaceAgeMenus.DEITY_SIPHON.get();
    }

    @Override
    public List<Vec3i> getCorePositions() {

        return List.of(new Vec3i(0, 1, 0));
    }

    @Override
    public List<Vec3i> getAddonSlots() {

        return List.of(new Vec3i(0, 0, -1), new Vec3i(0, 0, 1));
    }
}
