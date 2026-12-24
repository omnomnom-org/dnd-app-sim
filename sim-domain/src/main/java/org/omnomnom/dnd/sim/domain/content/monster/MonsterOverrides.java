package org.omnomnom.dnd.sim.domain.content.monster;

import java.util.List;

/**
 * The hand-authored additions of the TypeScript reference engine: Multiattack counts and legendary actions per round.
 * Used only by {@link MonsterCompiler#compileLegacy}.
 */
public record MonsterOverrides(List<MonsterTemplate.MultiattackEntry> multiattack, int legendaryActions) {

    public static final MonsterOverrides NONE = new MonsterOverrides(List.of(), 0);

    public MonsterOverrides {
        multiattack = List.copyOf(multiattack);
    }
}
