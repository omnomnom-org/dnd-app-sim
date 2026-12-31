package org.omnomnom.dnd.sim.domain.content.build;

import java.util.List;

/**
 * The background and the feats a person named for a hero.
 *
 * @param background null if none was named
 * @param feats in the order they were named
 */
public record FeatChoices(BackgroundChoice background, List<FeatChoice> feats) {

    /** A hero for whom neither was named: it is built as it always was. */
    public static final FeatChoices NONE = new FeatChoices(null, List.of());

    public FeatChoices {
        feats = feats == null ? List.of() : List.copyOf(feats);
    }

    /** Whether the background or one of the feats lets the hero cast a spell. */
    boolean giveASpell() {
        return background != null && background.background().feat().givesASpell()
                || feats.stream().anyMatch(chosen -> chosen.feat().givesASpell());
    }
}
