package rearth.oritech.init.datamap;

import com.mojang.serialization.Codec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import net.minecraft.advancements.criterion.StatePropertiesPredicate;
import net.minecraft.util.ExtraCodecs;

import java.util.Optional;

public record DestroyerCrop(int height, Optional<StatePropertiesPredicate> state) {

    public static final Codec<DestroyerCrop> CODEC = Codec.withAlternative(
            RecordCodecBuilder.create(instance -> instance.group(
                    ExtraCodecs.POSITIVE_INT.fieldOf("height").forGetter(DestroyerCrop::height),
                    StatePropertiesPredicate.CODEC.optionalFieldOf("state").forGetter(DestroyerCrop::state)
            ).apply(instance, DestroyerCrop::new)),
            ExtraCodecs.POSITIVE_INT, height -> new DestroyerCrop(height, Optional.empty())
    );
}
