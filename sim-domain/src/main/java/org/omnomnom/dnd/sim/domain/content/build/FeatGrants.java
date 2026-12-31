package org.omnomnom.dnd.sim.domain.content.build;

import java.util.List;
import java.util.Set;
import org.omnomnom.dnd.sim.domain.combat.FeatureFactory;

/**
 * What the named feats of a hero give it beside their ability scores.
 *
 * @param styles the Fighting Styles of its style feats
 * @param features what its other feats do in a fight, the background's first, then in the order named
 */
public record FeatGrants(Set<FightingStyle> styles, List<FeatureFactory> features) {

    public static final FeatGrants NONE = new FeatGrants(Set.of(), List.of());

    public FeatGrants {
        styles = Set.copyOf(styles);
        features = List.copyOf(features);
    }
}
