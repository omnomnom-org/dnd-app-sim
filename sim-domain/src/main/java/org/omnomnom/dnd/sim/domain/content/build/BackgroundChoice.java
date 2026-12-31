package org.omnomnom.dnd.sim.domain.content.build;

import java.util.List;
import org.omnomnom.dnd.sim.domain.core.Ability;

/**
 * The background a person chose and how it raises the scores.
 *
 * @param raise the abilities it raises, each by 1 for each time it is named; empty if none was named, which only a hero
 *     with a sheet may leave open
 */
public record BackgroundChoice(Background background, List<Ability> raise) {

    public BackgroundChoice {
        raise = raise == null ? List.of() : List.copyOf(raise);
    }
}
