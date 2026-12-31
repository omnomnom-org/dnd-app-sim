package org.omnomnom.dnd.sim.domain.content.build;

import org.omnomnom.dnd.sim.domain.core.Coded;

/** The lists of spells a person can choose. */
public enum SpellList implements Coded {
    CANTRIPS("cantrips"),
    PREPARED("prepared"),
    DISCOVERIES("magicalDiscoveries"),
    ARCANUM("mysticArcanum");

    private final String code;

    SpellList(String code) {
        this.code = code;
    }

    @Override
    public String code() {
        return code;
    }
}
