package org.omnomnom.dnd.sim.domain.opt.report;

import org.omnomnom.dnd.sim.domain.core.RulesVersion;
import org.omnomnom.dnd.sim.domain.scenario.LibraryVersion;

/**
 * What made a result: the rules and the scenario libraries it was played with. Two results are comparable only when
 * both carry one, the rules versions are equal and, where a library scenario was played, the library versions are
 * equal too. Neither number says that one result is better, only that the two were not made the same way.
 *
 * @param name the producer, always {@value #PRODUCER}
 * @param rulesVersion see {@link RulesVersion}
 * @param libraryVersion see {@link LibraryVersion}
 */
public record Engine(String name, int rulesVersion, int libraryVersion) {

    /** What every result of this simulator names as its producer. */
    public static final String PRODUCER = "dnd-app-sim";

    /** The engine that is running. */
    public static Engine current() {
        return new Engine(PRODUCER, RulesVersion.CURRENT, LibraryVersion.CURRENT);
    }
}
