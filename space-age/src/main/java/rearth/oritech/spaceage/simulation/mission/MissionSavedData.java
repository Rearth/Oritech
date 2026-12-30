package rearth.oritech.spaceage.simulation.mission;

import com.mojang.serialization.Codec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import net.minecraft.server.MinecraftServer;
import net.minecraft.world.level.saveddata.SavedData;
import net.minecraft.world.level.saveddata.SavedDataType;
import rearth.oritech.spaceage.OritechSpaceAge;
import rearth.oritech.spaceage.simulation.power.SpacePowerService;
import rearth.oritech.spaceage.simulation.service.RocketProcessingService;
import rearth.oritech.spaceage.simulation.survey.SpaceCommunications;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

public final class MissionSavedData extends SavedData {

    public static final Codec<MissionSavedData> CODEC = RecordCodecBuilder.create(i -> i.group(
            MissionState.CODEC.listOf().fieldOf("craft").forGetter(d -> List.copyOf(d.craft.values())),
            Codec.LONG.fieldOf("extra_ticks").forGetter(d -> d.extraTicks),
            DockingLink.CODEC.listOf().fieldOf("docking_links").forGetter(d -> d.dockingLinks)
    ).apply(i, MissionSavedData::new));
    private static final SavedDataType<MissionSavedData> TYPE = new SavedDataType<>(OritechSpaceAge.id("missions"), MissionSavedData::new, CODEC, null);
    public final List<DockingLink> dockingLinks = new ArrayList<>();
    public final Map<UUID, MissionState> craft = new LinkedHashMap<>();
    public final SpaceCommunications communications = new SpaceCommunications();
    public final SpacePowerService power = new SpacePowerService();
    public final MissionSchedule schedule = new MissionSchedule(this);
    public long extraTicks;
    public int debugSpeed = 1;
    long lastEarthScanTick = Long.MIN_VALUE;

    public MissionSavedData() {
    }

    private MissionSavedData(List<MissionState> missions, long extraTicks, List<DockingLink> links) {

        dockingLinks.addAll(links);
        this.extraTicks = extraTicks;
        missions.forEach(m -> craft.put(m.rocket.getRocketId(), m));
    }

    public static MissionSavedData get(MinecraftServer server) {

        return server.overworld().getDataStorage().computeIfAbsent(TYPE);
    }

    public void add(MissionState state) {

        craft.put(state.rocket.getRocketId(), state);
        schedule.register(state);
        setDirty();
    }

    private void remove(UUID id) {

        schedule.remove(craft.remove(id));
        setDirty();
    }

    public List<UUID> deleteCrafts(UUID owner, List<UUID> ids) {

        var owned = ids.stream().distinct().filter(id -> craft.containsKey(id) && craft.get(id).owner.equals(owner)).toList();
        if (owned.isEmpty()) return owned;
        // Restore remote inputs in one pass before either side and its docking links disappear.
        RocketProcessingService.cancelJobs(this, Set.copyOf(owned));
        owned.forEach(this::remove);
        return owned;
    }

    public boolean dismiss(UUID owner, UUID craftId) {

        var mission = craft.get(craftId);
        if (mission == null || !mission.owner.equals(owner) || !mission.canDismiss() || RocketDocking.linked(this, craftId))
            return false;
        remove(craftId);
        return true;
    }
}
