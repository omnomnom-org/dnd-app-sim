package org.omnomnom.dnd.sim.domain.content.build;

import java.util.List;
import org.omnomnom.dnd.sim.domain.core.Ability;
import org.omnomnom.dnd.sim.domain.core.Coded;

/**
 * One feat a person named for a hero.
 *
 * @param from where the hero has it from
 * @param level the class level whose feat it is; null for one that is not from the class
 * @param raise the abilities the feat raises, each by 1 for each time it is named; empty if none was named
 * @param swap whether Alert trades places in the Initiative order; null if the person did not say
 * @param list the spell list of a Magic Initiate; null if the person did not say
 */
public record FeatChoice(Feat feat, Source from, Integer level, List<Ability> raise, Boolean swap, String list) {

    /** Where a hero has a feat from. */
    public enum Source implements Coded {
        /** The feat its class gives at one level. */
        CLASS("class"),
        /** The feat its background brings. */
        BACKGROUND("background"),
        /** The Origin feat that Versatile gives a human. */
        SPECIES("species"),
        /** A gift, an invocation or anything else; it takes no place of another feat. */
        OTHER("other");

        private final String code;

        Source(String code) {
            this.code = code;
        }

        @Override
        public String code() {
            return code;
        }
    }

    public FeatChoice {
        raise = raise == null ? List.of() : List.copyOf(raise);
    }

    /** Whether an Alert of this choice trades places; it does unless the person said never. */
    public boolean swaps() {
        return !Boolean.FALSE.equals(swap);
    }
}
