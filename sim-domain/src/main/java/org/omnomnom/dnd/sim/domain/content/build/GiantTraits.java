package org.omnomnom.dnd.sim.domain.content.build;

import java.util.List;
import java.util.Optional;
import org.omnomnom.dnd.sim.domain.combat.FeatureFactory;
import org.omnomnom.dnd.sim.domain.combat.ResourceIds;
import org.omnomnom.dnd.sim.domain.combat.ResourceSpec;
import org.omnomnom.dnd.sim.domain.content.feature.GiftOfAHit;
import org.omnomnom.dnd.sim.domain.content.feature.HillsTumbleFeature;
import org.omnomnom.dnd.sim.domain.content.feature.PowerfulBuildFeature;
import org.omnomnom.dnd.sim.domain.content.feature.StonesEnduranceFeature;
import org.omnomnom.dnd.sim.domain.content.feature.StormsThunderFeature;
import org.omnomnom.dnd.sim.domain.content.species.SpeciesOption;
import org.omnomnom.dnd.sim.domain.core.CoreRules;

/** The traits of a goliath: Powerful Build and the gift of Giant Ancestry, but for Cloud's Jaunt, which is an act. */
final class GiantTraits {

    private GiantTraits() {}

    static void add(SpeciesOption gift, int level, List<FeatureFactory> features, List<ResourceSpec> pools) {
        features.add(FeatureFactory.shared(new PowerfulBuildFeature()));
        ancestry(gift).ifPresent(played -> {
            features.add(played);
            pools.add(ResourceSpec.longRest(ResourceIds.GIANT_ANCESTRY, CoreRules.proficiencyBonus(level)));
        });
    }

    /** The goliath's gift of Giant Ancestry, where it is played. */
    private static Optional<FeatureFactory> ancestry(SpeciesOption gift) {
        return switch (gift) {
            case FIRES_BURN -> Optional.of(GiftOfAHit::firesBurn);
            case FROSTS_CHILL -> Optional.of(GiftOfAHit::frostsChill);
            case HILLS_TUMBLE -> Optional.of(FeatureFactory.shared(new HillsTumbleFeature()));
            case STONES_ENDURANCE -> Optional.of(FeatureFactory.shared(new StonesEnduranceFeature()));
            case STORMS_THUNDER -> Optional.of(FeatureFactory.shared(new StormsThunderFeature()));
            default -> Optional.empty();
        };
    }
}
